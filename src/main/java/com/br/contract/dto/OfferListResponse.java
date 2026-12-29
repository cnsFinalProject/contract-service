package com.br.contract.dto;

import java.util.List;

/**
 * 협상 기록 조회(API-CTR-17) 응답.
 *
 * @param items      보낸 순서. 내가 거둔 제안은 넣고 상대가 거둔 제안은 뺀다
 * @param finalTerms 협상을 마친 뒤의 마지막 조건. 협상 중이거나 제안이 없었으면 null
 */
public record OfferListResponse(List<OfferResponse> items, OfferTermsResponse finalTerms) {
}
