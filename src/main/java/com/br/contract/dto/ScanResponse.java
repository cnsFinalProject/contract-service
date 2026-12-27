package com.br.contract.dto;

import java.time.Instant;

/**
 * QR 스캔(API-CTR-06) 응답.
 *
 * @param peer     QR을 띄운 사람
 * @param joinedAt 연결된 시각. 다시 찍어도 처음 값이고, 계약 상세의 joinedAt과 같다
 */
public record ScanResponse(Long contractId, PeerResponse peer, Instant joinedAt) {
}
