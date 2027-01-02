package com.br.contract.entity;

/** 변경 요청이 만료된 이유 (tb_chg_dmnd_t.end_rsn_cd). 답할 기한이 지남 · 서명 기한이 지남 · 그사이 남은 돈이 바뀜 */
public enum ChangeEndReason {
    ANSWER_EXPIRED, SIGN_EXPIRED, SCHEDULE_CHANGED
}
