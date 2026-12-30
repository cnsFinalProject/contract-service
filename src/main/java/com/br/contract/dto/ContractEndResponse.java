package com.br.contract.dto;

import com.br.contract.entity.ContractStatus;
import com.br.contract.entity.EndReason;

/** 협상 종료(API-CTR-19) 응답 */
public record ContractEndResponse(ContractStatus status, EndReason endReason) {
}
