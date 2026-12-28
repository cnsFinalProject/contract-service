package com.br.contract.controller;

import com.br.common.auth.AuthUser;
import com.br.common.auth.CurrentUser;
import com.br.contract.dto.ContractDetailResponse;
import com.br.contract.dto.ContractListRequest;
import com.br.contract.dto.ContractListResponse;
import com.br.contract.service.ContractDetailService;
import com.br.contract.service.ContractQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@Tag(name = "contract-query", description = "계약 목록과 상세")
public class ContractQueryController {

    private final ContractQueryService contractQueryService;
    private final ContractDetailService contractDetailService;

    @Operation(summary = "API-CTR-01 / F-CTR-02, F-CTR-01, F-CTR-03 계약 목록 조회")
    @GetMapping("/me/contracts")
    public ContractListResponse getList(
            @CurrentUser AuthUser user, @Valid @ParameterObject ContractListRequest request) {
        return contractQueryService.getList(user.userId(), request);
    }

    @Operation(summary = "API-CTR-02 / F-CTR-24, F-CTR-06, F-CTR-15, F-CTR-16, F-CTR-19, F-CTR-23, F-CTR-26 계약 상세 조회")
    @GetMapping("/contracts/{contractId}")
    public ContractDetailResponse getDetail(@CurrentUser AuthUser user, @PathVariable Long contractId) {
        return contractDetailService.getDetail(contractId, user.userId());
    }
}
