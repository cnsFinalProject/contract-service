package com.br.contract.service;

import com.br.common.error.BusinessException;
import com.br.common.error.CommonErrorCode;
import com.br.contract.client.RemainingInstallmentsResponse;
import com.br.contract.client.TradeClient;
import com.br.contract.client.UserClient;
import com.br.contract.dto.ChangeAcceptResponse;
import com.br.contract.dto.ChangeAnswerResponse;
import com.br.contract.dto.ChangeBatchCancelResponse;
import com.br.contract.dto.ChangeBatchDetailResponse;
import com.br.contract.dto.ChangeBatchRequest;
import com.br.contract.dto.ChangeBatchResponse;
import com.br.contract.dto.ChangeListResponse;
import com.br.contract.dto.ChangeProposeRequest;
import com.br.contract.dto.ChangeProposeResponse;
import com.br.contract.dto.ChangeRejectRequest;
import com.br.contract.dto.ChangeResponse;
import com.br.contract.dto.OriginalDocumentCreateRequest;
import com.br.contract.entity.ChangeBatch;
import com.br.contract.entity.ChangeBatchStatus;
import com.br.contract.entity.ChangeRequest;
import com.br.contract.entity.ChangeStatus;
import com.br.contract.entity.Contract;
import com.br.contract.entity.ContractVersion;
import com.br.contract.entity.ScheduleItem;
import com.br.contract.repository.ChangeBatchRepository;
import com.br.contract.repository.ChangeRequestRepository;
import com.br.contract.repository.ContractRepository;
import com.br.contract.repository.ContractVersionRepository;
import com.br.contract.util.NameMask;
import feign.FeignException;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 체결한 약속의 변경 요청 (API-CTR-29~35 · 37). 저장은 ChangeTransaction이 한다.
 * user, trade, document를 부르는 동안 계약 행을 잠그지 않도록 여기에는 트랜잭션을 걸지 않는다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChangeService {

    private final ContractRepository contractRepository;
    private final ChangeRequestRepository changeRequestRepository;
    private final ChangeBatchRepository changeBatchRepository;
    private final ChangeRequestService changeRequestService;
    private final ChangeTransaction changeTransaction;
    private final UserClient userClient;
    private final TradeClient tradeClient;
    private final ContractVersionRepository contractVersionRepository;
    private final NegotiationService negotiationService;

    /** API-CTR-29 */
    public ChangeProposeResponse propose(Long userId, Long contractId, ChangeProposeRequest request) {
        ChangeBatchRequest.Item item = new ChangeBatchRequest.Item(contractId, request.type(), request.newSchedule(),
                request.message());
        String draftId = request.assistantDraftId() == null ? null : request.assistantDraftId().toString();
        return send(userId, List.of(item), draftId, false).getFirst();
    }

    /** API-CTR-34 */
    public ChangeBatchResponse proposeBatch(Long userId, ChangeBatchRequest request) {
        List<ChangeResponse> changes = send(userId, request.items(), request.assistantDraftId().toString(), true)
                .stream().map(ChangeProposeResponse::change).toList();
        return new ChangeBatchResponse(changes.getFirst().batchId(), changes);
    }

    private List<ChangeProposeResponse> send(Long userId, List<ChangeBatchRequest.Item> items, String draftId,
            boolean batch) {
        // 보낼 수 없는 약속이 있으면 다른 서비스를 부르기 전에 거절한다
        for (ChangeBatchRequest.Item item : items) {
            changeRequestService.requireSendable(findContract(item.contractId()), userId, item.type(),
                    draftId != null);
        }
        Map<Long, RemainingInstallmentsResponse> currents = new HashMap<>();
        for (ChangeBatchRequest.Item item : items) {
            currents.put(item.contractId(), tradeClient.getRemainingInstallments(item.contractId()));
        }
        return changeTransaction.propose(userId, items, draftId, batch, currents, maskedNameOf(userId));
    }

    /** API-CTR-30 */
    public ChangeAnswerResponse withdraw(Long userId, Long changeId) {
        return new ChangeAnswerResponse(changeTransaction.withdraw(userId, changeId,
                contractIdsOf(findChange(changeId)), maskedNameOf(userId)));
    }

    /** API-CTR-31. document가 멈추면 요청은 그대로다. 다시 누르면 같은 변경이라 document가 처음 만든 원문을 준다 */
    public ChangeAcceptResponse accept(Long userId, Long changeId) {
        ChangeRequest change = findChange(changeId);
        Contract contract = findContract(change.getContractId());
        ChangeTransaction.requireAnswerable(change, contract, userId, Instant.now());
        long amount = change.getSchedule().stream().mapToLong(ScheduleItem::amount).sum();
        RemainingInstallmentsResponse current = tradeClient.getRemainingInstallments(contract.getId());
        if (current.pendingRepayment() != null) {
            throw new BusinessException(ContractErrorCode.REPAYMENT_IN_PROGRESS);
        }
        if (amount != current.remaining()) {
            // TODO(결정필요): 요청한 뒤 남은 돈이 바뀐 때의 오류 코드가 명세에 없다
            throw new BusinessException(ContractErrorCode.SCHEDULE_INVALID);
        }
        ContractVersion latest = contractVersionRepository.findTopByContractIdOrderByVersionDesc(contract.getId())
                .orElseThrow(() -> new IllegalStateException("차용증이 없는 계약 contractId=" + contract.getId()));
        int version = latest.getVersion() + 1;
        String contractNo = contract.getContractNo() + "-" + version;
        // TODO(결정필요): INT-DOC-01의 history(지금까지 거래, 바뀐 내용)는 필드 이름이 명세에 없어 아직 보내지 않는다
        String docHash = negotiationService.createOriginal(
                contract.getId(), contract.getLenderId(), contract.getBorrowerId(), parties ->
                new OriginalDocumentCreateRequest(contract.getId(), contractNo, version, "REPLACEMENT", null, changeId,
                        latest.getContractNo(), parties,
                        new OriginalDocumentCreateRequest.Terms(amount, change.getSchedule().stream()
                                .map(i -> new OriginalDocumentCreateRequest.Installment(
                                        i.label(), i.dueDate(), i.amount())).toList())));
        ChangeResponse accepted = changeTransaction.accept(userId, changeId, contractIdsOf(change),
                ContractVersion.amendment(contract.getId(), version, contractNo, changeId,
                        termsOf(change.getSchedule(), amount), docHash), maskedNameOf(userId));
        return new ChangeAcceptResponse(accepted, new ChangeAcceptResponse.NewDocument(
                contractNo, version, List.of(userId, change.getRequesterId())));
    }

    /** API-CTR-36 */
    public ChangeAnswerResponse cancelAccept(Long userId, Long changeId) {
        return new ChangeAnswerResponse(changeTransaction.cancelAccept(userId, changeId,
                contractIdsOf(findChange(changeId)), maskedNameOf(userId)));
    }

    /** 버전의 회차는 번호가 정수라 순서대로 다시 매긴다. 2-1 같은 표시는 변경 요청에 남는다 */
    private static ContractVersion.Terms termsOf(List<ScheduleItem> schedule, long amount) {
        List<ScheduleItem> sorted = schedule.stream().sorted(Comparator.comparing(ScheduleItem::dueDate)).toList();
        return new ContractVersion.Terms(amount, sorted.getLast().dueDate(), IntStream.range(0, sorted.size())
                .mapToObj(i -> new ContractVersion.Installment(
                        i + 1, sorted.get(i).dueDate(), sorted.get(i).amount())).toList());
    }

    /** API-CTR-32 */
    public ChangeAnswerResponse reject(Long userId, Long changeId, ChangeRejectRequest request) {
        return new ChangeAnswerResponse(changeTransaction.reject(userId, changeId,
                contractIdsOf(findChange(changeId)), request.reasonCode(), request.message(), maskedNameOf(userId)));
    }

    /** API-CTR-33 */
    public ChangeListResponse getChanges(Long userId, Long contractId) {
        Contract contract = findContract(contractId);
        if (contract.roleOf(userId) == null) {
            throw new BusinessException(CommonErrorCode.NOT_PARTY);
        }
        ChangeHistory history = changeRequestService.history(contract);
        Map<Integer, List<ChangeRequest>> byChange = history.requests().stream()
                .collect(Collectors.groupingBy(ChangeRequest::getChangeNo, LinkedHashMap::new, Collectors.toList()));
        return new ChangeListResponse(byChange.values().stream().map(requests -> {
            ChangeRequest last = requests.getLast();
            return new ChangeListResponse.Group(history.groupId(last), last.getStatus(), history.reproposeUntil(last),
                    requests.stream().map(request -> history.toResponse(request, contract)).toList());
        }).toList(), history.limits(userId));
    }

    /** API-CTR-35 */
    public ChangeBatchCancelResponse cancelBatch(Long userId, Long batchId) {
        findBatch(userId, batchId);
        changeTransaction.cancelBatch(userId, batchId, contractIdsIn(batchId), maskedNameOf(userId));
        return new ChangeBatchCancelResponse(batchId, ChangeBatchStatus.CANCELLED);
    }

    /** API-CTR-37 */
    public ChangeBatchDetailResponse getBatch(Long userId, Long batchId) {
        ChangeBatch batch = findBatch(userId, batchId);
        List<ChangeRequest> changes = changeRequestRepository.findByBatchIdOrderByContractId(batchId);
        Map<Long, Contract> contracts = contractRepository
                .findAllById(changes.stream().map(ChangeRequest::getContractId).toList())
                .stream().collect(Collectors.toMap(Contract::getId, contract -> contract));
        Map<Long, String> names = new HashMap<>();
        // 서명 기한은 모두 수락했을 때 정해진다. signed는 바뀐 약속에 서명하는 기능이 생기면 채운다
        Instant signDueAt = changes.stream().allMatch(change -> change.getStatus() == ChangeStatus.ACCEPTED)
                ? changes.getFirst().getSignDueAt() : null;
        return new ChangeBatchDetailResponse(changes.stream().map(change -> new ChangeBatchDetailResponse.Item(
                change.getContractId(),
                names.computeIfAbsent(contracts.get(change.getContractId()).getLenderId(),
                        id -> userClient.getSummary(id).name()),
                change.getStatus(), change.getExpiresAt(), change.getSchedule(), false,
                change.getStatus() != ChangeStatus.REJECTED ? null : new ChangeBatchDetailResponse.RejectReason(
                        change.getRejectReasonCode(), change.getRejectMessage())))
                .toList(), batch.getStatus(), batch.getEndedAt(), batch.getEndReason(), signDueAt);
    }

    /** 답 기한이나 서명 기한이 지난 요청을 끝낸다 */
    public void expire(ChangeRequest change) {
        changeTransaction.expire(change.getId(), contractIdsOf(change));
    }

    /** 이 요청에 답할 때 함께 잠가야 하는 계약들. 묶음이면 묶음에 든 계약 전부다. */
    private List<Long> contractIdsOf(ChangeRequest change) {
        return change.getBatchId() == null ? List.of(change.getContractId()) : contractIdsIn(change.getBatchId());
    }

    private List<Long> contractIdsIn(Long batchId) {
        return changeRequestRepository.findByBatchIdOrderByContractId(batchId).stream()
                .map(ChangeRequest::getContractId).toList();
    }

    private Contract findContract(Long contractId) {
        return contractRepository.findById(contractId).orElseThrow(() ->
                new BusinessException(ContractErrorCode.CONTRACT_NOT_FOUND, Map.of("contractId", contractId)));
    }

    private ChangeRequest findChange(Long changeId) {
        return changeRequestRepository.findById(changeId)
                .orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND));
    }

    private ChangeBatch findBatch(Long userId, Long batchId) {
        ChangeBatch batch = changeBatchRepository.findById(batchId)
                .orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND));
        if (!batch.getRequesterId().equals(userId)) {
            throw new BusinessException(CommonErrorCode.NOT_PARTY);
        }
        return batch;
    }

    /** 알림 문구에 쓸 가린 이름. 받지 못해도 요청은 막지 않는다. */
    private String maskedNameOf(Long userId) {
        try {
            return NameMask.mask(userClient.getSummary(userId).name());
        } catch (BusinessException | FeignException e) {
            // 예외 메시지에는 호출 주소가 들어 있어 종류만 남긴다
            log.warn("변경 알림에 쓸 이름을 받지 못함 cause={}", e.getClass().getSimpleName());
            return null;
        }
    }
}
