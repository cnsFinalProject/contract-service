package com.br.contract.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.br.common.error.BusinessException;
import com.br.common.web.GatewayHeaders;
import com.br.contract.TestcontainersConfiguration;
import com.br.contract.client.DocumentClient;
import com.br.contract.client.RemainingInstallmentsResponse;
import com.br.contract.client.TradeClient;
import com.br.contract.client.UserClient;
import com.br.contract.dto.OriginalDocumentCreateRequest;
import com.br.contract.dto.OriginalDocumentResponse;
import com.br.contract.dto.UserPhoneResponse;
import com.br.contract.dto.UserSummaryResponse;
import com.br.contract.service.ChangeExpiryScheduler;
import com.br.contract.service.ChangeRequestService;
import com.br.contract.service.ChangeTransaction;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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

    @Autowired
    private ChangeTransaction changeTransaction;
    @Autowired
    private ChangeRequestService changeRequestService;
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
        given(userClient.getPhone(any())).willReturn(new UserPhoneResponse("01000000001"));
        given(documentClient.createOriginal(any())).willAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            return new OriginalDocumentResponse("a".repeat(64));
        });
    }

    @AfterEach
    void tearDown() {
        // 요청과 새 차용증이 서로를 가리켜서 먼저 끊는다
        jdbc.update("update tb_chg_dmnd_t set stts_cd = 'PENDING', prcs_dt = null, rslt_ver_sn = null,"
                + " sign_expry_dt = null, chg_dt = null where rslt_ver_sn is not null");
        jdbc.update("delete from tb_ctrt_ver_d");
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

    @Test
    void 수락하면_새_차용증이_만들어지고_서명을_기다린다() throws Exception {
        long contractId = insertContract(LENDER, "REPAYING");
        String contractNo = jdbc.queryForObject("select doc_no from tb_ctrt_m", String.class);
        propose(BORROWER, contractId, DRAFT_ID);
        long changeId = lastChangeId();

        accept(BORROWER, changeId).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ROLE_NOT_ALLOWED"));
        accept(OTHER_LENDER, changeId).andExpect(jsonPath("$.code").value("NOT_PARTY"));
        accept(LENDER, changeId).andExpect(status().isOk())
                .andExpect(jsonPath("$.change.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.change.signDueAt").isNotEmpty())
                .andExpect(jsonPath("$.newDocument.contractNo").value(contractNo + "-2"))
                .andExpect(jsonPath("$.newDocument.version").value(2))
                .andExpect(jsonPath("$.newDocument.signOrder[0]").value(LENDER))
                .andExpect(jsonPath("$.newDocument.signOrder[1]").value(BORROWER));
        assertThat(events("CHANGE_ACCEPTED")).hasSize(1).allMatch(e -> e.contains("[" + BORROWER + "]"));
        accept(LENDER, changeId).andExpect(jsonPath("$.code").value("INVALID_STATE"));

        ArgumentCaptor<OriginalDocumentCreateRequest> request =
                ArgumentCaptor.forClass(OriginalDocumentCreateRequest.class);
        verify(documentClient).createOriginal(request.capture());
        assertThat(request.getValue().kind()).isEqualTo("REPLACEMENT");
        assertThat(request.getValue().offerId()).isNull();
        assertThat(request.getValue().changeId()).isEqualTo(changeId);
        assertThat(request.getValue().replacesContractNo()).isEqualTo(contractNo);
        assertThat(newVersions()).isEqualTo(1);
        assertThat(jdbc.queryForObject("select timestampdiff(hour, prcs_dt, sign_expry_dt) from tb_chg_dmnd_t",
                Integer.class)).isEqualTo(24);
        // 둘 다 서명해야 바뀌므로 요청한 사람에게만 알리고 trade와 ai에는 보내지 않는다
        assertThat(events("")).hasSize(3).allMatch(e -> e.contains("CHANGE_PROPOSED") || e.contains("\"SENT\"")
                || e.contains("CHANGE_ACCEPTED"));
    }

    @Test
    void 약속_목록과_상세에_걸린_변경과_남은_횟수와_할_일이_나온다() throws Exception {
        long contractId = insertContract(LENDER, "REPAYING");
        detail(LENDER, contractId).andExpect(jsonPath("$.myAction").value("WAIT_REPAYMENT"))
                .andExpect(jsonPath("$.pendingChange").isEmpty())
                .andExpect(jsonPath("$.changeLimits.changesUsed").value(0))
                .andExpect(jsonPath("$.changeLimits.changesMax").value(3));
        card(LENDER).andExpect(jsonPath("$.items[0].changePending").value(false));

        propose(BORROWER, contractId, null);
        detail(LENDER, contractId).andExpect(jsonPath("$.myAction").value("RESPOND_CHANGE"))
                .andExpect(jsonPath("$.pendingChange.changeId").value(lastChangeId()))
                .andExpect(jsonPath("$.pendingChange.before[0].label").value("1"))
                .andExpect(jsonPath("$.pendingChange.after[1].label").value("1-2"));
        detail(BORROWER, contractId).andExpect(jsonPath("$.myAction").value("WAIT_CHANGE"))
                .andExpect(jsonPath("$.changeLimits.requestsInCurrent").value(1));
        card(LENDER).andExpect(jsonPath("$.items[0].changePending").value(true))
                .andExpect(jsonPath("$.items[0].myAction").value("RESPOND_CHANGE"));

        // 수락한 사람이 먼저 서명한다
        accept(LENDER, lastChangeId());
        detail(LENDER, contractId).andExpect(jsonPath("$.myAction").value("SIGN_CHANGE"))
                .andExpect(jsonPath("$.pendingChange.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.changeLimits.changesUsed").value(1));
        detail(BORROWER, contractId).andExpect(jsonPath("$.myAction").value("WAIT_CHANGE"));
    }

    @Test
    void 갚는_날이_지났으면_빌린_사람의_할_일을_변경_기다리기로_알리지_않는다() throws Exception {
        long contractId = insertContract(LENDER, "REPAYING");
        propose(BORROWER, contractId, null);
        jdbc.update("update tb_ctrt_ver_d set cnd_cn = replace(cnd_cn, ?, '2020-01-01')", DUE.toString());

        detail(BORROWER, contractId).andExpect(status().isOk()).andExpect(jsonPath("$.myAction").isEmpty());
    }

    @Test
    void 기한이_지났거나_보낸_뒤_갚는_돈이_달라졌으면_수락할_수_없다() throws Exception {
        long contractId = insertContract(LENDER, "REPAYING");
        propose(BORROWER, contractId, null);
        long changeId = lastChangeId();

        given(tradeClient.getRemainingInstallments(anyLong())).willReturn(new RemainingInstallmentsResponse(70_000,
                List.of(new RemainingInstallmentsResponse.Item("1", DUE)), null));
        accept(LENDER, changeId).andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("SCHEDULE_INVALID"));
        given(tradeClient.getRemainingInstallments(anyLong())).willReturn(new RemainingInstallmentsResponse(100_000,
                List.of(new RemainingInstallmentsResponse.Item("1", DUE)),
                new RemainingInstallmentsResponse.PendingRepayment(7L)));
        accept(LENDER, changeId).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("REPAYMENT_IN_PROGRESS"));
        jdbc.update("update tb_chg_dmnd_t set expry_dt = '2020-01-01'");
        accept(LENDER, changeId).andExpect(status().isGone())
                .andExpect(jsonPath("$.code").value("CHANGE_EXPIRED"));

        assertThat(statuses()).containsExactly("PENDING");
        assertThat(newVersions()).isZero();
    }

    @Test
    void 묶음은_모두_수락해야_서명_기한이_정해진다() throws Exception {
        long second = sendBatchAndAcceptFirst();
        String batch = "/api/v1/change-batches/" + lastBatchId();

        mockMvc.perform(as(BORROWER, MockMvcRequestBuilders.get(batch))).andExpect(status().isOk())
                .andExpect(jsonPath("$.signDueAt").isEmpty());
        assertThat(changeRequestService.getBorrowedContracts(BORROWER).items())
                .hasSize(2).allSatisfy(item -> assertThat(item.pendingChange().signDueAt()).isNull());
        accept(OTHER_LENDER, second).andExpect(status().isOk())
                .andExpect(jsonPath("$.change.signDueAt").isNotEmpty());
        assertThat(changeRequestService.getBorrowedContracts(BORROWER).items())
                .hasSize(2).allSatisfy(item -> assertThat(item.pendingChange().signDueAt()).isNotNull());
        mockMvc.perform(as(BORROWER, MockMvcRequestBuilders.get(batch)))
                .andExpect(jsonPath("$.signDueAt").isNotEmpty());

        assertThat(statuses()).containsExactly("ACCEPTED", "ACCEPTED");
        assertThat(jdbc.queryForObject("select count(distinct sign_expry_dt) from tb_chg_dmnd_t", Integer.class))
                .isEqualTo(1);
    }

    @Test
    void 묶음에서_한_명이_거절하면_수락한_것도_되돌린다() throws Exception {
        long second = sendBatchAndAcceptFirst();

        post(OTHER_LENDER, "/changes/" + second + "/reject", "{\"reasonCode\":\"DATE\"}").andExpect(status().isOk());

        assertThat(statuses()).containsExactly("WITHDRAWN", "REJECTED");
        assertThat(newVersions()).isZero();
    }

    @Test
    void 묶음을_거두면_수락한_것도_되돌린다() throws Exception {
        sendBatchAndAcceptFirst();

        post(BORROWER, "/change-batches/" + lastBatchId() + "/cancel", "").andExpect(status().isOk());

        assertThat(statuses()).containsExactly("WITHDRAWN", "WITHDRAWN");
        assertThat(newVersions()).isZero();
    }

    @Test
    void 묶음에서_한_명이_답하지_않으면_수락한_사람은_기한_지남으로_남지_않는다() throws Exception {
        sendBatchAndAcceptFirst();
        jdbc.update("update tb_chg_dmnd_t set expry_dt = '2020-01-01' where stts_cd = 'PENDING'");

        scheduler.expireOverdue();

        assertThat(statuses()).containsExactly("WITHDRAWN", "EXPIRED");
        assertThat(newVersions()).isZero();
        assertThat(jdbc.queryForObject("select end_rsn_cd from tb_chg_bndl_t", String.class)).isEqualTo("EXPIRED");
        assertThat(events("CHANGE_BATCH_ENDED")).hasSize(1).first().asString()
                .contains("\"targetUserIds\":[" + LENDER + "]");
        assertThat(events("CHANGE_EXPIRED")).hasSize(1);
        assertThat(events("\"EXPIRED\"")).hasSize(1);
    }

    @Test
    void 묶음에서_수락을_취소하면_답을_기다리던_때로_돌아가고_다시_수락할_수_있다() throws Exception {
        long second = sendBatchAndAcceptFirst();
        long first = second - 1;

        post(BORROWER, "/changes/" + first + "/accept-cancel", "")
                .andExpect(jsonPath("$.code").value("ROLE_NOT_ALLOWED"));
        post(OTHER_LENDER, "/changes/" + first + "/accept-cancel", "")
                .andExpect(jsonPath("$.code").value("NOT_PARTY"));
        post(LENDER, "/changes/" + first + "/accept-cancel", "").andExpect(status().isOk())
                .andExpect(jsonPath("$.change.status").value("PENDING"))
                .andExpect(jsonPath("$.change.answeredAt").isEmpty());

        assertThat(statuses()).containsExactly("PENDING", "PENDING");
        assertThat(newVersions()).isZero();
        assertThat(events("CHANGE_ACCEPT_CANCELLED")).hasSize(1);
        post(LENDER, "/changes/" + first + "/accept-cancel", "")
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));
        accept(LENDER, first).andExpect(status().isOk());
        assertThat(newVersions()).isEqualTo(1);
    }

    @Test
    void 답_기한이_지난_뒤에_수락을_취소하면_묶음이_바로_끝난다() throws Exception {
        long first = sendBatchAndAcceptFirst() - 1;
        jdbc.update("update tb_chg_dmnd_t set expry_dt = '2020-01-01'");

        post(LENDER, "/changes/" + first + "/accept-cancel", "").andExpect(status().isOk())
                .andExpect(jsonPath("$.change.status").value("EXPIRED"));

        assertThat(statuses()).containsExactly("EXPIRED", "EXPIRED");
        assertThat(jdbc.queryForObject("select end_rsn_cd from tb_chg_bndl_t", String.class)).isEqualTo("EXPIRED");
    }

    @Test
    void 서명_기한이_지나면_원래_일정으로_끝나고_새로_요청할_수_있다() throws Exception {
        long contractId = insertContract(LENDER, "REPAYING");
        propose(BORROWER, contractId, DRAFT_ID);
        accept(LENDER, lastChangeId()).andExpect(status().isOk());
        // 하나만 보낸 요청은 수락을 취소할 수 없다
        post(LENDER, "/changes/" + lastChangeId() + "/accept-cancel", "")
                .andExpect(jsonPath("$.code").value("INVALID_STATE"));

        scheduler.expireOverdue();
        assertThat(statuses()).containsExactly("ACCEPTED");
        passSignDue();
        scheduler.expireOverdue();

        assertThat(statuses()).containsExactly("EXPIRED");
        assertThat(jdbc.queryForObject("select end_rsn_cd from tb_chg_dmnd_t", String.class))
                .isEqualTo("SIGN_EXPIRED");
        assertThat(newVersions()).isZero();
        assertThat(events("CHANGE_SIGN_EXPIRED")).hasSize(1);
        assertThat(events("\"EXPIRED\"")).hasSize(1).allMatch(e -> e.contains(DRAFT_ID));
        propose(BORROWER, contractId, null).andExpect(status().isCreated());
    }

    @Test
    void 묶음의_서명_기한이_지나면_모두_끝나고_도우미에는_한_번_알린다() throws Exception {
        accept(OTHER_LENDER, sendBatchAndAcceptFirst()).andExpect(status().isOk());
        passSignDue();

        scheduler.expireOverdue();

        assertThat(statuses()).containsExactly("EXPIRED", "EXPIRED");
        assertThat(newVersions()).isZero();
        assertThat(jdbc.queryForObject("select end_rsn_cd from tb_chg_bndl_t", String.class))
                .isEqualTo("SIGN_EXPIRED");
        assertThat(events("CHANGE_SIGN_EXPIRED")).hasSize(2);
        assertThat(events("\"EXPIRED\"")).hasSize(1);
    }

    /** 서명 기한은 수락한 때부터 24시간보다 이를 수 없어 둘 다 앞당긴다 */
    @Test
    void 서명_기한이_지난_뒤에_수락을_취소하면_서명_기한_만료로_끝난다() throws Exception {
        long changeId = sendBatchAndAcceptFirst();
        accept(OTHER_LENDER, changeId).andExpect(status().isOk());
        passSignDue();

        post(OTHER_LENDER, "/changes/" + changeId + "/accept-cancel", "").andExpect(status().isOk());

        assertThat(statuses()).containsExactly("EXPIRED", "EXPIRED");
        assertThat(jdbc.queryForObject("select end_rsn_cd from tb_chg_bndl_t", String.class))
                .isEqualTo("SIGN_EXPIRED");
        assertThat(events("CHANGE_ACCEPT_CANCELLED")).isEmpty();
    }

    @Test
    void 모두_서명하면_묶음이_함께_적용되고_trade와_도우미에_알린다() throws Exception {
        long waiting = sendBatchAndAcceptFirst();
        assertThatThrownBy(() -> changeTransaction.apply(waiting, contractIds()))
                .isInstanceOf(BusinessException.class);
        accept(OTHER_LENDER, waiting).andExpect(status().isOk());

        changeTransaction.apply(waiting, contractIds());

        assertThat(statuses()).containsExactly("APPLIED", "APPLIED");
        assertThat(jdbc.queryForObject("select stts_cd from tb_chg_bndl_t", String.class)).isEqualTo("CONFIRMED");
        assertThat(jdbc.queryForList("select now_ver_no from tb_ctrt_m", Integer.class)).containsExactly(2, 2);
        assertThat(events("newSchedule")).hasSize(2).first().asString().contains("\"version\":2")
                .contains("-2\"", "{\"label\":\"1-2\",\"dueDate\":\"" + DUE.plusDays(30) + "\",\"amount\":50000}");
        assertThat(events("\"APPLIED\"")).hasSize(2).allMatch(e -> e.contains(DRAFT_ID));
        assertThat(events("CHANGE_APPLIED")).hasSize(2);
        // 적용된 뒤에는 서명 기한이 지나도 그대로이고, 새 변경을 요청할 수 있다
        passSignDue();
        scheduler.expireOverdue();
        assertThat(statuses()).containsExactly("APPLIED", "APPLIED");
        detail(LENDER, contractIds().getFirst()).andExpect(jsonPath("$.pendingChange").isEmpty())
                .andExpect(jsonPath("$.changeLimits.changesUsed").value(1));
    }

    @Test
    void 서명하는_사이_남은_돈이_바뀌면_모두_원래대로_끝난다() throws Exception {
        accept(OTHER_LENDER, sendBatchAndAcceptFirst()).andExpect(status().isOk());

        changeTransaction.endByScheduleChange(lastChangeId(), contractIds());

        assertThat(statuses()).containsExactly("EXPIRED", "EXPIRED");
        assertThat(newVersions()).isZero();
        assertThat(jdbc.queryForList("select end_rsn_cd from tb_chg_dmnd_t union all select end_rsn_cd from tb_chg_bndl_t",
                String.class)).containsOnly("SCHEDULE_CHANGED");
        assertThat(events("CHANGE_VOIDED")).hasSize(2);
        assertThat(events("\"EXPIRED\"")).hasSize(1);
        assertThat(events("newSchedule")).isEmpty();
    }

    private List<Long> contractIds() {
        return jdbc.queryForList("select sn from tb_ctrt_m order by sn", Long.class);
    }

    private void passSignDue() {
        jdbc.update("update tb_chg_dmnd_t set prcs_dt = '2020-01-01', sign_expry_dt = '2020-01-02'");
    }

    /** 두 명에게 묶어 보내고 첫 번째만 수락한다. 두 번째 요청의 id를 돌려준다. */
    private long sendBatchAndAcceptFirst() throws Exception {
        proposeBatch(insertContract(LENDER, "REPAYING"), insertContract(OTHER_LENDER, "REPAYING"))
                .andExpect(status().isCreated());
        long first = jdbc.queryForObject("select min(sn) from tb_chg_dmnd_t", Long.class);
        accept(LENDER, first).andExpect(status().isOk())
                .andExpect(jsonPath("$.change.signDueAt").isEmpty());
        assertThat(newVersions()).isEqualTo(1);
        return lastChangeId();
    }

    private ResultActions accept(long userId, long changeId) throws Exception {
        return post(userId, "/changes/" + changeId + "/accept", "");
    }

    private ResultActions detail(long userId, long contractId) throws Exception {
        return mockMvc.perform(as(userId, MockMvcRequestBuilders.get("/api/v1/contracts/" + contractId)));
    }

    private ResultActions card(long userId) throws Exception {
        return mockMvc.perform(as(userId, MockMvcRequestBuilders.get("/api/v1/me/contracts?scope=ACTIVE")));
    }

    private int newVersions() {
        return jdbc.queryForObject("select count(*) from tb_ctrt_ver_d where ver_no > 1", Integer.class);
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
        long contractId = jdbc.queryForObject("select max(sn) from tb_ctrt_m", Long.class);
        // 첫 차용증 한 줄만 있으면 되어서 근거 제안은 만들지 않는다
        jdbc.update("set statement foreign_key_checks = 0 for insert into tb_ctrt_ver_d (ctrt_sn, ver_no, ver_doc_no,"
                + " chg_type_cd, cnd_cn, doc_hash, bss_prp_sn, bss_prp_acpt_flag)"
                + " select sn, 1, doc_no, 'INITIAL', ?, repeat('0', 64), sn, 1 from tb_ctrt_m where sn = ?",
                "{\"amount\":100000,\"dueDate\":\"%1$s\",\"installments\":[{\"seq\":1,\"dueDate\":\"%1$s\",\"amount\":100000}]}"
                        .formatted(DUE), contractId);
        return contractId;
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
