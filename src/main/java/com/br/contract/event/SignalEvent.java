package com.br.contract.event;

import java.util.List;

/**
 * 앱 화면과 알림함, 카카오톡으로 가는 신호(EVT-01, 토픽 signal). notification이 받는다.
 *
 * @param version         계약의 상태를 바꾼 뒤의 값. 앱은 이 값으로 늦게 온 신호를 가려낸다
 * @param targetUserIds   받을 사람. 여기 적은 사람에게만 간다
 * @param inPerson        QR로 만난 계약인지. PEER_SIGNED와 OFFER_SENT에만 싣고 나머지는 null
 * @param actorNameMasked 행동한 사람의 가린 이름. 알림 문구에 이름을 쓰는 종류에만 싣고 나머지는 null
 */
public record SignalEvent(
        SignalType type,
        Long contractId,
        int version,
        List<Long> targetUserIds,
        Boolean inPerson,
        String actorNameMasked
) {

    /** 화면만 바꾸는 신호 */
    public static SignalEvent screenOnly(SignalType type, Long contractId, int version, Long targetUserId) {
        return new SignalEvent(type, contractId, version, List.of(targetUserId), null, null);
    }

    /** 초대를 받았다는 신호. 알림 문구에 보낸 사람의 가린 이름을 쓴다 */
    public static SignalEvent invited(Long contractId, int version, Long receiverId, String senderNameMasked) {
        return new SignalEvent(
                SignalType.CONNECT_INVITED, contractId, version, List.of(receiverId), null, senderNameMasked);
    }
}
