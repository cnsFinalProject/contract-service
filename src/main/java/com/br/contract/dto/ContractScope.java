package com.br.contract.dto;

/** 계약 목록의 범위(API-CTR-01 scope) */
public enum ContractScope {

    /** 홈. 아직 끝나지 않은 계약 */
    ACTIVE,

    /** 끝난 계약(완납, 취소, 협상 종료) */
    CLOSED
}
