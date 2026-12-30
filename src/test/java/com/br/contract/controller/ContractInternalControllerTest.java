package com.br.contract.controller;

import static org.hamcrest.Matchers.hasKey;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.br.common.error.BusinessException;
import com.br.common.error.GlobalExceptionHandler;
import com.br.common.web.ServiceTokenInterceptor;
import com.br.contract.dto.ActiveContractsResponse;
import com.br.contract.dto.BorrowedContractsResponse;
import com.br.contract.dto.ChangeValidateRequest;
import com.br.contract.dto.ChangeValidateResponse;
import com.br.contract.dto.ContractPartyResponse;
import com.br.contract.entity.ChangeStatus;
import com.br.contract.entity.ChangeType;
import com.br.contract.entity.ContractStatus;
import com.br.contract.entity.PartyRole;
import com.br.contract.entity.ScheduleItem;
import com.br.contract.service.ChangeRequestService;
import com.br.contract.service.ContractErrorCode;
import com.br.contract.service.ContractQueryService;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class ContractInternalControllerTest {

    private static final String TOKEN = "test-service-token";

    private final ContractQueryService service = mock(ContractQueryService.class);
    private final ChangeRequestService changeRequestService = mock(ChangeRequestService.class);
    private final MockMvc mockMvc = MockMvcBuilders
            .standaloneSetup(new ContractInternalController(service, changeRequestService))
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

    @Test
    void 빌린_계약과_남은_요청_횟수와_거절_이력을_준다() throws Exception {
        when(changeRequestService.getBorrowedContracts(2L)).thenReturn(new BorrowedContractsResponse(List.of(
                new BorrowedContractsResponse.Item(10L, 1L, "김테스트", null,
                        new BorrowedContractsResponse.Limits(1, 3, 2, 3, 0, 3),
                        List.of(new BorrowedContractsResponse.Rejection(7L, ChangeType.SPLIT,
                                ChangeStatus.REJECTED, "DATE", null, Instant.parse("2026-12-20T00:00:00Z")))))));

        mockMvc.perform(get("/internal/users/2/borrowed-contracts").header(ServiceTokenInterceptor.HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].contractId").value(10))
                .andExpect(jsonPath("$.items[0].lenderId").value(1))
                .andExpect(jsonPath("$.items[0].lenderName").value("김테스트"))
                .andExpect(jsonPath("$.items[0]").value(hasKey("pendingChange")))
                .andExpect(jsonPath("$.items[0].limits.requestsInCurrent").value(2))
                .andExpect(jsonPath("$.items[0].limits.requestsMax").value(3))
                .andExpect(jsonPath("$.items[0].rejections[0].changeId").value(7))
                .andExpect(jsonPath("$.items[0].rejections[0].reasonCode").value("DATE"))
                .andExpect(jsonPath("$.items[0].rejections[0]").value(hasKey("reason")));
    }

    @Test
    void 변경안_검사_결과를_200으로_준다() throws Exception {
        when(changeRequestService.validate(new ChangeValidateRequest(10L, ChangeType.SPLIT,
                List.of(new ScheduleItem("2-1", LocalDate.of(2027, 2, 28), 150_000L)))))
                .thenReturn(new ChangeValidateResponse(false,
                        List.of(new ChangeValidateResponse.Error("SCHEDULE_INVALID", "합계가 달라요."))));

        mockMvc.perform(validateChange("""
                        {"contractId":10,"type":"SPLIT",
                         "newSchedule":[{"label":"2-1","dueDate":"2027-02-28","amount":150000}]}""")
                        .header(ServiceTokenInterceptor.HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.valid").value(false))
                .andExpect(jsonPath("$.errors[0].code").value("SCHEDULE_INVALID"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"contractId\":10,\"type\":\"SPLIT\",\"newSchedule\":[]}",
            "{\"contractId\":10,\"type\":\"SPLIT\",\"newSchedule\":[null]}",
            "{\"type\":\"SPLIT\",\"newSchedule\":[{\"label\":\"2\",\"dueDate\":\"2027-02-28\",\"amount\":1}]}",
            "{\"contractId\":10,\"type\":\"SPLIT\",\"newSchedule\":[{\"label\":\"둘\",\"dueDate\":\"2027-02-28\",\"amount\":1}]}"
    })
    void 변경안_형식이_틀리면_400이다(String body) throws Exception {
        mockMvc.perform(validateChange(body).header(ServiceTokenInterceptor.HEADER, TOKEN))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        verifyNoInteractions(changeRequestService);
    }

    @Test
    void 도우미용_API도_토큰이_없으면_401이다() throws Exception {
        mockMvc.perform(get("/internal/users/2/borrowed-contracts")).andExpect(status().isUnauthorized());
        mockMvc.perform(validateChange("{}")).andExpect(status().isUnauthorized());

        verifyNoInteractions(changeRequestService);
    }

    private static MockHttpServletRequestBuilder validateChange(String body) {
        return post("/internal/changes/validate").contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static MockHttpServletRequestBuilder activeContracts(String userId) {
        return get("/internal/users/{userId}/active-contracts", userId);
    }
}
