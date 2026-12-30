package com.br.contract.entity;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.LocalDate;

/**
 * 회차표 한 줄. API 공통 데이터 ScheduleItem이면서 변경 요청의 바뀐 회차표(prp_cnd_cn)에 저장하는 모양이다.
 *
 * @param label 회차 표시. 2, 나눈 회차면 2-1, 2-2, 그 2-1을 다시 나누면 2-1-1, 2-1-2
 */
public record ScheduleItem(@NotNull @Pattern(regexp = "[0-9]+(-[0-9]+)*") String label, @NotNull LocalDate dueDate,
        long amount) {
}
