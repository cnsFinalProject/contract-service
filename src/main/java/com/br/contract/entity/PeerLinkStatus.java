package com.br.contract.entity;

/**
 * 연결 상태. 값은 DB tb_ctpt_lnkg_t.stts_cd의 CHECK 제약과 같다.
 * 앱이 보는 연결 단계는 계약 상태가 기준이고, 이 값은 계약 상태와 같은 트랜잭션에서 함께 바꾼다.
 */
public enum PeerLinkStatus {

    /** 상대를 기다림. 계약 WAITING_PEER */
    OPEN,
    /** 상대가 정해짐. 계약 PEER_JOINED, PEER_CONFIRMED */
    PAIRED,
    /** 두 사람 확인이 끝남. 계약 NEGOTIATING부터 */
    CONFIRMED,
    /** 상대 확인에서 거절함 */
    REJECTED,
    /** 연결 시간이 지남 */
    EXPIRED,
    /** 연결을 끊음 */
    CANCELLED
}
