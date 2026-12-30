package com.br.contract.dto;

import jakarta.validation.constraints.NotNull;

/**
 * 조건 합의(API-CTR-18) 요청.
 *
 * @param version 계약 상세(API-CTR-02)에서 받은 값
 * @param offerId 동의하는 제안. 상대가 보낸 마지막 제안이어야 한다
 */
public record OfferAgreeRequest(@NotNull Integer version, @NotNull Long offerId) {
}
