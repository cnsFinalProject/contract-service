package com.br.contract.dto;

import com.br.contract.entity.ContractStatus;

/** 초대 거절(API-CTR-14) 응답. 명세에 endReason이 없다. 끝난 이유는 계약 상세에서 읽는다 */
public record DeclineInviteResponse(ContractStatus status) {
}
