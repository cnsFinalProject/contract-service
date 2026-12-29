package com.br.contract.dto;

import com.br.contract.entity.ConnectMethod;
import com.br.contract.entity.PartyRole;
import jakarta.validation.constraints.NotNull;

/**
 * 계약 생성(API-CTR-04) 요청.
 *
 * @param myRole         요청한 사람의 역할. QR은 LENDER만 된다
 * @param inviteeLoginId 초대할 상대의 아이디. 초대일 때만 쓰고 QR이면 보지 않는다. 로그에 남기지 않는다
 */
public record JoinRequest(@NotNull ConnectMethod method, @NotNull PartyRole myRole, String inviteeLoginId) {
}
