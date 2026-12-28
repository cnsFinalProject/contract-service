package com.br.contract.event;

import com.br.contract.entity.Contract;
import com.br.contract.entity.PartyRole;
import java.util.List;

/**
 * 앱 화면과 알림함, 카카오톡으로 가는 신호(EVT-01, 토픽 signal). notification이 받는다.
 *
 * @param version         계약의 상태를 바꾼 뒤의 값. 앱은 이 값으로 늦게 온 신호를 가려낸다
 * @param targetUserIds   받을 사람. 여기 적은 사람에게만 간다
 * @param targetRoles     받을 사람의 역할. targetUserIds와 같은 순서다. 알림함이 이 값으로 탭을 가른다
 * @param inPerson        QR로 만난 계약인지. PEER_SIGNED와 OFFER_SENT에만 싣고 나머지는 null
 * @param actorNameMasked 행동한 사람의 가린 이름. 알림 문구에 이름을 쓰는 종류에만 싣고 나머지는 null
 */
public record SignalEvent(
        SignalType type,
        Long contractId,
        int version,
        List<Long> targetUserIds,
        List<PartyRole> targetRoles,
        Boolean inPerson,
        String actorNameMasked
) {

    /** 화면만 바꾸는 신호. 받을 사람은 계약의 당사자여야 한다 */
    public static SignalEvent screenOnly(SignalType type, Contract contract, Long targetUserId) {
        return new SignalEvent(type, contract.getId(), contract.getVersion(),
                List.of(targetUserId), List.of(contract.roleOf(targetUserId)), null, null);
    }

    /** 초대를 받았다는 신호. 받은 사람은 아직 당사자가 아니라 역할을 따로 받는다. 문구에 보낸 사람의 가린 이름을 쓴다 */
    public static SignalEvent invited(
            Contract contract, Long receiverId, PartyRole receiverRole, String senderNameMasked) {
        return new SignalEvent(
                SignalType.CONNECT_INVITED, contract.getId(), contract.getVersion(),
                List.of(receiverId), List.of(receiverRole), null, senderNameMasked);
    }
}
