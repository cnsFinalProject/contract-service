package com.br.contract.controller;

import com.br.common.auth.AuthUser;
import com.br.common.auth.CurrentUser;
import com.br.contract.dto.OfferProposeRequest;
import com.br.contract.dto.OfferProposeResponse;
import com.br.contract.service.NegotiationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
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

    @Operation(summary = "API-CTR-15 / F-CTR-10, F-CTR-12 조건 제안")
    @PostMapping("/offers")
    @ResponseStatus(HttpStatus.CREATED)
    public OfferProposeResponse propose(@CurrentUser AuthUser user, @PathVariable Long contractId,
                                        @Valid @RequestBody OfferProposeRequest request) {
        return negotiationService.propose(contractId, user.userId(), request);
    }
}
