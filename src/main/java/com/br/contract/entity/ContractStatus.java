package com.br.contract.entity;

/**
 * 계약 상태. 값은 DB tb_ctrt_m.stts_cd의 CHECK 제약, API 명세 코드 정의의 contract.status와 같다.
 */
public enum ContractStatus {

    /** 연결 대기. QR을 열었거나 초대를 보냄 */
    WAITING_PEER,
    /** 상대 확인 중. 상대가 QR을 찍음 */
    PEER_JOINED,
    /** 상대 확인 중. 찍은 사람이 맞아요를 누름 */
    PEER_CONFIRMED,
    /** 협상 중 */
    NEGOTIATING,
    /** 서명 대기. 합의해 원문이 생김 */
    SIGNING,
    /** 송금 대기. 두 사람이 서명함 */
    CONCLUDED,
    /** 보내는 중 */
    DISBURSING,
    /** 상환 중 */
    REPAYING,
    /** 완납 */
    COMPLETED,
    /** 취소됨. 연결 단계에서 끊긴 것도 이 값이고 종료 사유로 나눈다 */
    CANCELLED,
    /** 협상 종료. 서명 전에 끝남 */
    ENDED;

    /** 두 사람의 확인이 끝나기 전인 연결 단계 */
    public boolean isConnecting() {
        return switch (this) {
            case WAITING_PEER, PEER_JOINED, PEER_CONFIRMED -> true;
            default -> false;
        };
    }
}
