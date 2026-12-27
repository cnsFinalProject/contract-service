package com.br.contract.entity;

/** 상태를 바꾼 주체. 값은 DB tb_ctrt_stts_hstry_l.actr_type_cd의 CHECK 제약과 같다. */
public enum ActorType {

    /** 회원이 바꿈 */
    USER,
    /** 기한 만료나 이벤트로 서비스가 바꿈 */
    SYSTEM
}
