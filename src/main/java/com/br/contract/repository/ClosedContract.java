package com.br.contract.repository;

import com.br.contract.entity.Contract;
import java.time.Instant;

/**
 * 끝난 계약 조회 결과 한 행
 *
 * @param enderId  협상을 끝낸 회원. ENDED가 아니거나 시스템이 끝냈으면 null
 * @param closedAt 끝난 시각(완납, 취소, 협상 종료)
 */
public record ClosedContract(Contract contract, Long enderId, Instant closedAt) {
}
