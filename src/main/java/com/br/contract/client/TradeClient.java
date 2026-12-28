package com.br.contract.client;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/** trade-service 내부 API. 토큰 · 오류 변환 · 시간 제한은 UserClient와 같다. */
@FeignClient(name = "trade", url = "${br.trade.base-url}")
public interface TradeClient {

    /** INT-TR-02 안 끝난 회차와 남은 돈. */
    @GetMapping("/internal/contracts/{contractId}/installments/remaining")
    RemainingInstallmentsResponse getRemainingInstallments(@PathVariable("contractId") long contractId);
}
