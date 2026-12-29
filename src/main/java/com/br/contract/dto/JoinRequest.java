package com.br.contract.dto;

import com.br.contract.entity.ConnectMethod;
import com.br.contract.entity.PartyRole;
import jakarta.validation.constraints.NotNull;

/**
 * 계약 생성(API-CTR-04) 요청.
 * TODO(3.3.2.2 초대): inviteeLoginId
 *
 * @param myRole 요청한 사람의 역할. QR은 LENDER만 된다
 */
public record JoinRequest(@NotNull ConnectMethod method, @NotNull PartyRole myRole) {
}
