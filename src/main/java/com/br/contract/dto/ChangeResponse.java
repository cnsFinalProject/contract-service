package com.br.contract.dto;

import com.br.contract.entity.ChangeEndReason;
import com.br.contract.entity.ChangeSource;
import com.br.contract.entity.ChangeStatus;
import com.br.contract.entity.ChangeType;
import com.br.contract.entity.PartyRole;
import com.br.contract.entity.ScheduleItem;
import java.time.Instant;
import java.util.List;

/** 변경 요청 하나. before는 바꾸기 전 회차표, after는 바꿀 회차표다. endReason은 EXPIRED일 때만 있다. */
public record ChangeResponse(Long changeId, Long changeGroupId, int requestNo, ChangeType type,
        PartyRole requesterRole, List<ScheduleItem> before, List<ScheduleItem> after, String message,
        ChangeStatus status, Instant expiresAt, Instant signDueAt, ChangeEndReason endReason, String rejectReasonCode,
        String rejectMessage, ChangeSource source, Instant createdAt, Instant answeredAt, Instant appliedAt,
        Long batchId) {
}
