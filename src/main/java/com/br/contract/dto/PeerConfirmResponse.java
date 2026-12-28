package com.br.contract.dto;

import com.br.contract.entity.ContractStatus;
import java.time.Instant;

/** 상대 확인(API-CTR-07) 응답 */
public record PeerConfirmResponse(ContractStatus status, Instant confirmedAt) {
}
