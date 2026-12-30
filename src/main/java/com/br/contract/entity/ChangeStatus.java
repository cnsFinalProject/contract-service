package com.br.contract.entity;

/** 변경 요청 상태. */
public enum ChangeStatus {
    /** 답을 기다림 */
    PENDING,
    /** 수락됨, 두 사람 서명을 기다림 */
    ACCEPTED,
    /** 계약에 적용됨 */
    APPLIED,
    REJECTED,
    /** 보낸 사람이 거둠 */
    WITHDRAWN,
    EXPIRED
}
