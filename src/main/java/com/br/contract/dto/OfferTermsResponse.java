package com.br.contract.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * 제안한 조건(API OfferTerms).
 *
 * @param amount       원금(원)
 * @param dueDate      갚을 기한. 마지막 회차의 날짜와 같다
 * @param installments 회차. 순서대로다
 */
public record OfferTermsResponse(long amount, LocalDate dueDate, List<Installment> installments) {

    /**
     * 회차 하나(API OfferInstallment)
     *
     * @param seq 1부터
     */
    public record Installment(int seq, LocalDate dueDate, long amount) {
    }
}
