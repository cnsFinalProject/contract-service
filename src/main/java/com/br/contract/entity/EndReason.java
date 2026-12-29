package com.br.contract.entity;

/**
 * 계약이 끝난 이유. 값은 DB tb_ctrt_m.end_rsn_cd의 CHECK 제약, API 명세 코드 정의의 endReason과 같다.
 * 상태가 ENDED, CANCELLED일 때만 값이 있고 그 밖에는 null이다(DB ck_ctrt_end_rsn).
 */
public enum EndReason {

    // ENDED: 서명 전에 협상이 끝남
    REJECTED,
    PEER_DENIED,
    EXPIRED,
    COUNTER_LIMIT,
    SAFETY_STOP,
    QUIT,

    // CANCELLED: 서명 뒤 송금 전에 취소
    CANCEL_AGREED,
    UNSENT_24H,

    // CANCELLED: 연결 단계에서 끊김
    CONNECT_REJECTED,
    CONNECT_CANCELLED,
    CONNECT_EXPIRED,
    INVITE_DECLINED,
    INVITE_WITHDRAWN,
    INVITE_EXPIRED;

    /** QR로 연결하다가 협상을 시작하기 전에 끊긴 것 */
    public boolean isQrConnectEnded() {
        return switch (this) {
            case CONNECT_REJECTED, CONNECT_CANCELLED, CONNECT_EXPIRED -> true;
            default -> false;
        };
    }
}
