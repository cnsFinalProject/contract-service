package com.br.contract.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;

/**
 * 조건 제안과 역제안(API-CTR-15) 요청. 여기서는 빈 칸만 막고, 금액과 날짜가 규칙에 맞는지는 OfferTermsValidator가 본다.
 *
 * @param version 계약 상세(API-CTR-02)에서 받은 값
 * @param amount  원금(원)
 * @param dueDate 갚을 기한. 마지막 회차의 날짜와 같아야 한다
 * @param message 상대에게 보내는 말. 안 쓰면 뺀다
 */
public record OfferProposeRequest(
        @NotNull Integer version,
        @NotNull Long amount,
        @NotNull LocalDate dueDate,
        @NotNull List<@NotNull @Valid Installment> installments,
        String message
) {

    /** 앞뒤 공백을 떼고, 남는 글이 없으면 안 쓴 것으로 본다 */
    public OfferProposeRequest {
        message = message == null || message.isBlank() ? null : message.strip();
    }

    /** @param seq 1부터 */
    public record Installment(@NotNull Integer seq, @NotNull LocalDate dueDate, @NotNull Long amount) {
    }
}
