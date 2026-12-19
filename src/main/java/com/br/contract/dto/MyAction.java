package com.br.contract.dto;

/** 조회한 사람이 지금 할 일(API myAction). DB에 저장하지 않고 조회할 때 계산한다 */
public enum MyAction {

    // 연결
    CONFIRM_PEER, WAIT_PEER,

    // 협상
    PROPOSE, RESPOND_OFFER, WAIT_OFFER,

    // 서명
    SAFETY_CHECK, SIGN, WAIT_PEER_SIGN,

    // 송금 대기
    SEND_MONEY, WAIT_MONEY, RESPOND_CANCEL,

    // 상환, 변경
    REPAY, WAIT_REPAYMENT, RESPOND_CHANGE, SIGN_CHANGE, WAIT_CHANGE,

    /** 끝난 계약 */
    NONE
}
