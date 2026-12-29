package com.br.contract.dto;

import java.time.LocalDate;
import java.util.List;

/**
 * 차용증 원문 만들기(INT-DOC-01) 요청. 이름과 전화번호가 들어 있어 로그에 남기지 않는다.
 *
 * @param kind 늘 ORIGINAL이다
 */
public record OriginalDocumentCreateRequest(
        Long contractId,
        String contractNo,
        int version,
        String kind,
        Long offerId,
        Parties parties,
        Terms terms
) {

    public record Parties(Party lender, Party borrower) {
    }

    /** @param phone 차용증에 그대로 찍힌다. 010-1234-5678 모양으로 보낸다 */
    public record Party(Long userId, String name, LocalDate birthDate, String phone) {
    }

    public record Terms(long amount, List<Installment> installments) {
    }

    /** @param label 회차 이름. 처음 합의에서는 회차 번호다 */
    public record Installment(String label, LocalDate dueDate, long amount) {
    }
}
