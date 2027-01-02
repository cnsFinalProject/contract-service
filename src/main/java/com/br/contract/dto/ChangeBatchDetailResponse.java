package com.br.contract.dto;

import com.br.contract.entity.ChangeBatchEndReason;
import com.br.contract.entity.ChangeBatchStatus;
import com.br.contract.entity.ChangeStatus;
import com.br.contract.entity.ScheduleItem;
import java.time.Instant;
import java.util.List;

/** API-CTR-37. signDueAt은 모두 수락했을 때만 있다. */
public record ChangeBatchDetailResponse(List<Item> items, ChangeBatchStatus status, Instant endedAt,
        ChangeBatchEndReason endReason, Instant signDueAt) {

    public record Item(Long contractId, String lenderName, ChangeStatus status, Instant expiresAt,
            List<ScheduleItem> after, boolean signed, RejectReason rejectReason) {
    }

    public record RejectReason(String code, String message) {
    }
}
