package com.br.contract.service;

import com.br.common.error.BusinessException;
import com.br.common.error.CommonErrorCode;
import com.br.common.error.ErrorCode;
import com.br.contract.client.RemainingInstallmentsResponse;
import com.br.contract.client.TradeClient;
import com.br.contract.client.UserClient;
import com.br.contract.dto.BorrowedContractsResponse;
import com.br.contract.dto.BorrowedContractsResponse.Limits;
import com.br.contract.dto.BorrowedContractsResponse.PendingChange;
import com.br.contract.dto.BorrowedContractsResponse.Rejection;
import com.br.contract.dto.ChangeValidateRequest;
import com.br.contract.dto.ChangeValidateResponse;
import com.br.contract.entity.ChangeRequest;
import com.br.contract.entity.ChangeStatus;
import com.br.contract.entity.ChangeType;
import com.br.contract.entity.Contract;
import com.br.contract.entity.ContractStatus;
import com.br.contract.entity.ContractVersion;
import com.br.contract.entity.PartyRole;
import com.br.contract.entity.ScheduleItem;
import com.br.contract.repository.ChangeRequestRepository;
import com.br.contract.repository.ContractRepository;
import com.br.contract.repository.ContractVersionRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 도우미가 읽는 변경 요청 조회와 검사 (INT-CTR-03 · 04). 앱이 보내는 요청(API-CTR-29 · 34)도 같은 규칙으로 검사한다. 저장하지 않는다.
 * 다른 서비스를 부르는 동안 DB 연결을 잡지 않도록 메서드에 트랜잭션을 걸지 않는다.
 */
@Service
public class ChangeRequestService {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final ContractRepository contractRepository;
    private final ChangeRequestRepository changeRequestRepository;
    private final ContractVersionRepository versionRepository;
    private final UserClient userClient;
    private final TradeClient tradeClient;
    private final long dailyTransferLimit;

    public ChangeRequestService(ContractRepository contractRepository, ChangeRequestRepository changeRequestRepository,
            ContractVersionRepository versionRepository, UserClient userClient, TradeClient tradeClient,
            @Value("${br.change.daily-transfer-limit}") long dailyTransferLimit) {
        this.contractRepository = contractRepository;
        this.changeRequestRepository = changeRequestRepository;
        this.versionRepository = versionRepository;
        this.userClient = userClient;
        this.tradeClient = tradeClient;
        this.dailyTransferLimit = dailyTransferLimit;
    }

    /** INT-CTR-03. 빌린 사람이 갚는 중인 계약과 변경 요청 기록. */
    public BorrowedContractsResponse getBorrowedContracts(long borrowerId) {
        List<Contract> contracts = contractRepository.findByBorrowerIdAndStatusOrderById(borrowerId,
                ContractStatus.REPAYING);
        Map<Long, ChangeHistory> histories = histories(contracts.stream().map(Contract::getId).toList());
        // shortcut: 빌려준 사람마다 user-service를 차례로 부른다. ai가 2초만 기다리니 사람이 많아지면 한 번에 묻는 API로 바꾼다
        Map<Long, String> names = new HashMap<>();
        return new BorrowedContractsResponse(contracts.stream().map(contract -> {
            ChangeHistory history = histories.get(contract.getId());
            return new BorrowedContractsResponse.Item(contract.getId(), contract.getLenderId(),
                    names.computeIfAbsent(contract.getLenderId(), id -> userClient.getSummary(id).name()),
                    history.requests().stream().filter(ChangeHistory::isOpen).findFirst()
                            .map(open -> toPendingChange(contract, open, history.signDueAt(open))).orElse(null),
                    history.limits(borrowerId),
                    history.requests().stream()
                            .filter(r -> r.getStatus() == ChangeStatus.REJECTED
                                    && r.getRequesterId().equals(borrowerId))
                            .map(r -> new Rejection(r.getId(), r.getType(), r.getStatus(), r.getRejectReasonCode(),
                                    r.getRejectMessage(), r.getAnsweredAt()))
                            .toList());
        }).toList());
    }

    /** INT-CTR-04. 빌린 사람이 보낼 변경 요청을 API-CTR-29와 같은 규칙으로 검사만 한다. */
    public ChangeValidateResponse validate(ChangeValidateRequest request) {
        Contract contract = contractRepository.findById(request.contractId())
                .orElseThrow(() -> new BusinessException(ContractErrorCode.CONTRACT_NOT_FOUND));
        ChangeHistory history = history(contract);

        List<ChangeValidateResponse.Error> errors =
                checkState(contract, contract.getBorrowerId(), request.type(), history);
        // 지금 요청할 수 없는 계약이면 회차표를 볼 필요가 없어 trade를 부르지 않는다
        if (errors.isEmpty()) {
            errors = checkSchedule(request, tradeClient.getRemainingInstallments(contract.getId()), history);
        }
        return new ChangeValidateResponse(errors.isEmpty(), errors);
    }

    ChangeHistory history(Contract contract) {
        return histories(List.of(contract.getId())).get(contract.getId());
    }

    /**
     * 지금 이 사람이 변경 요청을 보낼 수 있는 계약인지 본다. 회차표는 requireSchedule이 본다.
     *
     * @param borrowerOnly 도우미 요청안은 빌린 사람만 보낸다
     */
    ChangeHistory requireSendable(Contract contract, Long senderId, ChangeType type, boolean borrowerOnly) {
        PartyRole role = contract.roleOf(senderId);
        if (role == null) {
            throw new BusinessException(CommonErrorCode.NOT_PARTY, contractDetail(contract.getId()));
        }
        if (borrowerOnly && role != PartyRole.BORROWER) {
            throw new BusinessException(ContractErrorCode.ROLE_NOT_ALLOWED, contractDetail(contract.getId()));
        }
        ChangeHistory history = history(contract);
        throwFirst(contract.getId(), checkState(contract, senderId, type, history));
        return history;
    }

    void requireSchedule(ChangeValidateRequest request, RemainingInstallmentsResponse current,
            ChangeHistory history) {
        throwFirst(request.contractId(), checkSchedule(request, current, history));
    }

    private Map<Long, ChangeHistory> histories(List<Long> contractIds) {
        Map<Long, List<ChangeRequest>> requests = changeRequestRepository
                .findByContractIdInOrderByChangeNoAscRequestNoAsc(contractIds)
                .stream().collect(Collectors.groupingBy(ChangeRequest::getContractId));
        Map<Long, List<ScheduleItem>> schedules = versionRepository
                .findByContractIdInAndVersion(contractIds, ContractVersion.INITIAL_VERSION)
                .stream().collect(Collectors.toMap(ContractVersion::getContractId, this::initialSchedule));
        List<Long> batchIds = requests.values().stream().flatMap(List::stream)
                .map(ChangeRequest::getBatchId).filter(Objects::nonNull).distinct().toList();
        Set<Long> waitingBatchIds = changeRequestRepository.findByBatchIdInAndStatus(batchIds, ChangeStatus.PENDING)
                .stream().map(ChangeRequest::getBatchId).collect(Collectors.toSet());
        return contractIds.stream().collect(Collectors.toMap(id -> id,
                id -> new ChangeHistory(requests.getOrDefault(id, List.of()),
                        schedules.getOrDefault(id, List.of()), waitingBatchIds)));
    }

    private List<ScheduleItem> initialSchedule(ContractVersion version) {
        return version.getTerms().installments().stream()
                .map(i -> new ScheduleItem(String.valueOf(i.seq()), i.dueDate(), i.amount())).toList();
    }

    /** 앱에는 오류를 하나만 준다. 여러 장을 보낼 때 어느 약속인지 알 수 있게 계약 번호를 함께 준다. */
    private void throwFirst(Long contractId, List<ChangeValidateResponse.Error> errors) {
        if (errors.isEmpty()) {
            return;
        }
        ChangeValidateResponse.Error first = errors.getFirst();
        ErrorCode code = switch (first.code()) {
            case "INVALID_STATE" -> CommonErrorCode.INVALID_STATE;
            // 앱 API에는 나누기 한도만의 코드가 없다
            case "SPLIT_LIMIT_EXCEEDED" -> ContractErrorCode.CHANGE_LIMIT_EXCEEDED;
            default -> ContractErrorCode.valueOf(first.code());
        };
        throw new BusinessException(code, first.message(), contractDetail(contractId));
    }

    private Map<String, Object> contractDetail(Long contractId) {
        return Map.of("contractId", contractId);
    }

    private List<ChangeValidateResponse.Error> checkState(Contract contract, Long senderId, ChangeType type,
            ChangeHistory history) {
        List<ChangeValidateResponse.Error> errors = new ArrayList<>();
        Limits limits = history.limits(senderId);
        if (contract.getStatus() != ContractStatus.REPAYING) {
            errors.add(error("INVALID_STATE", "갚는 중인 약속만 바꿀 수 있어요."));
        }
        if (history.hasOpen()) {
            errors.add(error("CHANGE_ALREADY_OPEN", "이미 진행 중인 변경 요청이 있어요."));
        }
        if (limits.changesUsed() >= limits.changesMax()) {
            errors.add(error("CHANGE_LIMIT_EXCEEDED", "약속을 바꿀 수 있는 횟수를 다 썼어요."));
        }
        if (limits.requestsInCurrent() >= limits.requestsMax()) {
            errors.add(error("REQUEST_LIMIT_EXCEEDED", "이번 변경에서 요청할 수 있는 횟수를 다 썼어요."));
        }
        if (type == ChangeType.SPLIT && limits.splitsUsed() >= limits.splitsMax()) {
            errors.add(error("SPLIT_LIMIT_EXCEEDED", "회차를 나눌 수 있는 횟수를 다 썼어요."));
        }
        return errors;
    }

    private List<ChangeValidateResponse.Error> checkSchedule(ChangeValidateRequest request,
            RemainingInstallmentsResponse current, ChangeHistory history) {
        List<ScheduleItem> schedule = request.newSchedule();
        List<ChangeValidateResponse.Error> errors = new ArrayList<>();
        if (current.pendingRepayment() != null) {
            errors.add(error("REPAYMENT_IN_PROGRESS", "결과를 확인하고 있는 갚기가 있어요."));
        }
        if (!coversRemaining(request.type(), schedule, current.items())) {
            errors.add(scheduleInvalid("안 끝난 회차를 전부 담고, 날짜만 미룰 때는 회차가 그대로여야 해요."));
        }
        if (schedule.stream().anyMatch(item -> item.amount() <= 0 || item.amount() > dailyTransferLimit)) {
            errors.add(scheduleInvalid("회차 금액은 1원 이상 %,d원 이하여야 해요.".formatted(dailyTransferLimit)));
        } else if (schedule.stream().mapToLong(ScheduleItem::amount).sum() != current.remaining()) {
            errors.add(scheduleInvalid("회차 금액의 합이 남은 돈 %,d원과 달라요.".formatted(current.remaining())));
        }
        if (!datesIncreaseFromToday(schedule)) {
            errors.add(scheduleInvalid("갚는 날은 오늘부터이고 회차 순서대로 늦어져야 해요."));
        } else if (pullsForward(schedule, current.items())) {
            errors.add(scheduleInvalid("원래 갚는 날보다 빨라질 수 없어요."));
        }
        if (history.requests().stream().filter(r -> r.getStatus() == ChangeStatus.REJECTED).reduce((a, b) -> b)
                .filter(rejected -> rejected.getSchedule().equals(schedule)).isPresent()) {
            errors.add(error("SAME_AS_REJECTED", "바로 전에 거절된 요청과 같은 회차표예요."));
        }
        return errors;
    }

    /** 남은 회차를 그대로 담았는지. 나누기에서 빠진 회차는 그 이름 뒤에 -1, -2를 붙여 둘 이상으로 나뉘어 있어야 한다. */
    private boolean coversRemaining(ChangeType type, List<ScheduleItem> schedule,
            List<RemainingInstallmentsResponse.Item> remaining) {
        Set<String> after = schedule.stream().map(ScheduleItem::label).collect(Collectors.toSet());
        Set<String> expected = new HashSet<>();
        for (RemainingInstallmentsResponse.Item item : remaining) {
            String label = item.label();
            if (type == ChangeType.POSTPONE || after.contains(label)) {
                expected.add(label);
                continue;
            }
            long parts = after.stream().filter(part -> ChangeHistory.isPartOf(part, label)).count();
            if (parts < 2) {
                return false;
            }
            for (int no = 1; no <= parts; no++) {
                expected.add(label + "-" + no);
            }
        }
        return after.size() == schedule.size() && after.equals(expected);
    }

    private boolean pullsForward(List<ScheduleItem> schedule,
            List<RemainingInstallmentsResponse.Item> remaining) {
        return remaining.stream().anyMatch(before -> schedule.stream()
                .anyMatch(after -> (after.label().equals(before.label())
                        || ChangeHistory.isPartOf(after.label(), before.label()))
                        && after.dueDate().isBefore(before.dueDate())));
    }

    private boolean datesIncreaseFromToday(List<ScheduleItem> schedule) {
        LocalDate previous = LocalDate.now(KST).minusDays(1);
        for (ScheduleItem item : schedule) {
            if (!item.dueDate().isAfter(previous)) {
                return false;
            }
            previous = item.dueDate();
        }
        return true;
    }

    private PendingChange toPendingChange(Contract contract, ChangeRequest open, Instant signDueAt) {
        return new PendingChange(open.getId(), open.getRequestNo(), open.getType(),
                contract.roleOf(open.getRequesterId()), open.getSchedule(), open.getMessage(), open.getStatus(),
                open.getExpiresAt(), signDueAt, open.getSource(), open.getCreatedAt(), open.getAnsweredAt());
    }

    private ChangeValidateResponse.Error scheduleInvalid(String message) {
        return error("SCHEDULE_INVALID", message);
    }

    private ChangeValidateResponse.Error error(String code, String message) {
        return new ChangeValidateResponse.Error(code, message);
    }
}
