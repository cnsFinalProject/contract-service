package com.br.contract.dto;

import com.br.contract.entity.ContractStatus;
import com.br.contract.entity.PartyRole;

/**
 * 연결 승인(API-CTR-08) 응답.
 *
 * @param turnRole 첫 제안을 할 사람. 늘 빌리는 사람이다
 */
public record ConnectedResponse(ContractStatus status, PartyRole turnRole) {
}
