package com.br.contract.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.br.common.web.GatewayHeaders;
import com.br.contract.TestcontainersConfiguration;
import com.br.contract.client.UserClient;
import com.br.contract.dto.UserSummaryResponse;
import com.br.contract.entity.PartyRole;
import com.br.contract.service.ConnectTransaction;
import com.jayway.jsonpath.JsonPath;
import java.time.LocalDate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 협상 주소, 요청 검사, 응답 필드 이름을 실제 저장까지 이어서 본다. 다른 서비스만 대역이다. */
@Import(TestcontainersConfiguration.class)
// 시험용 신호가 로컬 브로커로 나가지 않게 outbox 발행을 미룬다
@SpringBootTest(properties = {"SERVICE_TOKEN=test-service-token", "br.outbox.relay-delay-ms=3600000"})
@AutoConfigureMockMvc
class NegotiationApiTest {

    private static final long LENDER = 1L;
    private static final long BORROWER = 2L;
    private static final LocalDate DUE = LocalDate.now().plusYears(1).withDayOfMonth(28);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ConnectTransaction connectTransaction;

    @MockitoBean
    private UserClient userClient;

    @BeforeEach
    void setUp() {
        given(userClient.getSummary(any())).willAnswer(call -> {
            // 다른 서비스를 기다리는 동안 DB 커넥션을 잡지 않는다
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return new UserSummaryResponse("가짜" + call.getArgument(0), LocalDate.of(1999, 3, 5),
                    "010-****-5678", "fake" + call.getArgument(0));
        });
    }

    @AfterEach
    void 만든_행을_지운다() {
        for (String table : new String[] {"tb_otbx_evt_t", "tb_ctrt_stts_hstry_l", "tb_prp_inst_d", "tb_ctrt_prp_d",
                "tb_ctrt_m", "tb_ctpt_idnty_l", "tb_rmte_sign_dmnd_t", "tb_ctpt_lnkg_t"}) {
            jdbc.update("delete from " + table);
        }
    }

    @Test
    void 제안하면_201이고_명세의_필드로_답한다() throws Exception {
        long id = negotiating();

        call(BORROWER, id, "/offers", offer(1, 100, "안녕"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$.counterRemaining").value(5))
                .andExpect(jsonPath("$.turnExpiresAt").isNotEmpty())
                .andExpect(jsonPath("$.offer.length()").value(9))
                .andExpect(jsonPath("$.offer.offerId").isNumber())
                .andExpect(jsonPath("$.offer.round").value(1))
                .andExpect(jsonPath("$.offer.proposerRole").value("BORROWER"))
                .andExpect(jsonPath("$.offer.terms.length()").value(3))
                .andExpect(jsonPath("$.offer.terms.amount").value(100))
                .andExpect(jsonPath("$.offer.terms.dueDate").value(DUE.toString()))
                .andExpect(jsonPath("$.offer.terms.installments[0].length()").value(3))
                .andExpect(jsonPath("$.offer.terms.installments[0].seq").value(1))
                .andExpect(jsonPath("$.offer.message").value("안녕"))
                .andExpect(jsonPath("$.offer.changedFields").isArray())
                .andExpect(jsonPath("$.offer.status").value("PROPOSED"))
                .andExpect(jsonPath("$.offer.respondedAt").isEmpty());
        assertThat(jdbc.queryForObject("select last_mdfr_id from tb_ctrt_m", String.class)).isEqualTo("MBR:2");
    }

    @Test
    void 조건이_틀리면_422에_틀린_칸을_준다() throws Exception {
        long id = negotiating();

        call(BORROWER, id, "/offers", offer(1, 0, null))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.length()").value(5))
                .andExpect(jsonPath("$.code").value("TERMS_INVALID"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("amount"))
                .andExpect(jsonPath("$.fieldErrors[1].field").value("installments[0].amount"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"version\":1,\"amount\":100,\"dueDate\":\"2099-01-31\",\"installments\":null}",
            "{\"version\":1,\"amount\":100,\"dueDate\":\"2099-01-31\",\"installments\":[null]}",
            "{\"version\":1,\"amount\":100,\"dueDate\":\"2099-01-31\",\"installments\":[{\"seq\":1}]}",
            "{\"version\":1,\"amount\":100,\"dueDate\":\"2099-02-31\",\"installments\":[]}"})
    void 제안의_칸이_비거나_날짜가_아니면_400이다(String body) throws Exception {
        long id = negotiating();

        call(BORROWER, id, "/offers", body)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void 거두면_거둔_제안을_준다() throws Exception {
        long id = negotiating();
        String sent = call(BORROWER, id, "/offers", offer(1, 100, null)).andReturn().getResponse().getContentAsString();
        int offerId = JsonPath.read(sent, "$.offer.offerId");

        call(BORROWER, id, "/offers/" + offerId + "/withdraw", "{}").andExpect(status().isBadRequest());
        call(BORROWER, id, "/offers/" + offerId + "/withdraw", "{\"version\":2}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$.offer.offerId").value(offerId))
                .andExpect(jsonPath("$.offer.status").value("WITHDRAWN"))
                .andExpect(jsonPath("$.offer.respondedAt").isNotEmpty());
    }

    @Test
    void 끝내면_상태와_이유를_준다() throws Exception {
        long id = negotiating();

        call(LENDER, id, "/end", "{\"reason\":\"QUIT\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$.status").value("ENDED"))
                .andExpect(jsonPath("$.endReason").value("QUIT"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"reason\":\"SAFETY_STOP\"}", "{\"reason\":\"EXPIRED\"}",
            "{\"reason\":\"NOPE\"}", "{\"reason\":\"REJECTED\"}"})
    void 앱이_보낼_수_없는_이유이거나_거절에_version이_없으면_400이다(String body) throws Exception {
        long id = negotiating();

        call(LENDER, id, "/end", body)
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        assertThat(jdbc.queryForObject("select stts_cd from tb_ctrt_m", String.class)).isEqualTo("NEGOTIATING");
    }

    private long negotiating() {
        long id = connectTransaction.sendInvite(LENDER, PartyRole.LENDER, BORROWER, null).contractId();
        connectTransaction.openInvite(id, BORROWER);
        connectTransaction.acceptInvite(id, BORROWER, "device-2");
        return id;
    }

    /** 한 번에 갚는 제안 */
    private static String offer(int version, long amount, String message) {
        return """
                {"version":%d,"amount":%d,"dueDate":"%s","installments":[{"seq":1,"dueDate":"%s","amount":%d}],"message":%s}
                """.formatted(version, amount, DUE, DUE, amount, message == null ? null : "\"" + message + "\"");
    }

    private ResultActions call(long userId, long contractId, String path, String body) throws Exception {
        return mockMvc.perform(post("/api/v1/contracts/" + contractId + path)
                .header(GatewayHeaders.USER_ID, userId).header(GatewayHeaders.USER_ROLE, "USER")
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
