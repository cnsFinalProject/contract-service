package com.br.contract.dto;

import java.time.Instant;

/**
 * 조건 제안(API-CTR-15) 응답.
 *
 * @param counterRemaining 두 사람 합쳐 남은 역제안 수
 * @param turnExpiresAt    상대가 답할 기한. 보낸 때부터 24시간
 */
public record OfferProposeResponse(OfferResponse offer, int counterRemaining, Instant turnExpiresAt) {
}
