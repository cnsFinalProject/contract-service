package com.br.contract.dto;

import jakarta.validation.constraints.NotNull;

/**
 * 제안 철회(API-CTR-16) 요청.
 *
 * @param version 계약 상세(API-CTR-02)에서 받은 값
 */
public record OfferWithdrawRequest(@NotNull Integer version) {
}
