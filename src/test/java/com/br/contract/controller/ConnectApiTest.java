package com.br.contract.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.br.common.client.InternalApiException;
import com.br.common.client.RemoteErrorCode;
import com.br.common.web.GatewayHeaders;
import com.br.contract.TestcontainersConfiguration;
import com.br.contract.client.UserClient;
import com.br.contract.dto.UserLookupResponse;
import com.br.contract.dto.UserSummaryResponse;
import com.br.contract.entity.PartyRole;
import com.br.contract.service.ConnectTransaction;
import com.jayway.jsonpath.JsonPath;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** 주소, 요청 검사, 응답 필드 이름을 실제 저장까지 이어서 본다. user만 대역이다. */
@Import(TestcontainersConfiguration.class)
// 시험용 신호가 로컬 브로커로 나가지 않게 outbox 발행을 미룬다
@SpringBootTest(properties = {"SERVICE_TOKEN=test-service-token", "br.outbox.relay-delay-ms=3600000"})
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class ConnectApiTest {

    private static final long LENDER = 1L;
    private static final long BORROWER = 2L;
    private static final String YES = "{\"answer\":\"YES\"}";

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
            // user를 기다리는 동안 DB 커넥션을 잡지 않는다
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return new UserSummaryResponse("가짜" + call.getArgument(0), LocalDate.of(1999, 3, 5),
                    "010-****-5678", "fake" + call.getArgument(0));
        });
    }

    @AfterEach
    void 만든_행을_지운다() {
        for (String table : new String[] {"tb_otbx_evt_t", "tb_ctrt_stts_hstry_l", "tb_ctrt_m", "tb_ftf_rcd_l",
                "tb_ctpt_idnty_l", "tb_qrcd_issu_l", "tb_rmte_sign_dmnd_t", "tb_ctpt_lnkg_t"}) {
            jdbc.update("delete from " + table);
        }
    }

    @Test
    void QR을_띄우고_찍고_두_사람이_확인하면_협상이_시작된다(CapturedOutput output) throws Exception {
        String joined = call(LENDER, "/join", "{\"method\":\"QR\",\"myRole\":\"LENDER\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.length()").value(5))
                .andExpect(jsonPath("$.status").value("WAITING_PEER"))
                .andExpect(jsonPath("$.tokenExpiresAt").isNotEmpty())
                .andExpect(jsonPath("$.expiresAt").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        int id = JsonPath.read(joined, "$.contractId");
        detail(LENDER, id).andExpect(jsonPath("$.peer").isEmpty());

        String refreshed = call(LENDER, "/contracts/" + id + "/qr", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$.tokenExpiresAt").isNotEmpty())
                .andExpect(jsonPath("$.expiresAt").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        String token = JsonPath.read(refreshed, "$.token");
        call(BORROWER, "/join/" + JsonPath.<String>read(joined, "$.token"), null)
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("JOIN_EXPIRED"));

        call(BORROWER, "/join/" + token, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$.contractId").value(id))
                .andExpect(jsonPath("$.peer.name").value("가짜1"))
                .andExpect(jsonPath("$.peer.birthDateMasked").value("1999.03.**"))
                .andExpect(jsonPath("$.peer.phoneMasked").value("010-****-5678"))
                .andExpect(jsonPath("$.joinedAt").isNotEmpty());
        detail(LENDER, id).andExpect(jsonPath("$.peer.name").value("가짜2"))
                .andExpect(jsonPath("$.peer.loginId").value("fake2"))
                .andExpect(jsonPath("$.peer.birthDate").isEmpty())
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("1999-03-05"))));

        call(BORROWER, "/contracts/" + id + "/confirm", YES)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$.status").value("PEER_CONFIRMED"))
                .andExpect(jsonPath("$.confirmedAt").isNotEmpty());
        call(LENDER, "/contracts/" + id + "/approve", YES)
                .andExpect(status().isOk())
                .andExpect(content().json("{\"status\":\"NEGOTIATING\",\"turnRole\":\"BORROWER\"}"));

        // 요청한 회원이 등록자와 수정자로 남는다
        assertThat(jdbc.queryForMap("select frst_rgtr_id, last_mdfr_id from tb_ctrt_m where sn = ?", id))
                .containsEntry("frst_rgtr_id", "MBR:1").containsEntry("last_mdfr_id", "MBR:1");
        assertThat(jdbc.queryForObject("select last_mdfr_id from tb_qrcd_issu_l where stts_cd = 'SCANNED'",
                String.class)).isEqualTo("MBR:2");
        assertThat(jdbc.queryForMap("select crdtr_istr_id, dbtr_istr_id from tb_ftf_rcd_l"))
                .containsEntry("crdtr_istr_id", "device-1").containsEntry("dbtr_istr_id", "device-2");
        assertThat(output).doesNotContain(token, "가짜1", "가짜2", "1999-03-05", "device-1", "device-2");
    }

    @Test
    void 거절과_취소는_끝난_상태와_이유를_준다(CapturedOutput output) throws Exception {
        int rejected = joined();
        call(BORROWER, "/contracts/" + rejected + "/reject", null).andExpect(status().isOk())
                .andExpect(content().json("{\"status\":\"CANCELLED\",\"endReason\":\"CONNECT_REJECTED\"}"));
        for (long userId : new long[] {LENDER, BORROWER}) {
            detail(userId, rejected).andExpect(jsonPath("$.peer.name").value("가짜" + (3 - userId)))
                    .andExpect(jsonPath("$.peer.loginId").isEmpty())
                    .andExpect(jsonPath("$.peer.birthDateMasked").isEmpty())
                    .andExpect(jsonPath("$.peer.phoneMasked").isEmpty());
        }

        int cancelled = joined();
        call(LENDER, "/contracts/" + cancelled + "/cancel", "{\"version\":0}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
        call(LENDER, "/contracts/" + cancelled + "/cancel", "{\"version\":1}").andExpect(status().isOk())
                .andExpect(content().json("{\"status\":\"CANCELLED\",\"endReason\":\"CONNECT_CANCELLED\"}"));
        assertThat(output).doesNotContain("device-1", "device-2");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "/join                | {}",
            "/join                | {\"method\":\"QR\"}",
            "/join                | {\"method\":\"NFC\",\"myRole\":\"LENDER\"}",
            "/contracts/1/confirm | {}",
            "/contracts/1/confirm | {\"answer\":\"NO\"}",
            "/contracts/1/approve | {\"answer\":\"NO\"}",
            "/contracts/1/cancel  | {}",
    })
    void 요청_값이_없거나_틀리면_400이다(String path, String body) throws Exception {
        call(LENDER, path, body).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void 초대는_받은_사람만_열고_보낸_사람은_상대의_이름_일부만_본다(CapturedOutput output) throws Exception {
        given(userClient.findByLoginId("fake2")).willAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return new UserLookupResponse(BORROWER, "가**", "5678", "ACTIVE");
        });
        String sent = call(LENDER, "/join", "{\"method\":\"INVITE\",\"myRole\":\"LENDER\",\"inviteeLoginId\":\"fake2\"}")
                .andExpect(status().isCreated()).andExpect(jsonPath("$.length()").value(5))
                .andExpect(jsonPath("$.status").value("WAITING_PEER"))
                .andExpect(jsonPath("$.token").isEmpty()).andExpect(jsonPath("$.tokenExpiresAt").isEmpty())
                .andExpect(jsonPath("$.expiresAt").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        int contractId = JsonPath.read(sent, "$.contractId");
        // 받은 사람의 알림에 보낸 사람의 가린 이름이 실린다.
        assertThat(jdbc.queryForObject("select telgm_cn from tb_otbx_evt_t", String.class))
                .contains("\"CONNECT_INVITED\"", "\"targetUserIds\":[" + BORROWER + "]", "\"actorNameMasked\":\"가**\"");

        detail(LENDER, contractId)
                .andExpect(jsonPath("$.method").value("INVITE")).andExpect(jsonPath("$.myAction").value("WAIT_PEER"))
                .andExpect(jsonPath("$.peer.name").value("가**")).andExpect(jsonPath("$.peer.loginId").value("fake2"))
                .andExpect(jsonPath("$.peer.phoneMasked").doesNotExist())
                .andExpect(jsonPath("$.peer.birthDateMasked").doesNotExist())
                .andExpect(jsonPath("$.expiresAt").exists());
        invite(LENDER, contractId).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("NOT_INVITEE"));

        invite(BORROWER, contractId).andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$.creator.name").value("가짜1"))
                .andExpect(jsonPath("$.creator.phoneMasked").value("010-****-5678"))
                .andExpect(jsonPath("$.creator.loginId").doesNotExist())
                .andExpect(jsonPath("$.creator.birthDateMasked").doesNotExist())
                .andExpect(jsonPath("$.myRole").value("BORROWER")).andExpect(jsonPath("$.expiresAt").exists());

        jdbc.update("update tb_rmte_sign_dmnd_t set expry_dt = date_sub(utc_timestamp(3), interval 1 second)");
        invite(BORROWER, contractId).andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("INVITE_EXPIRED"));
        assertThat(output).doesNotContain("fake2", "가짜", "가**");
    }

    @Test
    void 초대를_수락하면_두_사람이_서로의_이름을_보고_거절하면_보낸_사람이_거절을_안다(CapturedOutput output) throws Exception {
        int accepted = connectTransaction.sendInvite(LENDER, PartyRole.LENDER, BORROWER, "가**").contractId().intValue();
        answer(accepted, "accept").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("INVALID_STATE"));
        invite(BORROWER, accepted).andExpect(status().isOk());
        answer(accepted, "accept").andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$.status").value("NEGOTIATING")).andExpect(jsonPath("$.turnRole").value("BORROWER"));
        detail(BORROWER, accepted).andExpect(jsonPath("$.status").value("NEGOTIATING"))
                .andExpect(jsonPath("$.myRole").value("BORROWER")).andExpect(jsonPath("$.peer.name").value("가짜1"));
        detail(LENDER, accepted).andExpect(jsonPath("$.peer.name").value("가짜2"))
                .andExpect(jsonPath("$.connectedAt").exists());

        int declined = connectTransaction.sendInvite(LENDER, PartyRole.BORROWER, BORROWER, "가**").contractId().intValue();
        answer(declined, "decline").andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$.status").value("CANCELLED"));
        detail(LENDER, declined).andExpect(jsonPath("$.endReason").value("INVITE_DECLINED"))
                .andExpect(jsonPath("$.peer.loginId").value("fake2")).andExpect(jsonPath("$.peer.name").value("가**"))
                .andExpect(jsonPath("$.endedByRole").value("LENDER"));

        assertThat(jdbc.queryForList("select concat(rspns_cd, ' ', istr_id, ' ', ip_addr) from tb_ctpt_idnty_l order by sn",
                String.class)).containsExactly("YES device-2 203.0.113.7", "NO device-2 203.0.113.7");
        assertThat(output).doesNotContain("fake2", "가짜", "가**", "device-2", "203.0.113.7");
    }

    @Test
    void 초대를_거두면_받은_사람은_거둔_초대로_안내받는다() throws Exception {
        int contractId = connectTransaction.sendInvite(LENDER, PartyRole.LENDER, BORROWER, "가**").contractId().intValue();
        invite(BORROWER, contractId).andExpect(status().isOk());

        call(LENDER, "/contracts/" + contractId + "/cancel", "{\"version\":0}").andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2)).andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.endReason").value("INVITE_WITHDRAWN"));

        invite(BORROWER, contractId).andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("INVITE_WITHDRAWN"));
        answer(contractId, "accept").andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("INVITE_WITHDRAWN"));
        detail(LENDER, contractId).andExpect(jsonPath("$.endReason").value("INVITE_WITHDRAWN"))
                .andExpect(jsonPath("$.peer.loginId").value("fake2")).andExpect(jsonPath("$.peer.name").value("가**"))
                .andExpect(jsonPath("$.endedByRole").value("LENDER"));
    }

    @Test
    void 아이디로_초대할_상대를_찾고_찾을_수_없으면_404다(CapturedOutput output) throws Exception {
        given(userClient.findByLoginId("fake2")).willReturn(new UserLookupResponse(BORROWER, "가*", "5678", "ACTIVE"));
        given(userClient.findByLoginId("fake1")).willReturn(new UserLookupResponse(LENDER, "나*", "1234", "ACTIVE"));
        given(userClient.findByLoginId("nobody")).willThrow(new InternalApiException(
                new RemoteErrorCode("NOT_FOUND", HttpStatus.NOT_FOUND, "찾을 수 없어요."), Map.of()));

        // 회원 번호는 주지 않는다
        invitee("?loginId=fake2").andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$.nameMasked").value("가*")).andExpect(jsonPath("$.phoneLast4").value("5678"));
        invitee("?loginId=nobody").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("INVITEE_NOT_FOUND"));
        invitee("?loginId=fake1").andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("SELF_INVITE"));
        for (String wrong : new String[] {"", "?loginId=", "?loginId=@fake2"}) {
            invitee(wrong).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
        assertThat(output).doesNotContain("fake2", "nobody", "5678");
    }

    @Test
    void 초대할_수_없는_상대면_계약을_만들지_않는다(CapturedOutput output) throws Exception {
        given(userClient.findByLoginId("nobody")).willThrow(new InternalApiException(
                new RemoteErrorCode("NOT_FOUND", HttpStatus.NOT_FOUND, "찾을 수 없어요."), Map.of()));

        call(LENDER, "/join", "{\"method\":\"INVITE\",\"myRole\":\"LENDER\",\"inviteeLoginId\":\"nobody\"}")
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("INVITEE_NOT_FOUND"));
        call(LENDER, "/join", "{\"method\":\"INVITE\",\"myRole\":\"LENDER\"}")
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        assertThat(jdbc.queryForObject("select count(*) from tb_ctrt_m", Long.class)).isZero();
        assertThat(output).doesNotContain("nobody");
    }

    private ResultActions invitee(String query) throws Exception {
        return mockMvc.perform(get("/api/v1/join/invitee" + query)
                .header(GatewayHeaders.USER_ID, LENDER).header(GatewayHeaders.USER_ROLE, "USER"));
    }

    private ResultActions answer(int contractId, String answer) throws Exception {
        return mockMvc.perform(post("/api/v1/contracts/" + contractId + "/invite/" + answer)
                .header(GatewayHeaders.USER_ID, BORROWER).header(GatewayHeaders.USER_ROLE, "USER")
                .header(GatewayHeaders.DEVICE_ID, "device-" + BORROWER).header("X-Client-Ip", "203.0.113.7"));
    }

    private ResultActions invite(long userId, int contractId) throws Exception {
        return mockMvc.perform(get("/api/v1/contracts/" + contractId + "/invite")
                .header(GatewayHeaders.USER_ID, userId).header(GatewayHeaders.USER_ROLE, "USER"));
    }

    @Test
    void 기기_헤더가_없으면_확인도_초대의_답도_받지_않는다() throws Exception {
        mockMvc.perform(post("/api/v1/contracts/1/confirm").contentType(MediaType.APPLICATION_JSON).content(YES)
                        .header(GatewayHeaders.USER_ID, BORROWER).header(GatewayHeaders.USER_ROLE, "USER"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        for (String answer : new String[] {"accept", "decline"}) {
            mockMvc.perform(post("/api/v1/contracts/1/invite/" + answer)
                            .header(GatewayHeaders.USER_ID, BORROWER).header(GatewayHeaders.USER_ROLE, "USER"))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        }
    }

    private int joined() throws Exception {
        String joined = call(LENDER, "/join", "{\"method\":\"QR\",\"myRole\":\"LENDER\"}")
                .andReturn().getResponse().getContentAsString();
        call(BORROWER, "/join/" + JsonPath.<String>read(joined, "$.token"), null).andExpect(status().isOk());
        return JsonPath.read(joined, "$.contractId");
    }

    private ResultActions detail(long userId, int contractId) throws Exception {
        return mockMvc.perform(get("/api/v1/contracts/" + contractId)
                .header(GatewayHeaders.USER_ID, userId).header(GatewayHeaders.USER_ROLE, "USER"))
                .andExpect(status().isOk());
    }

    private ResultActions call(long userId, String path, String body) throws Exception {
        var request = post("/api/v1" + path.trim())
                .header(GatewayHeaders.USER_ID, userId).header(GatewayHeaders.USER_ROLE, "USER")
                .header(GatewayHeaders.DEVICE_ID, "device-" + userId);
        return mockMvc.perform(body == null ? request
                : request.contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
