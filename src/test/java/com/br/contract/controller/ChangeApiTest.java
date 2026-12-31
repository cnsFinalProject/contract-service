package com.br.contract.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.br.common.web.GatewayHeaders;
import com.br.contract.TestcontainersConfiguration;
import com.br.contract.client.DocumentClient;
import com.br.contract.client.RemainingInstallmentsResponse;
import com.br.contract.client.TradeClient;
import com.br.contract.client.UserClient;
import com.br.contract.dto.UserSummaryResponse;
import com.br.contract.service.ChangeExpiryScheduler;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Import(TestcontainersConfiguration.class)
// 시험용 이벤트가 로컬 브로커로 나가지 않게 outbox 발행을 미루고, 만료는 시험에서 직접 부른다
@SpringBootTest(properties = {"SERVICE_TOKEN=test-service-token", "br.outbox.relay-delay-ms=3600000",
        "br.change.expiry-cron=-"})
@AutoConfigureMockMvc
class ChangeApiTest {

    private static final long LENDER = 101L;
    private static final long OTHER_LENDER = 102L;
    private static final long BORROWER = 201L;
    private static final String DRAFT_ID = "3f0f7c1e-5a53-4a3c-9a55-0d6a5b1f0001";
    private static final LocalDate DUE = LocalDate.now(ZoneId.of("Asia/Seoul")).plusDays(30);

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private ChangeExpiryScheduler scheduler;
    @MockitoBean
    private UserClient userClient;
    @MockitoBean
    private DocumentClient documentClient;
    @MockitoBean
    private TradeClient tradeClient;

    @BeforeEach
    void setUp() {
        given(userClient.getSummary(any())).willAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return new UserSummaryResponse("가짜" + call.getArgument(0), LocalDate.of(1999, 3, 5),
                    "010-****-5678", "fake" + call.getArgument(0));
        });
        given(tradeClient.getRemainingInstallments(anyLong())).willAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return new RemainingInstallmentsResponse(100_000,
                    List.of(new RemainingInstallmentsResponse.Item("1", DUE)), null);
        });
    }

    @AfterEach
    void tearDown() {
        for (String table : List.of("tb_chg_dmnd_t", "tb_chg_bndl_t", "tb_otbx_evt_t", "tb_ctrt_stts_hstry_l",
                "tb_ctrt_ver_d", "tb_ctrt_m", "tb_ctpt_lnkg_t")) {
            jdbc.update("delete from " + table);
        }
    }

    @Test
    void 거절된_뒤_다시_보내면_같은_변경의_두_번째_요청이다() throws Exception {
        long contractId = insertContract(LENDER, "REPAYING");

        propose(BORROWER, contractId, null).andExpect(status().isCreated())
                .andExpect(jsonPath("$.change.status").value("PENDING"))
                .andExpect(jsonPath("$.change.requesterRole").value("BORROWER"))
                .andExpect(jsonPath("$.change.after[1].label").value("1-2"));
        long first = lastChangeId();
        post(LENDER, "/changes/" + first + "/reject", "{\"reasonCode\":\"DATE\",\"message\":\"조금 빨리요\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.change.status").value("REJECTED"))
                .andExpect(jsonPath("$.change.rejectReasonCode").value("DATE"));
        // 거절된 회차표를 그대로 다시 보낼 수는 없다
        propose(BORROWER, contractId, null).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("SAME_AS_REJECTED"));
        post(BORROWER, "/contracts/" + contractId + "/changes",
                "{" + change().replaceFirst("50000", "40000").replaceFirst("50000", "60000") + "}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.change.changeGroupId").value(first))
                .andExpect(jsonPath("$.change.requestNo").value(2));

        mockMvc.perform(as(LENDER, MockMvcRequestBuilders.get("/api/v1/contracts/" + contractId + "/changes")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.groups.length()").value(1))
                .andExpect(jsonPath("$.groups[0].status").value("PENDING"))
                .andExpect(jsonPath("$.groups[0].requests.length()").value(2));
        assertThat(events("CHANGE_PROPOSED")).hasSize(2).allMatch(e -> e.contains("[" + LENDER + "]"));
        assertThat(events("CHANGE_REJECTED")).hasSize(1).allMatch(e -> e.contains("[" + BORROWER + "]"));
        // 도우미가 만든 요청이 아니면 도우미에 알리지 않는다
        assertThat(events("assistantDraftId")).isEmpty();
    }

    @Test
    void 도우미가_만든_요청은_보냄과_거둠을_도우미에_알린다() throws Exception {
        long contractId = insertContract(LENDER, "REPAYING");

        propose(BORROWER, contractId, DRAFT_ID).andExpect(status().isCreated())
                .andExpect(jsonPath("$.change.source").value("AI"));
        post(BORROWER, "/changes/" + lastChangeId() + "/withdraw", "").andExpect(status().isOk())
                .andExpect(jsonPath("$.change.status").value("WITHDRAWN"));

        assertThat(events(DRAFT_ID)).satisfiesExactly(
                sent -> assertThat(sent).contains("\"SENT\""),
                withdrawn -> assertThat(withdrawn).contains("\"WITHDRAWN\""));
        assertThat(events("CHANGE_WITHDRAWN")).hasSize(1).allMatch(e -> e.contains("[" + LENDER + "]"));
    }

    @Test
    void 보내고_답할_수_있는_사람만_할_수_있다() throws Exception {
        long contractId = insertContract(LENDER, "REPAYING");

        propose(999L, contractId, null).andExpect(status().isForbidden())
                .andExpect(content().string(containsString("NOT_PARTY")));
        propose(LENDER, contractId, DRAFT_ID).andExpect(status().isForbidden())
                .andExpect(content().string(containsString("ROLE_NOT_ALLOWED")));
        propose(BORROWER, contractId, null).andExpect(status().isCreated());
        long changeId = lastChangeId();
        post(BORROWER, "/changes/" + changeId + "/reject", "{}").andExpect(status().isForbidden());
        post(LENDER, "/changes/" + changeId + "/withdraw", "").andExpect(status().isForbidden());
        propose(LENDER, contractId, null).andExpect(status().isConflict());

        assertThat(statuses()).containsExactly("PENDING");
    }

    @Test
    void 묶음에서_한_명이_거절하면_나머지도_끝난다() throws Exception {
        long mine = insertContract(LENDER, "REPAYING");
        long other = insertContract(OTHER_LENDER, "REPAYING");

        proposeBatch(mine, other).andExpect(status().isCreated())
                .andExpect(jsonPath("$.changes.length()").value(2));
        assertThat(events(DRAFT_ID)).hasSize(2).allMatch(e -> e.contains("\"SENT\""));
        long changeId = jdbc.queryForObject("select sn from tb_chg_dmnd_t where ctrt_sn = ?", Long.class, mine);
        post(LENDER, "/changes/" + changeId + "/reject", "{\"reasonCode\":\"AMOUNT\"}").andExpect(status().isOk());

        assertThat(statuses()).containsExactly("REJECTED", "WITHDRAWN");
        assertThat(events(DRAFT_ID)).hasSize(3).last().asString()
                .contains("\"REJECTED\"", "\"AMOUNT\"", "\"contractId\":" + mine);
        assertThat(events("CHANGE_BATCH_ENDED")).hasSize(1).allMatch(e -> e.contains("[" + OTHER_LENDER + "]"));
        mockMvc.perform(as(BORROWER, MockMvcRequestBuilders.get("/api/v1/change-batches/" + lastBatchId())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.items[0].rejectReason.code").value("AMOUNT"));
    }

    @Test
    void 묶음을_거두면_모두_거둔다() throws Exception {
        proposeBatch(insertContract(LENDER, "REPAYING"), insertContract(OTHER_LENDER, "REPAYING"))
                .andExpect(status().isCreated());

        post(BORROWER, "/changes/" + lastChangeId() + "/withdraw", "").andExpect(status().isConflict());
        post(BORROWER, "/change-batches/" + lastBatchId() + "/cancel", "").andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        assertThat(statuses()).containsExactly("WITHDRAWN", "WITHDRAWN");
        assertThat(events("\"WITHDRAWN\"")).hasSize(2);
        assertThat(events("CHANGE_WITHDRAWN")).hasSize(2);
    }

    @Test
    void 묶음에_보낼_수_없는_약속이_있으면_아무것도_보내지_않는다() throws Exception {
        long mine = insertContract(LENDER, "REPAYING");
        long done = insertContract(OTHER_LENDER, "COMPLETED");

        proposeBatch(mine, done).andExpect(status().isConflict())
                .andExpect(content().string(containsString("\"contractId\":" + done)));

        assertThat(statuses()).isEmpty();
        assertThat(events("")).isEmpty();
    }

    @Test
    void 답할_기한이_지나면_만료하고_두_사람과_도우미에_알린다() throws Exception {
        long contractId = insertContract(LENDER, "REPAYING");
        propose(BORROWER, contractId, DRAFT_ID).andExpect(status().isCreated());
        long changeId = lastChangeId();
        scheduler.expireOverdue();
        assertThat(statuses()).containsExactly("PENDING");

        jdbc.update("update tb_chg_dmnd_t set expry_dt = '2020-01-01'");
        post(LENDER, "/changes/" + changeId + "/reject", "{}")
                .andExpect(content().string(containsString("CHANGE_EXPIRED")));
        scheduler.expireOverdue();
        scheduler.expireOverdue();

        assertThat(statuses()).containsExactly("EXPIRED");
        assertThat(jdbc.queryForObject("select end_rsn_cd from tb_chg_dmnd_t", String.class))
                .isEqualTo("ANSWER_EXPIRED");
        assertThat(events("\"EXPIRED\"")).hasSize(1).allMatch(e -> e.contains(DRAFT_ID));
        assertThat(events("CHANGE_EXPIRED")).hasSize(1);
    }

    @Test
    void 묶음의_답할_기한이_지나면_모두_만료하고_도우미에는_한_번_알린다() throws Exception {
        proposeBatch(insertContract(LENDER, "REPAYING"), insertContract(OTHER_LENDER, "REPAYING"))
                .andExpect(status().isCreated());
        jdbc.update("update tb_chg_dmnd_t set expry_dt = '2020-01-01'");

        post(BORROWER, "/change-batches/" + lastBatchId() + "/cancel", "")
                .andExpect(content().string(containsString("INVALID_STATE")));
        scheduler.expireOverdue();

        assertThat(statuses()).containsExactly("EXPIRED", "EXPIRED");
        assertThat(events("\"EXPIRED\"")).hasSize(1);
        assertThat(jdbc.queryForObject("select end_rsn_cd from tb_chg_bndl_t", String.class)).isEqualTo("EXPIRED");
    }

    private ResultActions propose(long userId, long contractId, String draftId) throws Exception {
        String ai = draftId == null ? "" : ",\"source\":\"AI\",\"assistantDraftId\":\"" + draftId + "\"";
        return post(userId, "/contracts/" + contractId + "/changes", "{" + change() + ai + "}");
    }

    private ResultActions proposeBatch(long first, long second) throws Exception {
        return post(BORROWER, "/change-batches", """
                {"assistantDraftId":"%s","items":[{"contractId":%d,%s},{"contractId":%d,%s}]}
                """.formatted(DRAFT_ID, first, change(), second, change()));
    }

    private static String change() {
        return """
                "type":"SPLIT","newSchedule":[{"label":"1-1","dueDate":"%s","amount":50000},
                {"label":"1-2","dueDate":"%s","amount":50000}],"message":"나눠서 갚을게요"
                """.formatted(DUE, DUE.plusDays(30));
    }

    private ResultActions post(long userId, String path, String body) throws Exception {
        return mockMvc.perform(as(userId, MockMvcRequestBuilders.post("/api/v1" + path)
                .contentType(MediaType.APPLICATION_JSON).content(body)));
    }

    private static MockHttpServletRequestBuilder as(long userId, MockHttpServletRequestBuilder request) {
        return request.header(GatewayHeaders.USER_ID, userId).header(GatewayHeaders.USER_ROLE, "USER")
                .header(GatewayHeaders.DEVICE_ID, "device-" + userId);
    }

    private long insertContract(long lenderId, String status) {
        jdbc.update("insert into tb_ctpt_lnkg_t (rqstr_sn, rqstr_role_cd, ctpt_sn, mth_cd, stts_cd, cfmtn_dt)"
                + " values (?, 'LENDER', ?, 'QR', 'CONFIRMED', now(3))", lenderId, BORROWER);
        long linkId = jdbc.queryForObject("select max(sn) from tb_ctpt_lnkg_t", Long.class);
        jdbc.update("insert into tb_ctrt_m (doc_no, ctpt_lnkg_sn, crdtr_sn, dbtr_sn, stts_cd, prn_amt, dudt_ymd,"
                + " rpmt_type_cd, cmptn_dt) values (?, ?, ?, ?, ?, 100000, ?, 'LUMP_SUM', if(?, now(3), null))",
                "TEST-" + linkId, linkId, lenderId, BORROWER, status, DUE, status.equals("COMPLETED"));
        return jdbc.queryForObject("select max(sn) from tb_ctrt_m", Long.class);
    }

    private long lastChangeId() {
        return jdbc.queryForObject("select max(sn) from tb_chg_dmnd_t", Long.class);
    }

    private long lastBatchId() {
        return jdbc.queryForObject("select max(sn) from tb_chg_bndl_t", Long.class);
    }

    private List<String> statuses() {
        return jdbc.queryForList("select stts_cd from tb_chg_dmnd_t order by sn", String.class);
    }

    private List<String> events(String part) {
        return jdbc.queryForList("select telgm_cn from tb_otbx_evt_t order by sn", String.class).stream()
                .filter(event -> event.contains(part)).toList();
    }
}
