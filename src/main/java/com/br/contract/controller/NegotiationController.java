package com.br.contract.controller;

import com.br.common.auth.AuthUser;
import com.br.common.auth.CurrentUser;
import com.br.contract.dto.ContractEndRequest;
import com.br.contract.dto.ContractEndResponse;
import com.br.contract.dto.OfferAgreeRequest;
import com.br.contract.dto.OfferAgreeResponse;
import com.br.contract.dto.OfferListResponse;
import com.br.contract.dto.OfferProposeRequest;
import com.br.contract.dto.OfferProposeResponse;
import com.br.contract.dto.OfferWithdrawRequest;
import com.br.contract.dto.OfferWithdrawResponse;
import com.br.contract.service.NegotiationQueryService;
import com.br.contract.service.NegotiationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/contracts/{contractId}")
@RequiredArgsConstructor
@Tag(name = "negotiation", description = "조건 협상")
public class NegotiationController {

    private final NegotiationService negotiationService;
    private final NegotiationQueryService negotiationQueryService;

    @Operation(summary = "API-CTR-15 / F-CTR-10, F-CTR-12 조건 제안")
    @PostMapping("/offers")
    @ResponseStatus(HttpStatus.CREATED)
    public OfferProposeResponse propose(@CurrentUser AuthUser user, @PathVariable Long contractId,
                                        @Valid @RequestBody OfferProposeRequest request) {
        return negotiationService.propose(contractId, user.userId(), request);
    }

    @Operation(summary = "API-CTR-16 / F-CTR-12, F-CTR-13 제안 철회")
    @PostMapping("/offers/{offerId}/withdraw")
    public OfferWithdrawResponse withdraw(@CurrentUser AuthUser user, @PathVariable Long contractId,
                                          @PathVariable Long offerId, @Valid @RequestBody OfferWithdrawRequest request) {
        return negotiationService.withdraw(contractId, offerId, user.userId(), request);
    }

    @Operation(summary = "API-CTR-17 / F-CTR-13, F-CTR-14 협상 기록 조회")
    @GetMapping("/offers")
    public OfferListResponse getOffers(@CurrentUser AuthUser user, @PathVariable Long contractId) {
        return negotiationQueryService.getOffers(contractId, user.userId());
    }

    @Operation(summary = "API-CTR-18 / F-CTR-14, F-CTR-17 조건 합의",
            description = "차용증 원문을 만들고 서명 단계로 넘긴다")
    @PostMapping("/agree")
    public OfferAgreeResponse agree(@CurrentUser AuthUser user, @PathVariable Long contractId,
                                    @Valid @RequestBody OfferAgreeRequest request) {
        return negotiationService.agree(contractId, user.userId(), request);
    }

    @Operation(summary = "API-CTR-19 / F-CTR-12, F-CTR-14, F-CTR-16 협상 종료")
    @PostMapping("/end")
    public ContractEndResponse end(@CurrentUser AuthUser user, @PathVariable Long contractId,
                                   @Valid @RequestBody ContractEndRequest request) {
        return negotiationService.end(contractId, user.userId(), request);
    }
}
