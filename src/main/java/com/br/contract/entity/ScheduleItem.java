package com.br.contract.entity;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.LocalDate;

/**
 * 회차표 한 줄. API 공통 데이터 ScheduleItem이면서 변경 요청의 바뀐 회차표(prp_cnd_cn)에 저장하는 모양이다.
 * TODO(결정필요): prp_cnd_cn 안의 키 이름은 정해진 문서가 없어 API 칸 이름을 그대로 썼다. API-CTR-29에서 저장할 때 맞춘다.
 *
 * @param label 회차 표시. 2, 나눈 회차면 2-1, 2-2
 */
public record ScheduleItem(@NotNull @Pattern(regexp = "[0-9]+(-[0-9]+)*") String label, @NotNull LocalDate dueDate,
        long amount) {
}
