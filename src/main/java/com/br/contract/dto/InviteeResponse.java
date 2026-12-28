package com.br.contract.dto;

/**
 * 초대 대상 조회(API-CTR-11) 응답. 보내는 사람이 상대가 맞는지 알아볼 만큼만 준다.
 *
 * @param nameMasked 이름 일부. user가 가려서 준 그대로다
 * @param phoneLast4 휴대폰 뒤 네 자리
 */
public record InviteeResponse(String nameMasked, String phoneLast4) {
}
