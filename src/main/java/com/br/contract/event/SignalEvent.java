package com.br.contract.event;

import com.br.contract.entity.Contract;
import java.util.List;

/**
 * 앱 화면과 알림함, 카카오톡으로 가는 신호(EVT-01, 토픽 signal). notification이 받는다.
 *
 * @param version         계약의 상태를 바꾼 뒤의 값. 앱은 이 값으로 늦게 온 신호를 가려낸다
 * @param targetUserIds   받을 사람. 여기 적은 사람에게만 간다
 * @param lenderUserId    빌려주는 사람. 알림함이 받을 사람과 견줘 「받을 약속」 탭에 넣는다
 * @param borrowerUserId  빌리는 사람. 알림함이 받을 사람과 견줘 「갚을 약속」 탭에 넣는다
 * @param inPerson        QR로 만난 계약인지. PEER_SIGNED와 OFFER_SENT에만 싣고 나머지는 null
 * @param actorNameMasked 행동한 사람의 가린 이름. 알림 문구에 이름을 쓰는 종류에만 싣고 나머지는 null
 */
public record SignalEvent(
        SignalType type,
        Long contractId,
        int version,
        List<Long> targetUserIds,
        Long lenderUserId,
        Long borrowerUserId,
        Boolean inPerson,
        String actorNameMasked
) {

    /** 화면만 바꾸는 신호 */
    public static SignalEvent screenOnly(SignalType type, Contract contract, Long... targetUserIds) {
        return new SignalEvent(type, contract.getId(), contract.getVersion(),
                List.of(targetUserIds), contract.getLenderId(), contract.getBorrowerId(), null, null);
    }

    /** 초대를 받았다는 신호. 문구에 보낸 사람의 가린 이름을 쓴다 */
    public static SignalEvent invited(Contract contract, Long receiverId, String senderNameMasked) {
        return toReceiver(SignalType.CONNECT_INVITED, contract, receiverId, senderNameMasked);
    }

    /** 제안을 받았다는 신호. QR로 만났으면 화면만 바꾸고, 초대로 연결했으면 알림함에도 남는다 */
    public static SignalEvent offerSent(
            Contract contract, Long receiverId, boolean inPerson, String proposerNameMasked) {
        return new SignalEvent(SignalType.OFFER_SENT, contract.getId(), contract.getVersion(), List.of(receiverId),
                contract.getLenderId(), contract.getBorrowerId(), inPerson, proposerNameMasked);
    }

    /** 보낸 사람이 초대를 거뒀다는 신호. 받은 사람의 화면만 바꾼다 */
    public static SignalEvent withdrawn(Contract contract, Long receiverId) {
        return toReceiver(SignalType.CONNECT_CANCELLED, contract, receiverId, null);
    }

    /** 초대를 받은 사람에게 보낸다. 수락하기 전에는 당사자가 아니라 계약의 빈 자리에 넣어 싣는다 */
    private static SignalEvent toReceiver(
            SignalType type, Contract contract, Long receiverId, String actorNameMasked) {
        Long lenderId = contract.getLenderId();
        Long borrowerId = contract.getBorrowerId();
        return new SignalEvent(
                type, contract.getId(), contract.getVersion(),
                List.of(receiverId), lenderId == null ? receiverId : lenderId,
                borrowerId == null ? receiverId : borrowerId, null, actorNameMasked);
    }

    /** 변경 요청 신호(RT-15). 문구에 이름을 쓰는 종류에만 행동한 사람의 가린 이름을 싣는다. */
    public static SignalEvent change(SignalType type, Contract contract, String actorNameMasked,
            Long... targetUserIds) {
        return new SignalEvent(type, contract.getId(), contract.getVersion(), List.of(targetUserIds),
                contract.getLenderId(), contract.getBorrowerId(), null, actorNameMasked);
    }
}
