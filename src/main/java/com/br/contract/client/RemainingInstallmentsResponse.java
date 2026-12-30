package com.br.contract.client;

import java.time.LocalDate;
import java.util.List;

/**
 * INT-TR-02 응답에서 contract가 쓰는 칸.
 *
 * @param remaining        남은 돈. 안 끝난 회차 금액의 합이다
 * @param items            안 끝난 회차
 * @param pendingRepayment 결과를 모르는 갚기. 없으면 null
 */
public record RemainingInstallmentsResponse(long remaining, List<Item> items, PendingRepayment pendingRepayment) {

    public record Item(String label, LocalDate dueDate) {
    }

    public record PendingRepayment(long installmentId) {
    }
}
