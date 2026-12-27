package com.br.contract.dto;

import jakarta.validation.constraints.NotNull;

/**
 * 연결 취소(API-CTR-10) 요청.
 *
 * @param version 계약 상세(API-CTR-02)에서 받은 값
 */
public record CancelConnectRequest(@NotNull Integer version) {
}
