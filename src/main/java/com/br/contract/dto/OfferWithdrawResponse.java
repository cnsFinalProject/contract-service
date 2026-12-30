package com.br.contract.dto;

/** 제안 철회(API-CTR-16) 응답. 거둔 제안을 돌려준다 */
public record OfferWithdrawResponse(OfferResponse offer) {
}
