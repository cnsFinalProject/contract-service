package com.br.contract.service;

import com.br.common.error.BusinessException;
import com.br.common.error.CommonErrorCode;
import com.br.contract.dto.ContractDetailResponse;
import com.br.contract.dto.MyAction;
import com.br.contract.entity.ConnectMethod;
import com.br.contract.entity.Contract;
import com.br.contract.entity.ContractStatus;
import com.br.contract.entity.ContractStatusHistory;
import com.br.contract.entity.EndReason;
import com.br.contract.entity.PartyRole;
import com.br.contract.entity.PeerLink;
import com.br.contract.repository.ContractRepository;
import com.br.contract.repository.ContractStatusHistoryRepository;
import com.br.contract.repository.PeerLinkRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 계약 목록과 상세 조회 */
@Service
@RequiredArgsConstructor
public class ContractQueryService {

    private static final Duration CONNECT_TTL = Duration.ofMinutes(3);
    private static final Duration DISBURSE_TTL = Duration.ofHours(24);
    private static final Duration OFFERS_KEEP = Duration.ofDays(30);

    private final ContractRepository contractRepository;
    private final PeerLinkRepository peerLinkRepository;
    private final ContractStatusHistoryRepository historyRepository;

    /** API-CTR-02 */
    @Transactional(readOnly = true)
    public ContractDetailResponse getDetail(Long contractId, Long userId) {
        Contract contract = contractRepository.findById(contractId)
                .orElseThrow(() -> new BusinessException(ContractErrorCode.CONTRACT_NOT_FOUND));
        PartyRole myRole = contract.roleOf(userId);
        if (myRole == null) {
            throw new BusinessException(CommonErrorCode.NOT_PARTY);
        }
        PeerLink link = peerLinkRepository.findById(contract.getLinkId()).orElseThrow();
        List<ContractStatusHistory> histories = historyRepository.findByContractIdOrderById(contractId);

        ContractStatus status = contract.getStatus();
        // 송금이 실패하면 CONCLUDED로 돌아와 다시 쌓인다. 서명이 끝난 시각은 처음 것이다
        Instant concludedAt = firstTimeOf(histories, ContractStatus.CONCLUDED);
        ContractStatusHistory end = endOf(contract, histories);
        Long enderId = end == null ? null : end.getActorId();
        // 서명이 끝난 뒤의 취소는 "연결이나 협상이 끝난" 것이 아니다
        boolean endedBeforeSigned = end != null && concludedAt == null;

        return ContractDetailResponse.builder()
                .contractId(contract.getId())
                .contractNo(contract.getContractNo())
                .method(link.getMethod())
                .status(status)
                .endReason(endReasonFor(userId, contract.getEndReason(), enderId))
                .myRole(myRole)
                .myAction(myAction(status, userId.equals(link.getRequesterId())))
                .version(contract.getVersion())
                .firstWithPeer(isFirstWithPeer(contract))
                .concludedAt(concludedAt)
                .disburseDueAt(plus(concludedAt, DISBURSE_TTL))
                // 초대는 수락하면 바로 협상이라 PEER_JOINED를 거치지 않는다
                .joinedAt(link.getMethod() == ConnectMethod.INVITE
                        ? link.getConnectedAt() : firstTimeOf(histories, ContractStatus.PEER_JOINED))
                .expiresAt(isConnecting(status) ? link.getCreatedAt().plus(CONNECT_TTL) : null)
                .connectedAt(link.getConnectedAt())
                .endedAt(endedBeforeSigned ? end.getCreatedAt() : null)
                .endedByRole(endedBeforeSigned && enderId != null ? contract.roleOf(enderId) : null)
                .closedAt(closedAt(contract, end))
                .offersPurgeAt(status == ContractStatus.ENDED ? end.getCreatedAt().plus(OFFERS_KEEP) : null)
                .build();
    }

    /** 안전 확인에서 멈춘 것은 멈춘 본인에게만 알린다. 상대에게는 흔한 종료와 구분되지 않게 QUIT으로 준다 */
    private static EndReason endReasonFor(Long userId, EndReason reason, Long enderId) {
        return reason == EndReason.SAFETY_STOP && !userId.equals(enderId) ? EndReason.QUIT : reason;
    }

    /**
     * 지금 할 일. 연결은 QR을 찍은 사람이 먼저 확인하고, 그다음 띄운 사람이 확인한다.
     * TODO(3.3.3 협상, 3.3.4 서명, 송금, 상환): 아직 판단할 데이터가 없는 단계는 null이다
     */
    private static MyAction myAction(ContractStatus status, boolean requester) {
        return switch (status) {
            case WAITING_PEER, PEER_JOINED -> requester ? MyAction.WAIT_PEER : MyAction.CONFIRM_PEER;
            case PEER_CONFIRMED -> requester ? MyAction.CONFIRM_PEER : MyAction.WAIT_PEER;
            // 명세에 값이 없어 정한 것: 보내는 중에는 두 사람 모두 결과를 기다린다
            case DISBURSING -> MyAction.WAIT_MONEY;
            case COMPLETED, CANCELLED, ENDED -> MyAction.NONE;
            case NEGOTIATING, SIGNING, CONCLUDED, REPAYING -> null;
        };
    }

    private boolean isFirstWithPeer(Contract contract) {
        if (contract.getLenderId() == null || contract.getBorrowerId() == null) {
            return false; // 상대가 아직 없다
        }
        return !contractRepository.existsOtherDisbursedContract(
                contract.getId(), contract.getLenderId(), contract.getBorrowerId());
    }

    private static Instant closedAt(Contract contract, ContractStatusHistory end) {
        return switch (contract.getStatus()) {
            case COMPLETED -> contract.getCompletedAt();
            case CANCELLED -> contract.getCancelledAt();
            case ENDED -> end.getCreatedAt();
            default -> null;
        };
    }

    private static boolean isConnecting(ContractStatus status) {
        return switch (status) {
            case WAITING_PEER, PEER_JOINED, PEER_CONFIRMED -> true;
            default -> false;
        };
    }

    /** 취소되거나 종료된 계약이면 그렇게 바뀐 행, 아니면 null */
    private static ContractStatusHistory endOf(Contract contract, List<ContractStatusHistory> histories) {
        ContractStatus status = contract.getStatus();
        if (status != ContractStatus.CANCELLED && status != ContractStatus.ENDED) {
            return null;
        }
        return histories.stream().filter(history -> history.getStatus() == status).findFirst()
                .orElseThrow(() -> new IllegalStateException("끝난 계약에 상태 이력이 없다: contractId=" + contract.getId()));
    }

    private static Instant firstTimeOf(List<ContractStatusHistory> histories, ContractStatus status) {
        return histories.stream()
                .filter(history -> history.getStatus() == status)
                .findFirst()
                .map(ContractStatusHistory::getCreatedAt)
                .orElse(null);
    }

    private static Instant plus(Instant time, Duration duration) {
        return time == null ? null : time.plus(duration);
    }
}
