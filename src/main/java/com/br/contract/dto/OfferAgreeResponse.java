package com.br.contract.dto;

import com.br.contract.entity.ContractStatus;

/**
 * 조건 합의(API-CTR-18) 응답.
 *
 * @param contractNo 차용증 문서번호
 * @param summary    합의한 조건
 */
public record OfferAgreeResponse(ContractStatus status, String contractNo, OfferTermsResponse summary) {
}
