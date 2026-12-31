package com.br.contract.entity;

public enum ChangeBatchStatus {

    /** 답과 서명을 기다리는 중 */
    OPEN,

    /** 모든 약속이 바뀜 */
    CONFIRMED,

    /** 하나라도 거절 · 만료되거나 거둬서 모두 원래대로 */
    CANCELLED
}
