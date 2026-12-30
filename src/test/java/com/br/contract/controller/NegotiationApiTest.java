package com.br.contract.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willReturn;
import static org.mockito.BDDMockito.willThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.br.common.error.BusinessException;
import com.br.common.error.CommonErrorCode;
import com.br.common.web.GatewayHeaders;
import com.br.contract.TestcontainersConfiguration;
import com.br.contract.client.DocumentClient;
import com.br.contract.client.UserClient;
import com.br.contract.dto.OriginalDocumentResponse;
import com.br.contract.dto.UserPhoneResponse;
import com.br.contract.dto.UserSummaryResponse;
import com.br.contract.entity.PartyRole;
import com.br.contract.service.ConnectTransaction;
import com.jayway.jsonpath.JsonPath;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 협상 주소, 요청 검사, 응답 필드 이름을 실제 저장까지 이어서 본다. 다른 서비스만 대역이다. */
@Import(TestcontainersConfiguration.class)
// 시험용 신호가 로컬 브로커로 나가지 않게 outbox 발행을 미룬다
@SpringBootTest(properties = {"SERVICE_TOKEN=test-service-token", "br.outbox.relay-delay-ms=3600000"})
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class NegotiationApiTest {

    private static final long LENDER = 1L;
    private static final long BORROWER = 2L;
    private static final String HASH = "a".repeat(64);
    private static final LocalDate DUE = LocalDate.now().plusYears(1).withDayOfMonth(28);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ConnectTransaction connectTransaction;

    @MockitoBean
    private UserClient userClient;

    @MockitoBean
    private DocumentClient documentClient;

    @BeforeEach
    void setUp() {
        given(userClient.getSummary(any())).willAnswer(call -> {
            // 다른 서비스를 기다리는 동안 DB 커넥션을 잡지 않는다
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return new UserSummaryResponse("가짜" + call.getArgument(0), LocalDate.of(1999, 3, 5),
                    "010-****-5678", "fake" + call.getArgument(0));
        });
        given(userClient.getPhone(any())).willReturn(new UserPhoneResponse("01000005678"));
        given(documentClient.createOriginal(any())).willAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return new OriginalDocumentResponse(HASH);
        });
    }

    @AfterEach
    void 만든_행을_지운다() {
        for (String table : new String[] {"tb_otbx_evt_t", "tb_ctrt_stts_hstry_l", "tb_ctrt_ver_d", "tb_prp_inst_d", "tb_ctrt_prp_d",
                "tb_ctrt_m", "tb_ftf_rcd_l", "tb_qrcd_issu_l", "tb_ctpt_idnty_l", "tb_rmte_sign_dmnd_t",
                "tb_ctpt_lnkg_t"}) {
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

    @Test
    void 상대가_거둔_제안은_기록에서_빠지고_상세에는_거뒀다는_것만_남는다() throws Exception {
        long id = negotiating();
        propose(BORROWER, id, 1, 100);
        int counterId = propose(LENDER, id, 2, 200);
        call(LENDER, id, "/offers/" + counterId + "/withdraw", "{\"version\":3}").andExpect(status().isOk());

        read(LENDER, "/contracts/" + id + "/offers")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].round").value(1))
                .andExpect(jsonPath("$.items[0].status").value("COUNTERED"))
                .andExpect(jsonPath("$.items[1].status").value("WITHDRAWN"))
                .andExpect(jsonPath("$.items[1].terms.amount").value(200))
                .andExpect(jsonPath("$.items[1].changedFields[0]").value("amount"))
                .andExpect(jsonPath("$.finalTerms").isEmpty());
        read(BORROWER, "/contracts/" + id + "/offers")
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].terms.amount").value(100));

        read(BORROWER, "/contracts/" + id)
                .andExpect(jsonPath("$.latestOffer.offerId").value(counterId))
                .andExpect(jsonPath("$.latestOffer.status").value("WITHDRAWN"))
                .andExpect(jsonPath("$.latestOffer.terms").isEmpty())
                .andExpect(jsonPath("$.latestOffer.changedFields").isEmpty())
                .andExpect(jsonPath("$.myAction").value("WAIT_OFFER"))
                .andExpect(jsonPath("$.turnRole").value("LENDER"));
        read(LENDER, "/contracts/" + id)
                .andExpect(jsonPath("$.latestOffer.terms.amount").value(200))
                .andExpect(jsonPath("$.myAction").value("PROPOSE"));
        read(BORROWER, "/me/contracts?scope=ACTIVE").andExpect(jsonPath("$.items[0].amount").value(100));
    }

    @Test
    void 제안을_받은_사람은_답할_차례이고_끝난_뒤에도_마지막_조건을_볼_수_있다() throws Exception {
        long id = negotiating();
        propose(BORROWER, id, 1, 100);

        read(LENDER, "/contracts/" + id)
                .andExpect(jsonPath("$.myAction").value("RESPOND_OFFER"))
                .andExpect(jsonPath("$.turnExpiresAt").isNotEmpty())
                .andExpect(jsonPath("$.counterRemaining").value(5));
        read(LENDER, "/me/contracts?scope=ACTIVE")
                .andExpect(jsonPath("$.items[0].amount").value(100))
                .andExpect(jsonPath("$.items[0].myAction").value("RESPOND_OFFER"))
                .andExpect(jsonPath("$.items[0].installmentCount").isEmpty());

        call(LENDER, id, "/end", "{\"reason\":\"REJECTED\",\"version\":2}").andExpect(status().isOk());
        read(BORROWER, "/contracts/" + id + "/offers")
                .andExpect(jsonPath("$.items[0].status").value("REJECTED"))
                .andExpect(jsonPath("$.finalTerms.amount").value(100));
        read(BORROWER, "/contracts/" + id)
                .andExpect(jsonPath("$.turnRole").value("LENDER"))
                .andExpect(jsonPath("$.turnExpiresAt").isEmpty())
                .andExpect(jsonPath("$.endedByRole").value("LENDER"))
                .andExpect(jsonPath("$.latestOffer.terms.amount").value(100));
        read(BORROWER, "/me/contracts?scope=CLOSED").andExpect(jsonPath("$.items[0].amount").value(100));
    }

    @Test
    void 답을_기다리다_그만둔_협상에는_답_기한이_없다() throws Exception {
        long id = negotiating();
        propose(BORROWER, id, 1, 100);
        call(BORROWER, id, "/end", "{\"reason\":\"QUIT\"}").andExpect(status().isOk());

        read(LENDER, "/contracts/" + id)
                .andExpect(jsonPath("$.turnExpiresAt").isEmpty())
                .andExpect(jsonPath("$.turnRole").value("LENDER"));
    }

    @Test
    void 기록은_당사자만_보고_없는_계약이면_404다() throws Exception {
        long id = negotiating();

        read(3L, "/contracts/" + id + "/offers").andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOT_PARTY"));
        read(LENDER, "/contracts/" + (id + 1000) + "/offers").andExpect(status().isNotFound());
        read(LENDER, "/contracts/" + id + "/offers").andExpect(jsonPath("$.items").isEmpty());
    }

    @Test
    void 합의하면_서명_단계가_되고_조건과_지문을_읽을_수_있다() throws Exception {
        long id = negotiating();
        int offerId = propose(BORROWER, id, 1, 100);

        call(LENDER, id, "/agree", "{\"version\":2}").andExpect(status().isBadRequest());
        String contractNo = JsonPath.read(
                call(LENDER, id, "/agree", "{\"version\":2,\"offerId\":" + offerId + "}")
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.length()").value(3))
                        .andExpect(jsonPath("$.status").value("SIGNING"))
                        .andExpect(jsonPath("$.summary.amount").value(100))
                        .andExpect(jsonPath("$.summary.dueDate").value(DUE.toString()))
                        .andExpect(jsonPath("$.summary.installments.length()").value(1))
                        .andReturn().getResponse().getContentAsString(), "$.contractNo");

        read(BORROWER, "/contracts/" + id)
                .andExpect(jsonPath("$.status").value("SIGNING"))
                .andExpect(jsonPath("$.contractNo").value(contractNo))
                .andExpect(jsonPath("$.latestOffer.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.latestOffer.terms.amount").value(100))
                .andExpect(jsonPath("$.turnRole").isEmpty())
                .andExpect(jsonPath("$.turnExpiresAt").isEmpty());
        read(BORROWER, "/contracts/" + id + "/offers").andExpect(jsonPath("$.finalTerms.amount").value(100));
        read(BORROWER, "/me/contracts?scope=ACTIVE").andExpect(jsonPath("$.items[0].amount").value(100));
        mockMvc.perform(get("/internal/contracts/" + id + "/parties").param("userId", "" + LENDER)
                        .header("X-Service-Token", "test-service-token"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.docHash").value(HASH));
    }

    @Test
    void document가_멈추면_503이고_협상은_그대로라_다시_합의할_수_있다() throws Exception {
        long id = negotiating();
        String agree = "{\"version\":2,\"offerId\":" + propose(BORROWER, id, 1, 100) + "}";
        willThrow(new BusinessException(CommonErrorCode.UPSTREAM_UNAVAILABLE)).given(documentClient).createOriginal(any());

        call(LENDER, id, "/agree", agree).andExpect(status().isServiceUnavailable());
        read(LENDER, "/contracts/" + id)
                .andExpect(jsonPath("$.status").value("NEGOTIATING")).andExpect(jsonPath("$.contractNo").isEmpty())
                .andExpect(jsonPath("$.version").value(2)).andExpect(jsonPath("$.myAction").value("RESPOND_OFFER"));

        willReturn(new OriginalDocumentResponse(HASH)).given(documentClient).createOriginal(any());
        call(LENDER, id, "/agree", agree).andExpect(status().isOk());
    }

    /** 앱처럼 version과 offerId를 상세에서 읽어 가며 연결부터 합의까지 간다 */
    @Test
    void QR로_만나_역제안과_거두기를_거쳐_합의한다(CapturedOutput output) throws Exception {
        String joined = body(post(LENDER, "/join", "{\"method\":\"QR\",\"myRole\":\"LENDER\"}"));
        long id = JsonPath.<Integer>read(joined, "$.contractId");
        post(BORROWER, "/join/" + JsonPath.read(joined, "$.token"), "").andExpect(status().isOk());
        post(BORROWER, "/contracts/" + id + "/confirm", "{\"answer\":\"YES\"}").andExpect(status().isOk());
        post(LENDER, "/contracts/" + id + "/approve", "{\"answer\":\"YES\"}").andExpect(status().isOk());

        propose(BORROWER, id, detail(BORROWER, id, "$.version"), 300);
        propose(LENDER, id, detail(LENDER, id, "$.version"), 200);
        call(LENDER, id, "/offers/" + detail(LENDER, id, "$.latestOffer.offerId") + "/withdraw",
                "{\"version\":" + detail(LENDER, id, "$.version") + "}").andExpect(status().isOk());
        propose(LENDER, id, detail(LENDER, id, "$.version"), 250);
        call(BORROWER, id, "/agree", "{\"version\":" + detail(BORROWER, id, "$.version") + ",\"offerId\":"
                + detail(BORROWER, id, "$.latestOffer.offerId") + "}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.summary.amount").value(250));

        read(BORROWER, "/contracts/" + id + "/offers")
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].status").value("COUNTERED"))
                .andExpect(jsonPath("$.items[1].status").value("ACCEPTED"))
                .andExpect(jsonPath("$.items[1].round").value(2));
        assertThat(jdbc.queryForList("select telgm_cn from tb_otbx_evt_t order by sn", String.class))
                .extracting(signal -> JsonPath.<String>read(signal, "$.type"))
                .endsWith("OFFER_SENT", "OFFER_SENT", "OFFER_WITHDRAWN", "OFFER_SENT", "AGREED");
        assertThat(output).doesNotContain("가짜1").doesNotContain("0000-5678").doesNotContain("01000005678");
    }

    private int detail(long userId, long id, String path) throws Exception {
        return JsonPath.read(body(read(userId, "/contracts/" + id)), path);
    }

    private static String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private int propose(long userId, long id, int version, long amount) throws Exception {
        return JsonPath.read(call(userId, id, "/offers", offer(version, amount, null))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.offer.offerId");
    }

    private ResultActions read(long userId, String path) throws Exception {
        return mockMvc.perform(get("/api/v1" + path)
                .header(GatewayHeaders.USER_ID, userId).header(GatewayHeaders.USER_ROLE, "USER"));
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
        return post(userId, "/contracts/" + contractId + path, body);
    }

    private ResultActions post(long userId, String path, String body) throws Exception {
        return mockMvc.perform(MockMvcRequestBuilders.post("/api/v1" + path)
                .header(GatewayHeaders.USER_ID, userId).header(GatewayHeaders.USER_ROLE, "USER")
                .header(GatewayHeaders.DEVICE_ID, "device-" + userId)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
