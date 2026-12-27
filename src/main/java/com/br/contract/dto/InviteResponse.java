package com.br.contract.dto;

import com.br.contract.entity.PartyRole;
import java.time.Instant;

/**
 * 초대 조회(API-CTR-12) 응답. 초대받은 사람만 본다.
 *
 * @param creator   보낸 사람. 이름과 휴대폰 일부만 채운다
 * @param myRole    받은 사람이 맡을 역할. 보낸 사람이 고른 역할의 반대다
 * @param expiresAt 보낸 때부터 3분
 */
public record InviteResponse(PeerResponse creator, PartyRole myRole, Instant expiresAt) {
}
