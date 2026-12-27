package com.br.contract.dto;

import java.time.format.DateTimeFormatter;

/**
 * 상대 정보(API Peer). 개인정보라 로그에 남기지 않는다.
 * TODO(7단계 계약 상세): loginId, birthDate
 *
 * @param name            실명 전체. 만난 사람이 맞는지 확인하는 데 쓴다
 * @param birthDateMasked 일을 가린 생년월일. 예: 1999.03.**
 */
public record PeerResponse(String name, String birthDateMasked, String phoneMasked) {

    private static final DateTimeFormatter BIRTH_DATE_MASKED = DateTimeFormatter.ofPattern("yyyy.MM.'**'");

    public static PeerResponse from(UserSummaryResponse user) {
        return new PeerResponse(
                user.name(),
                user.birthDate() == null ? null : user.birthDate().format(BIRTH_DATE_MASKED),
                user.phoneMasked());
    }
}
