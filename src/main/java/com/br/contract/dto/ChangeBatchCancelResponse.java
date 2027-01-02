package com.br.contract.dto;

import com.br.contract.entity.ChangeBatchStatus;

/** API-CTR-35 */
public record ChangeBatchCancelResponse(Long batchId, ChangeBatchStatus status) {
}
