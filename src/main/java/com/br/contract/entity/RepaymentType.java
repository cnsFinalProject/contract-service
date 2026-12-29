package com.br.contract.entity;

/** 상환 유형. 회차 수로 정해진다 */
public enum RepaymentType {

    /** 한 번에 갚기 */
    LUMP_SUM,

    /** 나눠 갚기 */
    INSTALLMENT;

    public static RepaymentType of(int installmentCount) {
        return installmentCount == 1 ? LUMP_SUM : INSTALLMENT;
    }
}
