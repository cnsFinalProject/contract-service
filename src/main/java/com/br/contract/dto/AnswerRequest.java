package com.br.contract.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** 상대 확인(API-CTR-07)과 연결 승인(API-CTR-08) 요청. 「아니에요」는 연결 거절(API-CTR-09)로 온다 */
public record AnswerRequest(@NotNull @Pattern(regexp = "YES") String answer) {
}
