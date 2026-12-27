package com.br.contract.entity;

/** QR 발급 기록의 상태. 값은 DB tb_qrcd_issu_l.stts_cd의 CHECK 제약과 같다. */
public enum QrIssueStatus {

    /** 지금 쓸 수 있는 QR. 만료 시각이 지났는지는 expiresAt으로 따로 본다 */
    ISSUED,
    /** 상대가 찍음 */
    SCANNED,
    /** 새 QR로 바뀌거나 연결을 취소해 버림 */
    EXPIRED,
    /** DB에 있는 값이고 아직 넣는 곳이 없다 */
    FAILED
}
