package com.br.contract.entity;

/** 초대 상태. 값은 DB tb_rmte_sign_dmnd_t.stts_cd의 CHECK 제약과 같다. */
public enum InviteStatus {
    /** 보냄. 받은 사람이 아직 열지 않았다 */
    SENT,
    /** 받은 사람이 열었고 아직 답하지 않았다 */
    OPENED,
    /** 받은 사람이 수락했다 */
    ACCEPTED,
    /** 3분 안에 답이 없었다 */
    EXPIRED,
    /** 보낸 사람이 거뒀다 */
    WITHDRAWN,
    /** 받은 사람이 거절했다 */
    DECLINED
}
