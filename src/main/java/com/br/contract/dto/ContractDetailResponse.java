package com.br.contract.dto;

import com.br.contract.entity.ConnectMethod;
import com.br.contract.entity.ContractStatus;
import com.br.contract.entity.EndReason;
import com.br.contract.entity.PartyRole;
import java.time.Instant;
import lombok.Builder;

/**
 * 계약 상세(API ContractDetail). 명세의 나머지 필드는 그 값을 만드는 기능에서 더한다.
 * TODO(3.3.4 서명): checks, mySafetyCheck, document
 * TODO(취소): pendingCancel
 *
 * @param contractNo    합의 전이면 null
 * @param endReason     끝난 이유. 진행 중이면 null. 상대가 안전 확인에서 멈췄으면(SAFETY_STOP) QUIT으로 준다
 * @param version       협상 차례 대조용
 * @param peer          상대가 아직 없으면 null
 * @param turnRole      협상에서 지금 움직일 사람. 끝난 협상이면 마지막에 답하지 않은 사람이고, 합의한 뒤에는 null
 * @param turnExpiresAt 답 기한. 협상 중이 아니면 null
 * @param latestOffer   마지막 제안. 합의한 뒤에는 합의한 조건이다. 상대가 거뒀으면 status만 WITHDRAWN으로 주고 내용은 비운다
 * @param counterRemaining 두 사람 합쳐 남은 역제안 수. 협상 전이면 null
 * @param firstWithPeer 두 사람 사이에 돈이 오간 다른 계약이 없으면 true
 * @param concludedAt   두 사람 서명이 끝난 시각
 * @param disburseDueAt 송금 기한(concludedAt + 24시간)
 * @param joinedAt      상대가 연결된 시각(QR 찍음, 초대 수락)
 * @param expiresAt     연결 만료 시각. 연결 단계가 아니면 null
 * @param connectedAt   두 사람 확인이 끝나 협상 중이 된 시각
 * @param endedAt       연결이나 협상이 끝난 시각. 서명 뒤 취소와 완납은 null
 * @param endedByRole   연결이나 협상을 끝낸 사람. 기한이 지나 시스템이 끝냈으면 null
 * @param closedAt      계약이 끝난 시각(완납, 취소, 종료). 진행 중이면 null
 * @param offersPurgeAt 협상 기록을 지우는 시각(ENDED + 30일)
 * @param pendingChange 답이나 서명을 기다리는 변경 요청. 없으면 null
 * @param changeLimits  조회한 사람이 쓴 변경 횟수와 한도. 상환 중이 아니면 null
 */
@Builder(toBuilder = true)
public record ContractDetailResponse(
        Long contractId,
        String contractNo,
        ConnectMethod method,
        ContractStatus status,
        EndReason endReason,
        PartyRole myRole,
        MyAction myAction,
        int version,
        PeerResponse peer,
        PartyRole turnRole,
        Instant turnExpiresAt,
        OfferResponse latestOffer,
        Integer counterRemaining,
        boolean firstWithPeer,
        Instant concludedAt,
        Instant disburseDueAt,
        Instant joinedAt,
        Instant expiresAt,
        Instant connectedAt,
        Instant endedAt,
        PartyRole endedByRole,
        Instant closedAt,
        Instant offersPurgeAt,
        ChangeResponse pendingChange,
        BorrowedContractsResponse.Limits changeLimits
) {
}
