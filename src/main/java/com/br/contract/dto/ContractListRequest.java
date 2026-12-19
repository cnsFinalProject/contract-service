package com.br.contract.dto;

import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;

/**
 * 계약 목록 조회 조건(API-CTR-01 query). 고른 scope에서 쓰지 않는 조건은 무시한다.
 * TODO(3.2.6.1 뒤): peerLoginId. user의 INT-USR-02로 상대를 찾아 거른다
 *
 * @param includeCompleted ACTIVE에서 완납한 계약도 함께 본다. 없으면 false
 * @param closedType       CLOSED에서 고를 종류. 없으면 전체
 * @param from             CLOSED에서 끝난 날(한국 날짜)의 시작. 그날을 포함한다
 * @param to               CLOSED에서 끝난 날(한국 날짜)의 끝. 그날을 포함한다
 * @param cursor           앞 쪽에서 받은 nextCursor. 첫 쪽이면 없다
 */
public record ContractListRequest(
        @NotNull ContractScope scope,
        Boolean includeCompleted,
        ClosedType closedType,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        String cursor,
        Integer size
) {
}
