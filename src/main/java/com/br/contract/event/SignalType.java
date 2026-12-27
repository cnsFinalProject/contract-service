package com.br.contract.event;

/** 신호의 종류(EVT-01 type). 이름은 API 명세 RT-01~16과 같다 */
public enum SignalType {

    /** RT-01 아이디로 초대를 받음 */
    CONNECT_INVITED,

    /** RT-02 상대가 QR을 찍음 */
    CONNECT_JOINED,

    /** RT-05 상대가 연결을 끊음 */
    CONNECT_CANCELLED
}
