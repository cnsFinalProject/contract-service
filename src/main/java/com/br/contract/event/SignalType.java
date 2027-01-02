package com.br.contract.event;

/** 신호의 종류(EVT-01 type). 이름은 API 명세 RT-01~16과 같다 */
public enum SignalType {

    /** RT-01 아이디로 초대를 받음 */
    CONNECT_INVITED,

    /** RT-02 상대가 QR을 찍음 */
    CONNECT_JOINED,

    /** RT-03 찍은 사람이 「맞아요」를 누름 */
    CONNECT_PEER_CONFIRMED,

    /** RT-04 두 사람의 확인이 끝나 협상이 시작됨 */
    CONNECT_CONFIRMED,

    /** RT-05 상대가 「아니에요」를 누름 */
    CONNECT_REJECTED,

    /** RT-05 상대가 연결을 끊음 */
    CONNECT_CANCELLED,

    /** RT-06 조건을 제안하거나 역제안함 */
    OFFER_SENT,

    /** RT-06 보낸 제안을 거둠 */
    OFFER_WITHDRAWN,

    /** RT-07 조건에 합의해 서명 단계로 넘어감 */
    AGREED,

    /** RT-07 협상이 끝남. 이유는 싣지 않는다 */
    ENDED,

    /** RT-15 변경 요청이 옴 */
    CHANGE_PROPOSED,

    /** RT-15 보낸 사람이 변경 요청을 거둠 */
    CHANGE_WITHDRAWN,

    /** RT-15 변경 요청이 거절됨 */
    CHANGE_REJECTED,

    /** RT-15 변경 요청을 수락함. 새 차용증에 서명해야 바뀐다 */
    CHANGE_ACCEPTED,
    /** RT-15 묶음에 든 요청의 수락을 취소함 */
    CHANGE_ACCEPT_CANCELLED,
    /** RT-15 답 기한이 지남 */
    CHANGE_EXPIRED,
    /** RT-15 새 차용증에 서명할 기한이 지남 */
    CHANGE_SIGN_EXPIRED,

    /** RT-15 두 사람이 모두 서명해 새 일정이 적용됨 */
    CHANGE_APPLIED,
    /** RT-15 서명하는 사이 남은 돈이 바뀌어 변경 요청이 끝남 */
    CHANGE_VOIDED,
    /** RT-15 함께 보낸 다른 약속 때문에 변경 요청이 끝남 */
    CHANGE_BATCH_ENDED
}
