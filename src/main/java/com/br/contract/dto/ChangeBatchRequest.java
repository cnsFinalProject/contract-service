package com.br.contract.dto;

import com.br.contract.entity.ChangeType;
import com.br.contract.entity.ScheduleItem;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

/** API-CTR-34. 도우미 요청안에 든 약속 전부를 한 번에 보낸다. */
public record ChangeBatchRequest(
        @NotEmpty List<@NotNull @Valid Item> items,
        @NotNull UUID assistantDraftId) {

    public record Item(
            @NotNull Long contractId,
            @NotNull ChangeType type,
            @NotEmpty List<@NotNull @Valid ScheduleItem> newSchedule,
            @Size(max = 200) String message) {
    }

    @AssertTrue(message = "같은 약속을 두 번 넣을 수 없어요.")
    public boolean isContractsDistinct() {
        return items == null
                || items.stream().map(item -> item == null ? null : item.contractId()).distinct().count()
                        == items.size();
    }
}
