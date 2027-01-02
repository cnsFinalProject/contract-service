package com.br.contract.service;

import com.br.common.error.BusinessException;
import com.br.common.error.CommonErrorCode;
import com.br.common.event.EventPublisher;
import com.br.contract.client.RemainingInstallmentsResponse;
import com.br.contract.dto.ChangeBatchRequest;
import com.br.contract.dto.ChangeProposeResponse;
import com.br.contract.dto.ChangeResponse;
import com.br.contract.dto.ChangeValidateRequest;
import com.br.contract.entity.ChangeBatch;
import com.br.contract.entity.ChangeBatchEndReason;
import com.br.contract.entity.ChangeEndReason;
import com.br.contract.entity.ChangeBatchStatus;
import com.br.contract.entity.ChangeRequest;
import com.br.contract.entity.ChangeStatus;
import com.br.contract.entity.Contract;
import com.br.contract.entity.ContractVersion;
import com.br.contract.event.ChangeAcceptedEvent;
import com.br.contract.event.ChangeAnsweredEvent;
import com.br.contract.event.ChangeAnsweredEvent.Answer;
import com.br.contract.event.SignalEvent;
import com.br.contract.event.SignalType;
import com.br.contract.repository.ChangeBatchRepository;
import com.br.contract.repository.ChangeRequestRepository;
import com.br.contract.repository.ContractRepository;
import com.br.contract.repository.ContractVersionRepository;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 변경 요청의 저장. 메서드 하나가 한 트랜잭션이고, 다른 서비스를 부르는 일은 ChangeService가 한다.
 * 계약 행을 잠그는 것이 트랜잭션의 첫 조회여야 한다. 다른 조회를 먼저 하면 잠근 뒤에도 옛 요청 목록이 나온다(REPEATABLE READ).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChangeTransaction {

    private final ContractRepository contractRepository;
    private final ChangeRequestRepository changeRequestRepository;
    private final ChangeBatchRepository changeBatchRepository;
    private final ContractVersionRepository contractVersionRepository;
    private final ChangeRequestService changeRequestService;
    private final EventPublisher eventPublisher;

    /**
     * API-CTR-29 · 34. 하나라도 보낼 수 없으면 아무것도 저장하지 않는다.
     *
     * @param batch 여러 장을 한 묶음으로 보내는지
     * @param currents 계약마다 trade가 준 남은 회차
     */
    @Transactional
    public List<ChangeProposeResponse> propose(Long userId, List<ChangeBatchRequest.Item> items,
            String assistantDraftId, boolean batch, Map<Long, RemainingInstallmentsResponse> currents,
            String actorNameMasked) {
        Map<Long, Contract> contracts = lockAll(items.stream().map(ChangeBatchRequest.Item::contractId).toList());
        Long batchId = batch ? changeBatchRepository.save(ChangeBatch.open(userId, assistantDraftId)).getId() : null;
        // 묶음은 답 기한이 모두 같아야 한꺼번에 끝난다
        Instant now = now();
        List<ChangeProposeResponse> responses = new ArrayList<>();
        for (ChangeBatchRequest.Item item : items) {
            Contract contract = contracts.get(item.contractId());
            // trade를 부르는 사이에 바뀌었을 수 있어 잠근 뒤 다시 본다
            ChangeHistory history = changeRequestService.requireSendable(contract, userId, item.type(),
                    assistantDraftId != null);
            changeRequestService.requireSchedule(
                    new ChangeValidateRequest(contract.getId(), item.type(), item.newSchedule()),
                    currents.get(contract.getId()), history);

            ChangeRequest change = changeRequestRepository.save(ChangeRequest.propose(contract.getId(), userId,
                    history.nextChangeNo(userId), history.nextRequestNo(userId), item.type(), item.newSchedule(),
                    item.message(), assistantDraftId, batchId, now));
            history.add(change);
            signal(SignalType.CHANGE_PROPOSED, contract, actorNameMasked, peerOf(contract, userId));
            answered(change, Answer.SENT);
            log.info("변경 요청 보냄 contractId={} changeId={} batchId={}", contract.getId(), change.getId(), batchId);
            responses.add(new ChangeProposeResponse(history.toResponse(change, contract), history.limits(userId)));
        }
        return responses;
    }

    /** API-CTR-30 */
    @Transactional
    public ChangeResponse withdraw(Long userId, Long changeId, Collection<Long> contractIds, String actorNameMasked) {
        Map<Long, Contract> contracts = lockAll(contractIds);
        ChangeRequest change = findChange(changeId);
        Contract contract = contracts.get(change.getContractId());
        requireParty(contract, userId);
        if (!change.getRequesterId().equals(userId)) {
            throw new BusinessException(ContractErrorCode.ROLE_NOT_ALLOWED);
        }
        if (change.getBatchId() != null) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE,
                    "여러 약속을 함께 보낸 요청은 한꺼번에만 거둘 수 있어요.", Map.of());
        }
        Instant now = now();
        if (!change.isAnswerable(now)) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
        withdraw(change, contract, actorNameMasked, now);
        return changeRequestService.history(contract).toResponse(change, contract);
    }

    /** API-CTR-32. 묶음에 든 요청이면 묶음 전체가 끝난다. */
    @Transactional
    public ChangeResponse reject(Long userId, Long changeId, Collection<Long> contractIds, String reasonCode,
            String message, String actorNameMasked) {
        Map<Long, Contract> contracts = lockAll(contractIds);
        ChangeRequest change = findChange(changeId);
        Contract contract = contracts.get(change.getContractId());
        Instant now = now();
        requireAnswerable(change, contract, userId, now);
        change.reject(reasonCode, message, now);
        signal(SignalType.CHANGE_REJECTED, contract, actorNameMasked, change.getRequesterId());
        answered(change, Answer.REJECTED);
        if (change.getBatchId() != null) {
            // 나머지 요청은 답을 받지 않고 끝난다. ai는 묶음을 끝낸 약속의 소식만 받는다(EVT-07)
            for (ChangeRequest other : openIn(change.getBatchId())) {
                undoAccept(other);
                other.withdraw(now);
                Contract otherContract = contracts.get(other.getContractId());
                if (!otherContract.getLenderId().equals(userId)) {
                    signal(SignalType.CHANGE_BATCH_ENDED, otherContract, null, otherContract.getLenderId());
                }
            }
            findBatch(change.getBatchId()).cancel(ChangeBatchEndReason.REJECTED, now);
        }
        log.info("변경 요청 거절 contractId={} changeId={} batchId={}", contract.getId(), changeId, change.getBatchId());
        return changeRequestService.history(contract).toResponse(change, contract);
    }

    /**
     * API-CTR-31. 새 차용증을 저장하고 요청을 수락으로 바꾼다(P4). 바뀐 일정은 두 사람이 모두 서명해야 효력이 생기므로
     * change-accepted(EVT-06)는 여기서 보내지 않는다.
     */
    @Transactional
    public ChangeResponse accept(Long userId, Long changeId, Collection<Long> contractIds, ContractVersion version,
            String actorNameMasked) {
        Map<Long, Contract> contracts = lockAll(contractIds);
        ChangeRequest change = findChange(changeId);
        Contract contract = contracts.get(change.getContractId());
        Instant now = now();
        requireAnswerable(change, contract, userId, now);
        change.accept(contractVersionRepository.saveAndFlush(version).getId(), now);
        if (change.getBatchId() != null) {
            List<ChangeRequest> changes = changeRequestRepository.findByBatchIdOrderByContractId(change.getBatchId());
            if (changes.stream().allMatch(each -> each.getStatus() == ChangeStatus.ACCEPTED)) {
                changes.forEach(each -> each.extendSignDue(now));
            }
        }
        signal(SignalType.CHANGE_ACCEPTED, contract, actorNameMasked, change.getRequesterId());
        log.info("변경 요청 상태 변경 contractId={} changeId={} from={} to={}", contract.getId(), changeId,
                ChangeStatus.PENDING, ChangeStatus.ACCEPTED);
        return changeRequestService.history(contract).toResponse(change, contract);
    }

    /**
     * API-CTR-36. 묶음이 확정되기 전에 자기 수락을 취소한다. 답 기한은 처음 그대로라 이미 지났으면 바로 끝난다.
     * 하나만 보낸 요청은 수락을 취소할 수 없고 서명 기한이 지나면 끝난다.
     */
    @Transactional
    public ChangeResponse cancelAccept(Long userId, Long changeId, Collection<Long> contractIds,
            String actorNameMasked) {
        Map<Long, Contract> contracts = lockAll(contractIds);
        ChangeRequest change = findChange(changeId);
        Contract contract = contracts.get(change.getContractId());
        requireParty(contract, userId);
        if (change.getRequesterId().equals(userId)) {
            throw new BusinessException(ContractErrorCode.ROLE_NOT_ALLOWED);
        }
        if (change.getBatchId() == null || change.getStatus() != ChangeStatus.ACCEPTED) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
        // 서명 기한이 이미 지났으면 취소가 아니라 서명 기한 만료로 끝낸다
        expireIfOverdue(change, contracts);
        if (change.getStatus() == ChangeStatus.ACCEPTED) {
            undoAccept(change);
            signal(SignalType.CHANGE_ACCEPT_CANCELLED, contract, actorNameMasked, change.getRequesterId());
            log.info("변경 요청 상태 변경 contractId={} changeId={} from={} to={}", contract.getId(), changeId,
                    ChangeStatus.ACCEPTED, ChangeStatus.PENDING);
            expireIfOverdue(change, contracts);
        }
        return changeRequestService.history(contract).toResponse(change, contract);
    }

    /** API-CTR-35 */
    @Transactional
    public void cancelBatch(Long userId, Long batchId, Collection<Long> contractIds, String actorNameMasked) {
        Map<Long, Contract> contracts = lockAll(contractIds);
        ChangeBatch batch = findBatch(batchId);
        if (!batch.getRequesterId().equals(userId)) {
            throw new BusinessException(CommonErrorCode.NOT_PARTY);
        }
        if (batch.getStatus() != ChangeBatchStatus.OPEN) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
        Instant now = now();
        for (ChangeRequest change : openIn(batchId)) {
            if (change.getStatus() == ChangeStatus.PENDING && !change.isAnswerable(now)) {
                throw new BusinessException(CommonErrorCode.INVALID_STATE);
            }
            withdraw(change, contracts.get(change.getContractId()), actorNameMasked, now);
        }
        batch.cancel(ChangeBatchEndReason.WITHDRAWN, now);
    }

    /**
     * API-CTR-22. 두 사람이 새 차용증에 모두 서명한 변경을 적용한다. 묶음이면 모든 약속의 서명이 끝났을 때 함께 적용한다.
     * 서명이 모두 있는지는 부르는 쪽이 마지막 서명을 저장하는 트랜잭션에서 확인한다.
     * TODO(3.3.4 서명): 서명 저장과 이 메서드를 부르는 API. 서명 표에 넣을 본인인증 번호와 서명값이 정해져야 한다.
     * document에 알리는 contract-concluded(EVT-04)도 서명 목록이 있어야 해서 그때 보낸다
     */
    @Transactional
    public void apply(Long changeId, Collection<Long> contractIds) {
        Map<Long, Contract> contracts = lockAll(contractIds);
        ChangeRequest signed = findChange(changeId);
        List<ChangeRequest> changes = signed.getBatchId() == null ? List.of(signed)
                : changeRequestRepository.findByBatchIdOrderByContractId(signed.getBatchId());
        Instant now = now();
        if (changes.stream().anyMatch(each ->
                each.getStatus() != ChangeStatus.ACCEPTED || each.overdue(now) != null)) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE);
        }
        for (ChangeRequest change : changes) {
            Contract contract = contracts.get(change.getContractId());
            ContractVersion version = contractVersionRepository.findById(change.getResultVersionId()).orElseThrow();
            change.apply(now);
            contract.useDocumentVersion(version.getVersion());
            eventPublisher.publish("change-accepted", contract.getId().toString(),
                    new ChangeAcceptedEvent(contract.getId(), change.getId(), version.getVersion(),
                            version.getContractNo(), change.getSchedule()));
            signal(SignalType.CHANGE_APPLIED, contract, null, contract.getLenderId(), contract.getBorrowerId());
            answered(change, Answer.APPLIED);
            log.info("변경 요청 상태 변경 contractId={} changeId={} from={} to={}", contract.getId(), change.getId(),
                    ChangeStatus.ACCEPTED, ChangeStatus.APPLIED);
        }
        if (signed.getBatchId() != null) {
            findBatch(signed.getBatchId()).confirm(now);
        }
    }

    /** API-CTR-22. 서명하려는데 남은 돈이 새 일정의 합과 달라졌으면 그 변경을 바로 끝낸다 */
    @Transactional
    public void endByScheduleChange(Long changeId, Collection<Long> contractIds) {
        Map<Long, Contract> contracts = lockAll(contractIds);
        ChangeRequest change = findChange(changeId);
        if (change.getStatus() == ChangeStatus.ACCEPTED) {
            end(change, contracts, ChangeEndReason.SCHEDULE_CHANGED, now());
        }
    }

    /** 답 기한이나 서명 기한이 지난 요청을 끝낸다. 묶음에 든 요청이면 묶음 전체를 끝낸다. 그 사이 답이 왔으면 아무것도 하지 않는다. */
    @Transactional
    public void expire(Long changeId, Collection<Long> contractIds) {
        Map<Long, Contract> contracts = lockAll(contractIds);
        expireIfOverdue(findChange(changeId), contracts);
    }

    private void expireIfOverdue(ChangeRequest change, Map<Long, Contract> contracts) {
        Instant now = now();
        ChangeEndReason reason = change.overdue(now);
        if (reason != null) {
            end(change, contracts, reason, now);
        }
    }

    /** 효력 없이 끝낸다. 묶음에 든 요청이면 묶음 전체가 원래대로 돌아간다 */
    private void end(ChangeRequest change, Map<Long, Contract> contracts, ChangeEndReason reason, Instant now) {
        List<ChangeRequest> expired =
                change.getBatchId() == null ? List.of(change) : openIn(change.getBatchId());
        for (ChangeRequest each : expired) {
            Contract contract = contracts.get(each.getContractId());
            boolean accepted = each.getStatus() == ChangeStatus.ACCEPTED;
            undoAccept(each);
            if (reason == ChangeEndReason.ANSWER_EXPIRED && accepted) {
                // 수락한 사람까지 답하지 않은 것으로 남기지 않는다. 다른 사람이 거절했을 때와 같이 끝낸다
                each.withdraw(now);
                signal(SignalType.CHANGE_BATCH_ENDED, contract, null, contract.getLenderId());
                continue;
            }
            each.expire(reason, now);
            signal(switch (reason) {
                case ANSWER_EXPIRED -> SignalType.CHANGE_EXPIRED;
                case SIGN_EXPIRED -> SignalType.CHANGE_SIGN_EXPIRED;
                case SCHEDULE_CHANGED -> SignalType.CHANGE_VOIDED;
            }, contract, null,
                    contract.getLenderId(), contract.getBorrowerId());
        }
        answered(change, Answer.EXPIRED);
        if (change.getBatchId() != null) {
            findBatch(change.getBatchId()).cancel(switch (reason) {
                case ANSWER_EXPIRED -> ChangeBatchEndReason.EXPIRED;
                case SIGN_EXPIRED -> ChangeBatchEndReason.SIGN_EXPIRED;
                case SCHEDULE_CHANGED -> ChangeBatchEndReason.SCHEDULE_CHANGED;
            }, now);
        }
        log.info("변경 요청 만료 changeId={} batchId={} reason={}", change.getId(), change.getBatchId(), reason);
    }

    private void withdraw(ChangeRequest change, Contract contract, String actorNameMasked, Instant now) {
        undoAccept(change);
        change.withdraw(now);
        signal(SignalType.CHANGE_WITHDRAWN, contract, actorNameMasked, peerOf(contract, change.getRequesterId()));
        answered(change, Answer.WITHDRAWN);
        log.info("변경 요청 거둠 contractId={} changeId={}", contract.getId(), change.getId());
    }

    /** 여러 계약을 잠글 때 서로 기다리지 않게 늘 번호 순서로 잠근다 */
    private Map<Long, Contract> lockAll(Collection<Long> contractIds) {
        Map<Long, Contract> contracts = new HashMap<>();
        contractIds.stream().distinct().sorted().forEach(id -> contracts.put(id,
                contractRepository.findByIdForUpdate(id).orElseThrow(() ->
                        new BusinessException(ContractErrorCode.CONTRACT_NOT_FOUND, Map.of("contractId", id)))));
        return contracts;
    }

    /** 묶음에서 아직 끝나지 않은 요청. 수락했지만 효력이 없는 요청도 들어간다 */
    private List<ChangeRequest> openIn(Long batchId) {
        return changeRequestRepository.findByBatchIdOrderByContractId(batchId).stream()
                .filter(r -> r.getStatus() == ChangeStatus.PENDING || r.getStatus() == ChangeStatus.ACCEPTED)
                .toList();
    }

    /**
     * 수락한 요청이면 답을 기다리던 때로 되돌리고 효력이 없는 새 차용증을 지운다. 외래 키가 서로를 가리켜 이 순서로만 지워진다.
     * TODO(결정필요): INT-DOC-04는 documentId로 지우는데 그 번호를 둘 컬럼이 없어 document의 원문은 아직 지우지 않는다.
     * 다시 수락하면 document가 그 원문을 다시 주고, 새 변경을 수락하면 새것으로 바꾼다.
     */
    private void undoAccept(ChangeRequest change) {
        if (change.getStatus() != ChangeStatus.ACCEPTED) {
            return;
        }
        Long versionId = change.getResultVersionId();
        change.cancelAccept();
        changeRequestRepository.flush();
        contractVersionRepository.deleteById(versionId);
        contractVersionRepository.flush();
    }

    private ChangeRequest findChange(Long changeId) {
        return changeRequestRepository.findById(changeId)
                .orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND));
    }

    private ChangeBatch findBatch(Long batchId) {
        return changeBatchRepository.findById(batchId)
                .orElseThrow(() -> new BusinessException(CommonErrorCode.NOT_FOUND));
    }

    private void signal(SignalType type, Contract contract, String actorNameMasked, Long... targetUserIds) {
        eventPublisher.publish("signal", contract.getId().toString(),
                SignalEvent.change(type, contract, actorNameMasked, targetUserIds));
    }

    /** 도우미 요청안으로 보낸 요청만 ai에 알린다(EVT-07) */
    private void answered(ChangeRequest change, Answer answer) {
        if (change.getAssistantDraftId() == null) {
            return;
        }
        eventPublisher.publish("change-answered", change.getContractId().toString(),
                new ChangeAnsweredEvent(change.getContractId(), change.getId(), change.getAssistantDraftId(), answer,
                        change.getRejectReasonCode(), change.getRejectMessage()));
    }

    private static void requireParty(Contract contract, Long userId) {
        if (contract.roleOf(userId) == null) {
            throw new BusinessException(CommonErrorCode.NOT_PARTY);
        }
    }

    /** 요청을 받은 사람이 아직 답할 수 있는지 (API-CTR-31 · 32) */
    static void requireAnswerable(ChangeRequest change, Contract contract, Long userId, Instant now) {
        requireParty(contract, userId);
        if (change.getRequesterId().equals(userId)) {
            throw new BusinessException(ContractErrorCode.ROLE_NOT_ALLOWED);
        }
        if (!change.isAnswerable(now)) {
            // 답 기한이 지났으면 만료 처리가 아직 돌지 않았어도 기한이 지났다고 알린다
            throw new BusinessException(
                    change.getStatus() == ChangeStatus.PENDING || change.getStatus() == ChangeStatus.EXPIRED
                            ? ContractErrorCode.CHANGE_EXPIRED : CommonErrorCode.INVALID_STATE);
        }
    }

    private static Long peerOf(Contract contract, Long userId) {
        return userId.equals(contract.getLenderId()) ? contract.getBorrowerId() : contract.getLenderId();
    }

    /** DB가 밀리초까지만 남겨 응답과 저장된 시각이 같도록 맞춘다 */
    private static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MILLIS);
    }
}
