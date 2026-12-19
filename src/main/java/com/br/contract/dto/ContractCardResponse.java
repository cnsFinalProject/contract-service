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
 * TODO(3.3.10 변경): changePending
 *
 * @param contractNo       합의 전이면 null
 * @param endReason        끝난 이유. 진행 중이면 null. 상대가 안전 확인에서 멈췄으면(SAFETY_STOP) QUIT으로 준다
 * @param amount           약속한 원금(원). TODO(3.3.3 협상): 합의 전이면 마지막 제안 금액. 지금은 null이다
 * @param installmentCount 회차 수. 합의 전이면 null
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
        Instant updatedAt,
        Instant closedAt
) {
}
