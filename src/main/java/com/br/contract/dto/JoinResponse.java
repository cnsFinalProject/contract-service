package com.br.contract.dto;

import com.br.contract.entity.ContractStatus;
import java.time.Instant;

/**
 * 계약 생성(API-CTR-04) 응답.
 *
 * @param token          QR에 넣을 무작위 값. 초대면 null
 * @param tokenExpiresAt QR 값의 만료 시각. 초대면 null
 * @param expiresAt      연결의 만료 시각
 */
public record JoinResponse(
        Long contractId,
        ContractStatus status,
        String token,
        Instant tokenExpiresAt,
        Instant expiresAt
) {
}
