package com.br.contract.dto;

/**
 * INT-USR-02 응답. 아이디로 찾은 초대 대상이다. 모두 개인정보라 로그에 남기지 않는다.
 * 없는 아이디와 가입이 만료된 회원은 user가 404 NOT_FOUND로 답해 여기까지 오지 않는다.
 *
 * @param nameMasked 이름 일부. user가 가려서 준다. 탈퇴한 회원이면 null
 * @param phoneLast4 휴대폰 뒤 네 자리. 탈퇴한 회원이면 null
 * @param status     user의 회원 상태 이름
 */
public record UserLookupResponse(
        Long userId,
        String nameMasked,
        String phoneLast4,
        String status
) {

    /**
     * 초대할 수 있는 회원인가. 가입을 마친 회원(ACTIVE)만이다.
     * 가입 중인 회원은 주계좌와 PIN이 없고 gateway가 계약 API를 막아 초대를 열 수 없다. 탈퇴와 정지도 user가 200으로 준다.
     */
    public boolean invitable() {
        return "ACTIVE".equals(status);
    }
}
