package com.br.contract.entity;

/** 계약에서 맡은 역할(API myRole, endedByRole) */
public enum PartyRole {

    /** 빌려주는 사람 */
    LENDER,

    /** 빌리는 사람 */
    BORROWER;

    /** 상대가 맡는 역할 */
    public PartyRole opposite() {
        return this == LENDER ? BORROWER : LENDER;
    }
}
