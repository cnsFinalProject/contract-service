package com.br.contract.service;

import com.br.common.error.BusinessException;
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
import com.br.contract.entity.ScheduleItem;
import com.br.contract.repository.ChangeRequestRepository;
import com.br.contract.repository.ContractRepository;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * 도우미가 읽는 변경 요청 조회와 검사 (INT-CTR-03 · 04). 저장하지 않는다.
 * 다른 서비스를 부르는 동안 DB 연결을 잡지 않도록 메서드에 트랜잭션을 걸지 않는다.
 */
@Service
public class ChangeRequestService {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final int CHANGES_MAX = 3;
    private static final int REQUESTS_MAX = 3;
    private static final int SPLITS_MAX = 3;

    private final ContractRepository contractRepository;
    private final ChangeRequestRepository changeRequestRepository;
    private final UserClient userClient;
    private final TradeClient tradeClient;
    private final long dailyTransferLimit;

    public ChangeRequestService(ContractRepository contractRepository, ChangeRequestRepository changeRequestRepository,
            UserClient userClient, TradeClient tradeClient,
            @Value("${br.change.daily-transfer-limit}") long dailyTransferLimit) {
        this.contractRepository = contractRepository;
        this.changeRequestRepository = changeRequestRepository;
        this.userClient = userClient;
        this.tradeClient = tradeClient;
        this.dailyTransferLimit = dailyTransferLimit;
    }

    /** INT-CTR-03. 빌린 사람이 갚는 중인 계약과 변경 요청 기록. */
    public BorrowedContractsResponse getBorrowedContracts(long borrowerId) {
        List<Contract> contracts = contractRepository.findByBorrowerIdAndStatusOrderById(borrowerId,
                ContractStatus.REPAYING);
        Map<Long, List<ChangeRequest>> requests = changeRequestRepository
                .findByContractIdInOrderByChangeNoAscRequestNoAsc(contracts.stream().map(Contract::getId).toList())
                .stream().collect(Collectors.groupingBy(ChangeRequest::getContractId));
        // shortcut: 빌려준 사람마다 user-service를 차례로 부른다. ai가 2초만 기다리니 사람이 많아지면 한 번에 묻는 API로 바꾼다
        Map<Long, String> names = new HashMap<>();
        return new BorrowedContractsResponse(contracts.stream().map(contract -> {
            List<ChangeRequest> history = requests.getOrDefault(contract.getId(), List.of());
            return new BorrowedContractsResponse.Item(contract.getId(), contract.getLenderId(),
                    names.computeIfAbsent(contract.getLenderId(), id -> userClient.getSummary(id).name()),
                    history.stream().filter(this::isOpen).findFirst().map(open -> toPendingChange(contract, open))
                            .orElse(null),
                    limits(contract, history),
                    history.stream()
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
        List<ChangeRequest> history = changeRequestRepository
                .findByContractIdInOrderByChangeNoAscRequestNoAsc(List.of(contract.getId()));

        List<ChangeValidateResponse.Error> errors = checkState(contract, request.type(), history);
        // 지금 요청할 수 없는 계약이면 회차표를 볼 필요가 없어 trade를 부르지 않는다
        if (errors.isEmpty()) {
            errors = checkSchedule(request, tradeClient.getRemainingInstallments(contract.getId()), history);
        }
        return new ChangeValidateResponse(errors.isEmpty(), errors);
    }

    private List<ChangeValidateResponse.Error> checkState(Contract contract, ChangeType type,
            List<ChangeRequest> history) {
        List<ChangeValidateResponse.Error> errors = new ArrayList<>();
        Limits limits = limits(contract, history);
        if (contract.getStatus() != ContractStatus.REPAYING) {
            errors.add(error("INVALID_STATE", "갚는 중인 약속만 바꿀 수 있어요."));
        }
        if (history.stream().anyMatch(this::isOpen)) {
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
            RemainingInstallmentsResponse current, List<ChangeRequest> history) {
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
        if (history.stream().filter(r -> r.getStatus() == ChangeStatus.REJECTED).reduce((a, b) -> b)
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
            long parts = after.stream().filter(part -> isPartOf(part, label)).count();
            if (parts < 2) {
                return false;
            }
            for (int no = 1; no <= parts; no++) {
                expected.add(label + "-" + no);
            }
        }
        return after.size() == schedule.size() && after.equals(expected);
    }

    /** label이 origin을 바로 나눈 조각인지. 2-1-1은 2-1의 조각이고 2의 조각은 아니다. */
    private boolean isPartOf(String label, String origin) {
        return label.startsWith(origin + "-") && label.lastIndexOf('-') == origin.length();
    }

    private boolean pullsForward(List<ScheduleItem> schedule,
            List<RemainingInstallmentsResponse.Item> remaining) {
        return remaining.stream().anyMatch(before -> schedule.stream()
                .anyMatch(after -> (after.label().equals(before.label()) || isPartOf(after.label(), before.label()))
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

    private Limits limits(Contract contract, List<ChangeRequest> history) {
        List<ChangeRequest> agreed = history.stream()
                .filter(r -> r.getStatus() == ChangeStatus.ACCEPTED || r.getStatus() == ChangeStatus.APPLIED).toList();
        return new Limits(agreed.size(), CHANGES_MAX, requestsInCurrent(contract, history), REQUESTS_MAX,
                (int) agreed.stream().filter(r -> r.getType() == ChangeType.SPLIT).count(), SPLITS_MAX);
    }

    /**
     * 거절 · 철회 뒤에는 요청했던 쪽이 다시 보낼 때만 그 변경이 이어진다(API-CTR-29). 상대가 보내면 새 변경이다.
     * 마지막 요청까지 거절 · 철회됐으면 그 변경은 끝났고, 다음 요청은 새 변경의 첫 요청이다(F-CTR-26).
     */
    private int requestsInCurrent(Contract contract, List<ChangeRequest> history) {
        if (history.isEmpty()) {
            return 0;
        }
        ChangeRequest last = history.getLast();
        return switch (last.getStatus()) {
            case PENDING, ACCEPTED -> last.getRequestNo();
            case REJECTED, WITHDRAWN -> last.getRequesterId().equals(contract.getBorrowerId())
                    && last.getRequestNo() < REQUESTS_MAX ? last.getRequestNo() : 0;
            case APPLIED, EXPIRED -> 0;
        };
    }

    private boolean isOpen(ChangeRequest request) {
        return request.getStatus() == ChangeStatus.PENDING || request.getStatus() == ChangeStatus.ACCEPTED;
    }

    private PendingChange toPendingChange(Contract contract, ChangeRequest open) {
        return new PendingChange(open.getId(), open.getRequestNo(), open.getType(),
                contract.roleOf(open.getRequesterId()), open.getSchedule(), open.getMessage(), open.getStatus(),
                open.getExpiresAt(), open.getSignDueAt(), open.getSource(), open.getCreatedAt(), open.getAnsweredAt());
    }

    private ChangeValidateResponse.Error scheduleInvalid(String message) {
        return error("SCHEDULE_INVALID", message);
    }

    private ChangeValidateResponse.Error error(String code, String message) {
        return new ChangeValidateResponse.Error(code, message);
    }
}
