package com.br.contract.controller;

import com.br.contract.dto.ActiveContractsResponse;
import com.br.contract.dto.BorrowedContractsResponse;
import com.br.contract.dto.ChangeValidateRequest;
import com.br.contract.dto.ChangeValidateResponse;
import com.br.contract.dto.ContractPartyResponse;
import com.br.contract.service.ChangeRequestService;
import com.br.contract.service.ContractQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 다른 서비스가 부르는 /internal/** 주소. 서비스 토큰은 common의 ServiceTokenInterceptor가 확인한다.
 * 누구를 확인할지는 명세대로 userId 파라미터로 받는다. 부르는 서비스가 앱 요청 밖(Kafka 소비, 스케줄)에서도 부를 수 있어
 * 사용자 헤더(@CurrentUser)가 없을 수 있기 때문이다.
 */
@RestController
@RequestMapping("/internal")
@RequiredArgsConstructor
@Tag(name = "contract-internal", description = "서비스끼리 부르는 계약 내부 API")
public class ContractInternalController {

    private final ContractQueryService contractQueryService;
    private final ChangeRequestService changeRequestService;

    @Operation(summary = "INT-CTR-01 / F-USR-10 탈퇴를 막는 끝나지 않은 계약")
    @GetMapping("/users/{userId}/active-contracts")
    public ActiveContractsResponse getActiveContracts(@PathVariable Long userId) {
        return contractQueryService.getActiveContracts(userId);
    }

    @Operation(summary = "INT-CTR-02 / F-CTR-21, F-CTR-01 당사자와 상태 확인")
    @GetMapping("/contracts/{contractId}/parties")
    public ContractPartyResponse getParty(@PathVariable Long contractId, @RequestParam Long userId) {
        return contractQueryService.getParty(contractId, userId);
    }

    @Operation(summary = "INT-CTR-03 / F-AI-04, F-AI-05, F-AI-07 도우미용 빌린 계약")
    @GetMapping("/users/{userId}/borrowed-contracts")
    public BorrowedContractsResponse getBorrowedContracts(@PathVariable Long userId) {
        return changeRequestService.getBorrowedContracts(userId);
    }

    @Operation(summary = "INT-CTR-04 / F-AI-04, F-AI-08 변경 요청 검사 (저장 안 함)")
    @PostMapping("/changes/validate")
    public ChangeValidateResponse validateChange(@Valid @RequestBody ChangeValidateRequest request) {
        return changeRequestService.validate(request);
    }
}
