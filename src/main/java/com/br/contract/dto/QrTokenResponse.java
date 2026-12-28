package com.br.contract.dto;

import java.time.Instant;

/**
 * QR 갱신(API-CTR-05) 응답.
 *
 * @param token          QR에 넣을 무작위 값
 * @param tokenExpiresAt QR 값의 만료 시각
 * @param expiresAt      연결의 만료 시각. 갱신해도 늘어나지 않는다
 */
public record QrTokenResponse(String token, Instant tokenExpiresAt, Instant expiresAt) {
}
