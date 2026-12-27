package com.br.contract.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.br.common.auth.CurrentUserArgumentResolver;
import com.br.common.error.BusinessException;
import com.br.common.error.CommonErrorCode;
import com.br.common.error.GlobalExceptionHandler;
import com.br.common.web.GatewayHeaders;
import com.br.contract.dto.ClosedType;
import com.br.contract.dto.ContractCardResponse;
import com.br.contract.dto.ContractDetailResponse;
import com.br.contract.dto.ContractListRequest;
import com.br.contract.dto.ContractListResponse;
import com.br.contract.dto.ContractScope;
import com.br.contract.dto.MyAction;
import com.br.contract.entity.ConnectMethod;
import com.br.contract.entity.ContractStatus;
import com.br.contract.entity.PartyRole;
import com.br.contract.service.ContractDetailService;
import com.br.contract.service.ContractErrorCode;
import com.br.contract.service.ContractQueryService;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class ContractQueryControllerTest {

    private static final long CONTRACT_ID = 10L;
    private static final long USER_ID = 1L;

    private final ContractQueryService service = mock(ContractQueryService.class);
    private final ContractDetailService detailService = mock(ContractDetailService.class);
    private final MockMvc mockMvc = MockMvcBuilders
            .standaloneSetup(new ContractQueryController(service, detailService))
            .setControllerAdvice(new GlobalExceptionHandler())
            .setCustomArgumentResolvers(new CurrentUserArgumentResolver())
            .build();

    @Test
    void 상세를_봉투_없이_주고_시각은_ISO_문자열이다() throws Exception {
        when(detailService.getDetail(CONTRACT_ID, USER_ID)).thenReturn(ContractDetailResponse.builder()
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
        when(detailService.getDetail(CONTRACT_ID, USER_ID)).thenThrow(new BusinessException(CommonErrorCode.NOT_PARTY));

        getDetail("10")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOT_PARTY"))
                .andExpect(jsonPath("$.message").isNotEmpty());
    }

    @Test
    void 없는_계약이면_404_CONTRACT_NOT_FOUND() throws Exception {
        when(detailService.getDetail(CONTRACT_ID, USER_ID))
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

    @Test
    void 목록은_items와_nextCursor와_totalCount를_준다() throws Exception {
        when(service.getList(USER_ID, new ContractListRequest(
                ContractScope.ACTIVE, null, null, null, null, null, null)))
                .thenReturn(new ContractListResponse(List.of(ContractCardResponse.builder()
                        .contractId(CONTRACT_ID)
                        .status(ContractStatus.WAITING_PEER)
                        .updatedAt(Instant.parse("2026-12-19T01:00:00Z"))
                        .build()), "1797642000000_10", 3));

        getList("scope=ACTIVE")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].contractId").value(10))
                .andExpect(jsonPath("$.items[0].status").value("WAITING_PEER"))
                .andExpect(jsonPath("$.items[0].updatedAt").value("2026-12-19T01:00:00Z"))
                .andExpect(jsonPath("$.items[0].amount").isEmpty())
                .andExpect(jsonPath("$.nextCursor").value("1797642000000_10"))
                .andExpect(jsonPath("$.totalCount").value(3));
    }

    @Test
    void 목록의_조건을_모두_서비스에_넘긴다() throws Exception {
        getList("scope=CLOSED&includeCompleted=true&closedType=PAID_OFF"
                + "&from=2026-12-01&to=2026-12-19&cursor=1797642000000_10&size=5")
                .andExpect(status().isOk());

        verify(service).getList(USER_ID, new ContractListRequest(
                ContractScope.CLOSED, true, ClosedType.PAID_OFF,
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 19), "1797642000000_10", 5));
    }

    @ParameterizedTest
    @CsvSource({
            "size=20,                     scope",
            "scope=ALL,                   scope",
            "scope=CLOSED&closedType=X,   closedType",
            "scope=CLOSED&from=20261201,  from",
            "scope=ACTIVE&size=abc,       size",
    })
    void 목록_조건이_없거나_틀리면_400과_틀린_필드를_준다(String query, String field) throws Exception {
        getList(query)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value(field));
    }

    private ResultActions getList(String query) throws Exception {
        return mockMvc.perform(get("/api/v1/me/contracts?" + query)
                .header(GatewayHeaders.USER_ID, USER_ID)
                .header(GatewayHeaders.USER_ROLE, "USER"));
    }

    private ResultActions getDetail(String contractId) throws Exception {
        return mockMvc.perform(get("/api/v1/contracts/{contractId}", contractId)
                .header(GatewayHeaders.USER_ID, USER_ID)
                .header(GatewayHeaders.USER_ROLE, "USER"));
    }
}
