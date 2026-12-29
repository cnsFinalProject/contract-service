package com.br.contract.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.br.common.error.BusinessException;
import com.br.common.error.GlobalExceptionHandler;
import com.br.common.web.ServiceTokenInterceptor;
import com.br.contract.dto.ActiveContractsResponse;
import com.br.contract.dto.ContractPartyResponse;
import com.br.contract.entity.ContractStatus;
import com.br.contract.entity.PartyRole;
import com.br.contract.service.ContractErrorCode;
import com.br.contract.service.ContractQueryService;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class ContractInternalControllerTest {

    private static final String TOKEN = "test-service-token";

    private final ContractQueryService service = mock(ContractQueryService.class);
    private final MockMvc mockMvc = MockMvcBuilders
            .standaloneSetup(new ContractInternalController(service))
            .addMappedInterceptors(new String[] {"/internal/**"}, new ServiceTokenInterceptor(TOKEN))
            .setControllerAdvice(new GlobalExceptionHandler())
            .build();

    @Test
    void 당사자면_명세의_필드_이름_그대로_준다() throws Exception {
        when(service.getParty(10L, 1L))
                .thenReturn(new ContractPartyResponse(true, PartyRole.LENDER, ContractStatus.REPAYING, true, null));

        mockMvc.perform(parties("10", "1").header(ServiceTokenInterceptor.HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isParty").value(true))
                .andExpect(jsonPath("$.role").value("LENDER"))
                .andExpect(jsonPath("$.status").value("REPAYING"))
                .andExpect(jsonPath("$.disbursed").value(true))
                .andExpect(jsonPath("$.party").doesNotExist());
    }

    @Test
    void 당사자가_아니어도_200이고_role과_status는_null로_나간다() throws Exception {
        when(service.getParty(10L, 3L)).thenReturn(new ContractPartyResponse(false, null, null, false, null));

        mockMvc.perform(parties("10", "3").header(ServiceTokenInterceptor.HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isParty").value(false))
                .andExpect(jsonPath("$.role").isEmpty())
                .andExpect(jsonPath("$.status").isEmpty())
                .andExpect(jsonPath("$.disbursed").value(false));
    }

    @Test
    void 없는_계약이면_404_CONTRACT_NOT_FOUND() throws Exception {
        when(service.getParty(99L, 1L)).thenThrow(new BusinessException(ContractErrorCode.CONTRACT_NOT_FOUND));

        mockMvc.perform(parties("99", "1").header(ServiceTokenInterceptor.HEADER, TOKEN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CONTRACT_NOT_FOUND"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "wrong-token"})
    void 서비스_토큰이_없거나_틀리면_401이고_서비스를_부르지_않는다(String token) throws Exception {
        var request = parties("10", "1");
        if (!token.isEmpty()) {
            request.header(ServiceTokenInterceptor.HEADER, token);
        }

        mockMvc.perform(request)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        verifyNoInteractions(service);
    }

    @Test
    void userId가_없거나_숫자가_아니면_400() throws Exception {
        mockMvc.perform(get("/internal/contracts/10/parties").header(ServiceTokenInterceptor.HEADER, TOKEN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(parties("10", "abc").header(ServiceTokenInterceptor.HEADER, TOKEN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void 끝나지_않은_계약을_명세의_필드_이름으로_준다() throws Exception {
        when(service.getActiveContracts(1L)).thenReturn(new ActiveContractsResponse(2, List.of(
                new ActiveContractsResponse.Item(10L, "BR-2026-0001", ContractStatus.REPAYING),
                new ActiveContractsResponse.Item(11L, null, ContractStatus.NEGOTIATING))));

        mockMvc.perform(activeContracts("1").header(ServiceTokenInterceptor.HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(2))
                .andExpect(jsonPath("$.contracts[0].contractId").value(10))
                .andExpect(jsonPath("$.contracts[0].contractNo").value("BR-2026-0001"))
                .andExpect(jsonPath("$.contracts[0].status").value("REPAYING"))
                .andExpect(jsonPath("$.contracts[1].contractNo").isEmpty());
    }

    @Test
    void 끝나지_않은_계약이_없으면_count_0과_빈_목록을_준다() throws Exception {
        when(service.getActiveContracts(1L)).thenReturn(new ActiveContractsResponse(0, List.of()));

        mockMvc.perform(activeContracts("1").header(ServiceTokenInterceptor.HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(0))
                .andExpect(jsonPath("$.contracts").isArray())
                .andExpect(jsonPath("$.contracts").isEmpty());
    }

    @Test
    void 탈퇴_확인도_서비스_토큰이_없으면_401이다() throws Exception {
        mockMvc.perform(activeContracts("1"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        verifyNoInteractions(service);
    }

    @Test
    void 탈퇴_확인의_userId가_숫자가_아니면_400() throws Exception {
        mockMvc.perform(activeContracts("abc").header(ServiceTokenInterceptor.HEADER, TOKEN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    private static MockHttpServletRequestBuilder parties(String contractId, String userId) {
        return get("/internal/contracts/{contractId}/parties", contractId).param("userId", userId);
    }

    private static MockHttpServletRequestBuilder activeContracts(String userId) {
        return get("/internal/users/{userId}/active-contracts", userId);
    }
}
