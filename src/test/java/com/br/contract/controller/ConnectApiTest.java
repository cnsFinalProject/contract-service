package com.br.contract.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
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
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
    void QR을_띄우고_갱신하고_찍은_뒤_연결을_끊는다(CapturedOutput output) throws Exception {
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

        call(BORROWER, "/contracts/" + id + "/cancel", "{\"version\":0}")
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
        call(BORROWER, "/contracts/" + id + "/cancel", "{\"version\":1}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.endReason").value("CONNECT_CANCELLED"));
        for (long userId : new long[] {LENDER, BORROWER}) {
            detail(userId, id).andExpect(jsonPath("$.peer.name").value("가짜" + (3 - userId)))
                    .andExpect(jsonPath("$.peer.loginId").isEmpty())
                    .andExpect(jsonPath("$.peer.birthDateMasked").isEmpty())
                    .andExpect(jsonPath("$.peer.phoneMasked").isEmpty());
        }

        // 요청한 회원이 등록자와 수정자로 남는다
        assertThat(jdbc.queryForMap("select frst_rgtr_id, last_mdfr_id from tb_ctrt_m where sn = ?", id))
                .containsEntry("frst_rgtr_id", "MBR:1").containsEntry("last_mdfr_id", "MBR:2");
        assertThat(jdbc.queryForObject("select last_mdfr_id from tb_qrcd_issu_l where stts_cd = 'SCANNED'",
                String.class)).isEqualTo("MBR:2");
        assertThat(output).doesNotContain(token, "가짜1", "가짜2", "1999-03-05");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "/join                | {}",
            "/join                | {\"method\":\"QR\"}",
            "/join                | {\"method\":\"NFC\",\"myRole\":\"LENDER\"}",
            "/contracts/1/cancel  | {}",
    })
    void 요청_값이_없거나_틀리면_400이다(String path, String body) throws Exception {
        call(LENDER, path, body).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test
    void 초대는_받은_사람만_열고_보낸_사람은_상대의_이름_일부만_본다(CapturedOutput output) throws Exception {
        // 초대 보내기(API-CTR-04 INVITE)는 아직 열지 않아 저장만 부른다
        int contractId = connectTransaction.sendInvite(LENDER, PartyRole.LENDER, BORROWER, "가**")
                .contractId().intValue();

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

    private ResultActions invite(long userId, int contractId) throws Exception {
        return mockMvc.perform(get("/api/v1/contracts/" + contractId + "/invite")
                .header(GatewayHeaders.USER_ID, userId).header(GatewayHeaders.USER_ROLE, "USER"));
    }

    private ResultActions detail(long userId, int contractId) throws Exception {
        return mockMvc.perform(get("/api/v1/contracts/" + contractId)
                .header(GatewayHeaders.USER_ID, userId).header(GatewayHeaders.USER_ROLE, "USER"))
                .andExpect(status().isOk());
    }

    private ResultActions call(long userId, String path, String body) throws Exception {
        var request = post("/api/v1" + path.trim())
                .header(GatewayHeaders.USER_ID, userId).header(GatewayHeaders.USER_ROLE, "USER");
        return mockMvc.perform(body == null ? request
                : request.contentType(MediaType.APPLICATION_JSON).content(body));
    }
}
