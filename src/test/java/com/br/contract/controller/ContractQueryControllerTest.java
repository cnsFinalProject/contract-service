package com.br.contract.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.br.common.auth.CurrentUserArgumentResolver;
import com.br.common.error.BusinessException;
import com.br.common.error.CommonErrorCode;
import com.br.common.error.GlobalExceptionHandler;
import com.br.common.web.GatewayHeaders;
import com.br.contract.dto.ContractDetailResponse;
import com.br.contract.dto.MyAction;
import com.br.contract.entity.ConnectMethod;
import com.br.contract.entity.ContractStatus;
import com.br.contract.entity.PartyRole;
import com.br.contract.service.ContractErrorCode;
import com.br.contract.service.ContractQueryService;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class ContractQueryControllerTest {

    private static final long CONTRACT_ID = 10L;
    private static final long USER_ID = 1L;

    private final ContractQueryService service = mock(ContractQueryService.class);
    private final MockMvc mockMvc = MockMvcBuilders
            .standaloneSetup(new ContractQueryController(service))
            .setControllerAdvice(new GlobalExceptionHandler())
            .setCustomArgumentResolvers(new CurrentUserArgumentResolver())
            .build();

    @Test
    void 상세를_봉투_없이_주고_시각은_ISO_문자열이다() throws Exception {
        when(service.getDetail(CONTRACT_ID, USER_ID)).thenReturn(ContractDetailResponse.builder()
                .contractId(CONTRACT_ID)
                .method(ConnectMethod.QR)
                .status(ContractStatus.WAITING_PEER)
                .myRole(PartyRole.LENDER)
                .myAction(MyAction.WAIT_PEER)
                .expiresAt(Instant.parse("2026-12-18T01:03:00Z"))
                .build());

        getDetail("10")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.contractId").value(10))
                .andExpect(jsonPath("$.method").value("QR"))
                .andExpect(jsonPath("$.status").value("WAITING_PEER"))
                .andExpect(jsonPath("$.myRole").value("LENDER"))
                .andExpect(jsonPath("$.myAction").value("WAIT_PEER"))
                .andExpect(jsonPath("$.expiresAt").value("2026-12-18T01:03:00Z"))
                .andExpect(jsonPath("$.contractNo").isEmpty());
    }

    @Test
    void 당사자가_아니면_403_NOT_PARTY() throws Exception {
        when(service.getDetail(CONTRACT_ID, USER_ID)).thenThrow(new BusinessException(CommonErrorCode.NOT_PARTY));

        getDetail("10")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOT_PARTY"))
                .andExpect(jsonPath("$.message").isNotEmpty());
    }

    @Test
    void 없는_계약이면_404_CONTRACT_NOT_FOUND() throws Exception {
        when(service.getDetail(CONTRACT_ID, USER_ID))
                .thenThrow(new BusinessException(ContractErrorCode.CONTRACT_NOT_FOUND));

        getDetail("10")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CONTRACT_NOT_FOUND"))
                .andExpect(jsonPath("$.message").isNotEmpty());
    }

    @Test
    void 계약_번호가_숫자가_아니면_400() throws Exception {
        getDetail("abc")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").isNotEmpty());
    }

    private ResultActions getDetail(String contractId) throws Exception {
        return mockMvc.perform(get("/api/v1/contracts/{contractId}", contractId)
                .header(GatewayHeaders.USER_ID, USER_ID)
                .header(GatewayHeaders.USER_ROLE, "USER"));
    }
}
