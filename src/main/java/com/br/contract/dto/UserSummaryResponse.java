package com.br.contract.dto;

import java.time.LocalDate;

/**
 * INT-USR-01 응답 중 상대 정보(API Peer)를 만드는 데 쓰는 필드만 받는다. 모두 개인정보라 로그에 남기지 않는다.
 * 탈퇴했거나 가입이 만료된 회원이면 user가 네 값을 모두 null로 준다.
 *
 * @param birthDate 가리지 않은 생년월일. 앱에는 화면에 맞게 가려서 준다
 */
public record UserSummaryResponse(
        String name,
        LocalDate birthDate,
        String phoneMasked,
        String loginId
) {
}
