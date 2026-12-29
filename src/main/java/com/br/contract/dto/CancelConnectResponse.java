package com.br.contract.dto;

import com.br.contract.entity.ContractStatus;
import com.br.contract.entity.EndReason;

/** 연결 취소(API-CTR-10) 응답 */
public record CancelConnectResponse(ContractStatus status, EndReason endReason) {
}
