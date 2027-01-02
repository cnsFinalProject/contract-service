package com.br.contract.dto;

import com.br.contract.entity.ChangeSource;
import com.br.contract.entity.ChangeType;
import com.br.contract.entity.ScheduleItem;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

/** API-CTR-29. newSchedule은 안 끝난 회차 전부다. source가 없으면 직접 쓴 요청으로 본다. */
public record ChangeProposeRequest(
        @NotNull ChangeType type,
        @NotEmpty List<@NotNull @Valid ScheduleItem> newSchedule,
        @Size(max = 200) String message,
        ChangeSource source,
        UUID assistantDraftId) {

    @AssertTrue(message = "도우미 요청안을 보낼 때만 assistantDraftId를 넣어요.")
    public boolean isDraftIdMatchingSource() {
        return (source == ChangeSource.AI) == (assistantDraftId != null);
    }
}
