package com.br.contract.dto;

import com.br.contract.entity.ContractStatus;
import com.br.contract.entity.EndReason;
import com.br.contract.entity.PartyRole;
import java.time.Instant;
import lombok.Builder;

/**
 * 계약 목록의 카드 한 장(API ContractCard). 명세의 나머지 필드는 그 값을 만드는 기능에서 더한다.
 * TODO(3.2.6.1 뒤): peerName
 * TODO(3.3.7 완납 이벤트): paidTotal. 저장할 컬럼이 먼저 필요하다
 *
 * @param contractNo       합의 전이면 null
 * @param endReason        끝난 이유. 진행 중이면 null. 상대가 안전 확인에서 멈췄으면(SAFETY_STOP) QUIT으로 준다
 * @param amount           약속한 원금(원). 합의 전이면 거두지 않은 마지막 제안의 금액이고, 제안이 없으면 null
 * @param installmentCount 회차 수. 합의 전이면 null
 * @param changePending    답이나 서명을 기다리는 변경 요청이 있는지
 * @param closedAt         계약이 끝난 시각(완납, 취소, 종료). 진행 중이면 null
 */
@Builder
public record ContractCardResponse(
        Long contractId,
        String contractNo,
        ContractStatus status,
        EndReason endReason,
        PartyRole myRole,
        Long amount,
        Integer installmentCount,
        MyAction myAction,
        boolean changePending,
        Instant updatedAt,
        Instant closedAt
) {
}
