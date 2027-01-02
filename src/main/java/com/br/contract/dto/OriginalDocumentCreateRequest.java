package com.br.contract.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.LocalDate;
import java.util.List;

/**
 * 차용증 원문 만들기(INT-DOC-01) 요청. 이름과 전화번호가 들어 있어 로그에 남기지 않는다.
 *
 * @param kind 처음 차용증은 ORIGINAL, 변경을 수락해 만든 새 차용증은 REPLACEMENT
 * @param offerId 합의한 제안. ORIGINAL에만 있다
 * @param changeId 수락한 변경 요청. REPLACEMENT에만 있다
 * @param replacesContractNo 새 차용증이 대신하는 차용증의 문서번호. REPLACEMENT에만 있다
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record OriginalDocumentCreateRequest(
        Long contractId,
        String contractNo,
        int version,
        String kind,
        Long offerId,
        Long changeId,
        String replacesContractNo,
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

    /** @param label 회차 이름. 처음 합의에서는 회차 번호, 나눈 회차면 2-1, 2-2다 */
    public record Installment(String label, LocalDate dueDate, long amount) {
    }
}
