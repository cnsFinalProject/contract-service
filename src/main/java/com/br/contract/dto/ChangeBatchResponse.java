package com.br.contract.dto;

import java.util.List;

/** API-CTR-34 */
public record ChangeBatchResponse(Long batchId, List<ChangeResponse> changes) {
}
