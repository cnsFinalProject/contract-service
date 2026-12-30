package com.br.contract.dto;

import com.br.contract.entity.OfferStatus;
import com.br.contract.entity.PartyRole;
import java.time.Instant;
import java.util.List;

/**
 * 제안 하나(API Offer). 보낼 말은 로그에 남기지 않는다.
 *
 * @param round         화면의 차수. 1부터이고 거둔 제안은 세지 않는다
 * @param terms         상대가 거둔 제안이면 null
 * @param message       안 썼거나 상대가 거둔 제안이면 null
 * @param changedFields 거두지 않은 직전 제안과 달라진 칸. 첫 제안이면 빈 목록
 * @param respondedAt   답하거나 거둔 시각. 답을 기다리면 null
 */
public record OfferResponse(
        Long offerId,
        int round,
        PartyRole proposerRole,
        OfferTermsResponse terms,
        String message,
        List<String> changedFields,
        OfferStatus status,
        Instant createdAt,
        Instant respondedAt
) {

    /** 상대가 거둔 제안. 거뒀다는 것만 알리고 무엇을 썼는지는 비운다 */
    public OfferResponse withoutContent() {
        return new OfferResponse(offerId, round, proposerRole, null, null, List.of(), status, createdAt, respondedAt);
    }
}
