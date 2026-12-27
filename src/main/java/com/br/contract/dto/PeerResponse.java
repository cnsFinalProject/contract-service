package com.br.contract.dto;

import com.br.contract.util.NameMask;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * 상대 정보(API Peer). 개인정보라 로그에 남기지 않는다.
 *
 * @param name            실명 전체. 만난 사람이 맞는지 확인하는 데 쓴다
 * @param loginId         QR을 찍은 응답과, QR 연결이 끊긴 뒤에는 null
 * @param birthDateMasked 일을 가린 생년월일. 예: 1999.03.**
 * @param birthDate       생년월일 전체. 서명 전 확인 화면에서만 주고 나머지는 null
 */
public record PeerResponse(
        String name, String loginId, String birthDateMasked, LocalDate birthDate, String phoneMasked) {

    private static final DateTimeFormatter BIRTH_DATE_MASKED = DateTimeFormatter.ofPattern("yyyy.MM.'**'");

    /** QR을 찍은 사람에게 보여 줄 띄운 사람 */
    public static PeerResponse forScan(UserSummaryResponse user) {
        return new PeerResponse(user.name(), null, mask(user.birthDate()), null, user.phoneMasked());
    }

    /** @param beforeSign 서명 전 확인 화면인지 */
    public static PeerResponse forDetail(UserSummaryResponse user, boolean beforeSign) {
        return new PeerResponse(user.name(), user.loginId(), mask(user.birthDate()),
                beforeSign ? user.birthDate() : null, user.phoneMasked());
    }

    /** QR 연결이 끊긴 뒤. 앱이 「○○님이 연결을 끊었어요」를 띄울 이름만 준다 */
    public static PeerResponse nameOnly(UserSummaryResponse user) {
        return new PeerResponse(user.name(), null, null, null, null);
    }

    /** 초대받은 사람에게 보여 줄 보낸 사람(API-CTR-12). 이름과 휴대폰 일부만 준다 */
    public static PeerResponse forInvite(UserSummaryResponse sender) {
        return new PeerResponse(sender.name(), null, null, null, sender.phoneMasked());
    }

    /** 초대를 보낸 사람에게 보여 줄, 아직 수락하지 않은 상대. 이름은 일부만 준다 */
    public static PeerResponse forInvitee(UserSummaryResponse invitee) {
        return new PeerResponse(NameMask.mask(invitee.name()), invitee.loginId(), null, null, null);
    }

    private static String mask(LocalDate birthDate) {
        return birthDate == null ? null : birthDate.format(BIRTH_DATE_MASKED);
    }
}
