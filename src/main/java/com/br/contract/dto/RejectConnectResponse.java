package com.br.contract.dto;

import com.br.contract.entity.ContractStatus;
import com.br.contract.entity.EndReason;

/** 연결 거절(API-CTR-09) 응답 */
public record RejectConnectResponse(ContractStatus status, EndReason endReason) {
}
