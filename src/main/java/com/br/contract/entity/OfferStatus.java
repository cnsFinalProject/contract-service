package com.br.contract.entity;

/** 제안 상태(API Offer.status) */
public enum OfferStatus {

    /** 보냈고 아직 답이 없다 */
    PROPOSED,

    /** 상대가 합의했다 */
    ACCEPTED,

    /** 상대가 거절했다. 협상도 끝난다 */
    REJECTED,

    /** 상대가 역제안으로 답했다 */
    COUNTERED,

    /** 보낸 사람이 답을 받기 전에 거뒀다 */
    WITHDRAWN,

    /** 24시간 안에 답이 없었다. 협상도 끝난다 */
    EXPIRED
}
