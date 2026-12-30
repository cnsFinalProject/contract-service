package com.br.contract.dto;

import com.br.contract.entity.ChangeType;
import com.br.contract.entity.ScheduleItem;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.util.List;

/**
 * INT-CTR-04 요청.
 *
 * @param newSchedule 바꾸려는 회차표. 안 끝난 회차를 전부 담는다
 */
public record ChangeValidateRequest(@NotNull Long contractId, @NotNull ChangeType type,
        @NotEmpty List<@NotNull @Valid ScheduleItem> newSchedule) {
}
