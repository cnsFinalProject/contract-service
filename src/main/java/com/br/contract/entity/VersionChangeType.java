package com.br.contract.entity;

/** 계약 버전이 생긴 이유 */
public enum VersionChangeType {

    /** 협상에서 처음 합의함 */
    INITIAL,

    /** 체결한 뒤 조건을 바꿈 */
    AMENDMENT
}
