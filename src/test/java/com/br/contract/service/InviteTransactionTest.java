package com.br.contract.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.br.common.error.BusinessException;
import com.br.common.error.CommonErrorCode;
import com.br.common.error.ErrorCode;
import com.br.common.event.EventPublisher;
import com.br.contract.TestcontainersConfiguration;
import com.br.contract.client.UserClient;
import com.br.contract.dto.CancelConnectResponse;
import com.br.contract.dto.ConnectedResponse;
import com.br.contract.dto.JoinResponse;
import com.br.contract.entity.ContractStatus;
import com.br.contract.entity.EndReason;
import com.br.contract.entity.PartyRole;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** 초대의 저장. 여러 테이블을 함께 바꾸고 잠그는 코드라 실제 MariaDB로 본다. 메서드마다 실제로 커밋하고 끝나면 지운다. */
@DataJpaTest
@ExtendWith(OutputCaptureExtension.class)
@Import({TestcontainersConfiguration.class, ConnectTransaction.class, ConnectService.class,
        EventPublisher.class, JacksonAutoConfiguration.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class InviteTransactionTest {

    private static final long SENDER = 1L;
    private static final long RECEIVER = 2L;
    private static final long STRANGER = 3L;
    private static final String DEVICE = "device-2";
    private static final String IP = "203.0.113.7";

    @Autowired
    private ConnectTransaction connectTransaction;

    @MockitoBean
    private UserClient userClient;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TransactionTemplate transaction;

    @AfterEach
    void 만든_행을_지운다() {
        for (String table : new String[] {"tb_otbx_evt_t", "tb_ctrt_stts_hstry_l", "tb_ctrt_m",
                "tb_ctpt_idnty_l", "tb_rmte_sign_dmnd_t", "tb_ctpt_lnkg_t"}) {
            jdbc.update("delete from " + table);
        }
    }

    @ParameterizedTest
    @EnumSource(PartyRole.class)
    void 초대를_보내면_보낸_사람만_당사자이고_받은_사람은_초대_행에만_있다(PartyRole senderRole, CapturedOutput output) {
        JoinResponse sent = connectTransaction.sendInvite(SENDER, senderRole, RECEIVER, "가*");
        long contractId = sent.contractId();
        boolean lender = senderRole == PartyRole.LENDER;

        assertThat(sent.status()).isEqualTo(ContractStatus.WAITING_PEER);
        assertThat(sent.token()).isNull();
        assertThat(sent.tokenExpiresAt()).isNull();
        assertThat(contract(contractId)).containsEntry("stts_cd", "WAITING_PEER").containsEntry("ver", 0)
                .containsEntry("crdtr_sn", lender ? SENDER : null).containsEntry("dbtr_sn", lender ? null : SENDER);
        assertThat(link()).containsEntry("stts_cd", "OPEN").containsEntry("mth_cd", "INVITE")
                .containsEntry("rqstr_sn", SENDER).containsEntry("rqstr_role_cd", senderRole.name())
                .containsEntry("ctpt_sn", null);
        assertThat(invite()).containsEntry("stts_cd", "SENT").containsEntry("sndr_sn", SENDER)
                .containsEntry("rcvr_sn", RECEIVER).containsEntry("opn_dt", null).containsEntry("end_dt", null);
        assertThat(inviteTime("expry_dt")).isEqualTo(sent.expiresAt());
        assertThat(Duration.between(Instant.now(), sent.expiresAt()))
                .isBetween(Duration.ofSeconds(170), Duration.ofSeconds(180));
        assertThat(jdbc.queryForMap("select * from tb_ctrt_stts_hstry_l"))
                .containsEntry("bfr_stts_cd", null).containsEntry("aftr_stts_cd", "WAITING_PEER")
                .containsEntry("actr_sn", SENDER);
        assertThat(jdbc.queryForMap("select * from tb_otbx_evt_t"))
                .containsEntry("evt_type_cd", "signal").containsEntry("aggr_sn", contractId)
                .containsEntry("telgm_cn", "{\"type\":\"CONNECT_INVITED\",\"contractId\":" + contractId
                        + ",\"version\":0,\"targetUserIds\":[" + RECEIVER + "],\"lenderUserId\":" + (lender ? SENDER : RECEIVER)
                        + ",\"borrowerUserId\":" + (lender ? RECEIVER : SENDER) + ",\"inPerson\":null,"
                        + "\"actorNameMasked\":\"가*\"}");
        assertThat(output).doesNotContain("가*");
    }

    @ParameterizedTest
    @EnumSource(PartyRole.class)
    void 받은_사람이_열면_처음_한_번만_연_시각이_남고_계약_version은_그대로다(PartyRole senderRole) {
        long contractId = connectTransaction.sendInvite(SENDER, senderRole, RECEIVER, "가*").contractId();

        assertThat(connectTransaction.findInviteSender(contractId, RECEIVER)).isEqualTo(SENDER);
        ConnectTransaction.OpenedInvite opened = connectTransaction.openInvite(contractId, RECEIVER);

        assertThat(opened.receiverRole())
                .isEqualTo(senderRole == PartyRole.LENDER ? PartyRole.BORROWER : PartyRole.LENDER);
        assertThat(opened.expiresAt()).isEqualTo(inviteTime("expry_dt"));
        assertThat(invite()).containsEntry("stts_cd", "OPENED");
        Instant firstOpenedAt = inviteTime("opn_dt");
        assertThat(firstOpenedAt).isNotNull();
        assertThat(contract(contractId)).containsEntry("stts_cd", "WAITING_PEER").containsEntry("ver", 0);
        assertThat(count("tb_otbx_evt_t")).isEqualTo(1);

        jdbc.update("update tb_rmte_sign_dmnd_t set opn_dt = date_sub(opn_dt, interval 10 second)");
        Instant moved = inviteTime("opn_dt");
        assertThat(connectTransaction.openInvite(contractId, RECEIVER).expiresAt()).isEqualTo(opened.expiresAt());
        assertThat(inviteTime("opn_dt")).isEqualTo(moved);
    }

    @ParameterizedTest
    @ValueSource(longs = {SENDER, STRANGER})
    void 받은_사람이_아니면_초대가_어떤_상태든_NOT_INVITEE다(long userId) {
        long contractId = connectTransaction.sendInvite(SENDER, PartyRole.LENDER, RECEIVER, "가*").contractId();

        assertAllRejected(contractId, userId, ContractErrorCode.NOT_INVITEE);
        expire();
        assertAllRejected(contractId, userId, ContractErrorCode.NOT_INVITEE);
        end("WITHDRAWN");
        assertAllRejected(contractId, userId, ContractErrorCode.NOT_INVITEE);
    }

    @Test
    void 초대로_연_계약은_QR_연결의_확인과_승인과_거절로_바뀌지_않는다() {
        long contractId = connectTransaction.sendInvite(SENDER, PartyRole.LENDER, RECEIVER, "가*").contractId();
        connectTransaction.openInvite(contractId, RECEIVER);

        for (long userId : new long[] {SENDER, RECEIVER}) {
            // 받은 사람은 수락하기 전까지 당사자가 아니다
            ErrorCode code = userId == SENDER ? CommonErrorCode.INVALID_STATE : CommonErrorCode.NOT_PARTY;
            assertError(() -> connectTransaction.confirm(contractId, userId, "device"), code);
            assertError(() -> connectTransaction.approve(contractId, userId, "device"), code);
            assertError(() -> connectTransaction.reject(contractId, userId, "device"), code);
        }
        assertThat(contract(contractId)).containsEntry("stts_cd", "WAITING_PEER");
        assertThat(invite()).containsEntry("stts_cd", "OPENED");
    }

    @Test
    void QR로_연_계약이나_없는_계약에는_초대가_없다() {
        long qrContractId = connectTransaction.openByQr(SENDER).contractId();

        assertAllRejected(qrContractId, RECEIVER, ContractErrorCode.NOT_INVITEE);
        assertAllRejected(999_999L, RECEIVER, ContractErrorCode.CONTRACT_NOT_FOUND);
        jdbc.update("delete from tb_qrcd_issu_l");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void 삼_분이_지나면_만료_작업이_돌기_전이어도_열_수_없다(boolean opened) {
        long contractId = connectTransaction.sendInvite(SENDER, PartyRole.LENDER, RECEIVER, "가*").contractId();
        if (opened) {
            connectTransaction.openInvite(contractId, RECEIVER);
        }
        expire();

        assertAllRejected(contractId, RECEIVER, ContractErrorCode.INVITE_EXPIRED);
        assertThat(invite()).containsEntry("stts_cd", opened ? "OPENED" : "SENT");
    }

    @Test
    void 끝난_초대는_끝난_이유에_맞는_오류로_답한다() {
        long contractId = connectTransaction.sendInvite(SENDER, PartyRole.LENDER, RECEIVER, "가*").contractId();

        end("DECLINED");
        assertAllRejected(contractId, RECEIVER, CommonErrorCode.INVALID_STATE);
        end("EXPIRED");
        assertAllRejected(contractId, RECEIVER, ContractErrorCode.INVITE_EXPIRED);
        end("WITHDRAWN");
        assertAllRejected(contractId, RECEIVER, ContractErrorCode.INVITE_WITHDRAWN);
        // 거둔 뒤에 3분이 지나도 거둔 초대다
        expire();
        assertAllRejected(contractId, RECEIVER, ContractErrorCode.INVITE_WITHDRAWN);
    }

    @ParameterizedTest
    @EnumSource(PartyRole.class)
    void 수락하면_받은_사람이_당사자가_되고_바로_협상이_시작된다(PartyRole senderRole) {
        long contractId = connectTransaction.sendInvite(SENDER, senderRole, RECEIVER, "가*").contractId();
        connectTransaction.openInvite(contractId, RECEIVER);
        Instant openedAt = inviteTime("opn_dt");
        boolean lender = senderRole == PartyRole.LENDER;

        ConnectedResponse accepted = connectTransaction.acceptInvite(contractId, RECEIVER, DEVICE, IP);

        assertThat(accepted).isEqualTo(new ConnectedResponse(ContractStatus.NEGOTIATING, PartyRole.BORROWER));
        assertThat(contract(contractId)).containsEntry("stts_cd", "NEGOTIATING").containsEntry("ver", 1)
                .containsEntry("crdtr_sn", lender ? SENDER : RECEIVER)
                .containsEntry("dbtr_sn", lender ? RECEIVER : SENDER).containsEntry("end_rsn_cd", null);
        assertThat(link()).containsEntry("stts_cd", "CONFIRMED").containsEntry("ctpt_sn", RECEIVER)
                .containsEntry("rqstr_sn", SENDER);
        assertThat(jdbc.queryForObject("select cfmtn_dt = (select end_dt from tb_rmte_sign_dmnd_t)"
                + " from tb_ctpt_lnkg_t", Boolean.class)).isTrue();
        assertThat(invite()).containsEntry("stts_cd", "ACCEPTED");
        assertThat(inviteTime("opn_dt")).isEqualTo(openedAt);
        assertThat(inviteTime("end_dt")).isNotNull();
        assertThat(jdbc.queryForMap("select * from tb_ctpt_idnty_l")).containsEntry("mbr_sn", RECEIVER)
                .containsEntry("rspns_cd", "YES").containsEntry("istr_id", DEVICE)
                .containsEntry("ip_addr", IP);
        assertThat(jdbc.queryForMap("select * from tb_ctrt_stts_hstry_l where aftr_stts_cd = 'NEGOTIATING'"))
                .containsEntry("bfr_stts_cd", "WAITING_PEER").containsEntry("actr_sn", RECEIVER);
        assertThat(lastSignal()).isEqualTo("{\"type\":\"CONNECT_CONFIRMED\",\"contractId\":" + contractId
                + ",\"version\":1,\"targetUserIds\":[" + SENDER + "," + RECEIVER + "],\"lenderUserId\":" + (lender ? SENDER : RECEIVER)
                + ",\"borrowerUserId\":" + (lender ? RECEIVER : SENDER) + ",\"inPerson\":null,"
                + "\"actorNameMasked\":null}");

        // 이미 답한 초대
        assertAllRejected(contractId, RECEIVER, CommonErrorCode.INVALID_STATE);
    }

    @Test
    void 열지_않은_초대는_수락할_수_없다() {
        long contractId = connectTransaction.sendInvite(SENDER, PartyRole.LENDER, RECEIVER, "가*").contractId();

        assertError(() -> connectTransaction.acceptInvite(contractId, RECEIVER, DEVICE, IP),
                CommonErrorCode.INVALID_STATE);

        assertUntouched(contractId, "SENT");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void 거절하면_계약이_끝나고_받은_사람은_당사자가_되지_않는다(boolean opened) {
        long contractId = connectTransaction.sendInvite(SENDER, PartyRole.BORROWER, RECEIVER, "가*").contractId();
        if (opened) {
            connectTransaction.openInvite(contractId, RECEIVER);
        }

        assertThat(connectTransaction.declineInvite(contractId, RECEIVER, DEVICE, IP).status())
                .isEqualTo(ContractStatus.CANCELLED);

        assertThat(contract(contractId)).containsEntry("stts_cd", "CANCELLED").containsEntry("ver", 1)
                .containsEntry("end_rsn_cd", "INVITE_DECLINED").containsEntry("crdtr_sn", null)
                .containsEntry("dbtr_sn", SENDER);
        assertThat(contract(contractId).get("rtrcn_dt")).isNotNull();
        assertThat(link()).containsEntry("stts_cd", "REJECTED").containsEntry("ctpt_sn", null);
        assertThat(invite()).containsEntry("stts_cd", "DECLINED");
        // 열어 본 초대는 끝난 뒤에도 연 시각이 남는다
        assertThat(inviteTime("opn_dt") != null).isEqualTo(opened);
        assertThat(inviteTime("end_dt")).isNotNull();
        assertThat(jdbc.queryForMap("select * from tb_ctpt_idnty_l")).containsEntry("mbr_sn", RECEIVER)
                .containsEntry("rspns_cd", "NO").containsEntry("istr_id", DEVICE)
                .containsEntry("ip_addr", IP);
        assertThat(jdbc.queryForMap("select * from tb_ctrt_stts_hstry_l where aftr_stts_cd = 'CANCELLED'"))
                .containsEntry("bfr_stts_cd", "WAITING_PEER").containsEntry("actr_sn", RECEIVER);
        assertThat(lastSignal()).isEqualTo("{\"type\":\"CONNECT_REJECTED\",\"contractId\":" + contractId
                + ",\"version\":1,\"targetUserIds\":[" + SENDER + "],\"lenderUserId\":null,\"borrowerUserId\":" + SENDER
                + ",\"inPerson\":null,\"actorNameMasked\":null}");
        assertAllRejected(contractId, RECEIVER, CommonErrorCode.INVALID_STATE);
    }

    @Test
    void 수락과_거절이_겹치면_먼저_온_것만_된다() {
        long contractId = connectTransaction.sendInvite(SENDER, PartyRole.LENDER, RECEIVER, "가*").contractId();
        connectTransaction.openInvite(contractId, RECEIVER);

        assertWaitsThenRejected(() -> connectTransaction.declineInvite(contractId, RECEIVER, DEVICE, IP),
                () -> connectTransaction.acceptInvite(contractId, RECEIVER, DEVICE, IP), CommonErrorCode.INVALID_STATE);

        assertThat(contract(contractId)).containsEntry("stts_cd", "CANCELLED").containsEntry("crdtr_sn", SENDER)
                .containsEntry("dbtr_sn", null);
        assertThat(count("tb_ctpt_idnty_l")).isEqualTo(1);
    }

    @Test
    void 두_기기에서_함께_수락해도_한_번만_된다() {
        long contractId = connectTransaction.sendInvite(SENDER, PartyRole.LENDER, RECEIVER, "가*").contractId();
        connectTransaction.openInvite(contractId, RECEIVER);

        assertWaitsThenRejected(() -> connectTransaction.acceptInvite(contractId, RECEIVER, DEVICE, IP),
                () -> connectTransaction.acceptInvite(contractId, RECEIVER, "device-3", IP),
                CommonErrorCode.INVALID_STATE);

        assertThat(contract(contractId)).containsEntry("stts_cd", "NEGOTIATING").containsEntry("ver", 1);
        assertThat(jdbc.queryForMap("select * from tb_ctpt_idnty_l")).containsEntry("istr_id", DEVICE);
    }

    @Test
    void 기록을_남기다_실패하면_수락이_모두_되돌려진다() {
        long contractId = connectTransaction.sendInvite(SENDER, PartyRole.LENDER, RECEIVER, "가*").contractId();
        connectTransaction.openInvite(contractId, RECEIVER);

        // 컬럼 길이(64자)를 넘겨 답한 기록의 저장이 실패하게 한다
        assertThatThrownBy(() -> connectTransaction.acceptInvite(contractId, RECEIVER, "d".repeat(65), IP))
                .isInstanceOf(DataIntegrityViolationException.class);

        assertUntouched(contractId, "OPENED");
    }

    @Test
    void IP가_넘어오지_않아도_답을_받고_IP만_비운다() {
        long contractId = connectTransaction.sendInvite(SENDER, PartyRole.LENDER, RECEIVER, "가*").contractId();

        connectTransaction.declineInvite(contractId, RECEIVER, DEVICE, null);

        assertThat(jdbc.queryForMap("select * from tb_ctpt_idnty_l")).containsEntry("rspns_cd", "NO")
                .containsEntry("istr_id", DEVICE).containsEntry("ip_addr", null);
    }

    @ParameterizedTest
    @CsvSource({"LENDER,true", "LENDER,false", "BORROWER,true", "BORROWER,false"})
    void 보낸_사람은_수락하기_전이면_열어_본_초대도_거둘_수_있다(PartyRole senderRole, boolean opened) {
        long contractId = connectTransaction.sendInvite(SENDER, senderRole, RECEIVER, "가*").contractId();
        if (opened) {
            connectTransaction.openInvite(contractId, RECEIVER);
        }
        boolean lender = senderRole == PartyRole.LENDER;

        assertThat(connectTransaction.cancel(contractId, SENDER, 0))
                .isEqualTo(new CancelConnectResponse(ContractStatus.CANCELLED, EndReason.INVITE_WITHDRAWN));

        // 받은 사람은 당사자가 되지 않는다
        assertThat(contract(contractId)).containsEntry("stts_cd", "CANCELLED").containsEntry("ver", 1)
                .containsEntry("end_rsn_cd", "INVITE_WITHDRAWN")
                .containsEntry("crdtr_sn", lender ? SENDER : null).containsEntry("dbtr_sn", lender ? null : SENDER);
        assertThat(contract(contractId).get("rtrcn_dt")).isNotNull();
        assertThat(link()).containsEntry("stts_cd", "CANCELLED").containsEntry("ctpt_sn", null);
        assertThat(invite()).containsEntry("stts_cd", "WITHDRAWN");
        assertThat(inviteTime("opn_dt") != null).isEqualTo(opened);
        assertThat(inviteTime("end_dt")).isNotNull();
        assertThat(count("tb_ctpt_idnty_l")).isZero();
        assertThat(jdbc.queryForMap("select * from tb_ctrt_stts_hstry_l where aftr_stts_cd = 'CANCELLED'"))
                .containsEntry("bfr_stts_cd", "WAITING_PEER").containsEntry("actr_sn", SENDER);
        assertThat(lastSignal()).isEqualTo("{\"type\":\"CONNECT_CANCELLED\",\"contractId\":" + contractId
                + ",\"version\":1,\"targetUserIds\":[" + RECEIVER + "],\"lenderUserId\":" + (lender ? SENDER : RECEIVER)
                + ",\"borrowerUserId\":" + (lender ? RECEIVER : SENDER) + ",\"inPerson\":null,\"actorNameMasked\":null}");
        assertAllRejected(contractId, RECEIVER, ContractErrorCode.INVITE_WITHDRAWN);
        assertError(() -> connectTransaction.cancel(contractId, SENDER, 1), CommonErrorCode.INVALID_STATE);
    }

    @Test
    void 수락했거나_거절한_초대는_거둘_수_없다() {
        long accepted = connectTransaction.sendInvite(SENDER, PartyRole.LENDER, RECEIVER, "가*").contractId();
        connectTransaction.openInvite(accepted, RECEIVER);
        connectTransaction.acceptInvite(accepted, RECEIVER, DEVICE, IP);
        long declined = connectTransaction.sendInvite(SENDER, PartyRole.LENDER, RECEIVER, "가*").contractId();
        connectTransaction.declineInvite(declined, RECEIVER, DEVICE, IP);

        assertError(() -> connectTransaction.cancel(accepted, SENDER, 1), CommonErrorCode.INVALID_STATE);
        assertError(() -> connectTransaction.cancel(declined, SENDER, 1), CommonErrorCode.INVALID_STATE);

        assertThat(contract(accepted)).containsEntry("stts_cd", "NEGOTIATING");
        assertThat(contract(declined)).containsEntry("end_rsn_cd", "INVITE_DECLINED");
    }

    @Test
    void 삼_분이_지나_답할_수_없는_초대도_보낸_사람은_거둘_수_있다() {
        long contractId = connectTransaction.sendInvite(SENDER, PartyRole.LENDER, RECEIVER, "가*").contractId();
        expire();

        assertThat(connectTransaction.cancel(contractId, SENDER, 0).endReason()).isEqualTo(EndReason.INVITE_WITHDRAWN);
        assertThat(invite()).containsEntry("stts_cd", "WITHDRAWN");
    }

    @Test
    void 받은_사람은_초대를_거둘_수_없고_보낸_사람도_version이_다르면_못_거둔다() {
        long contractId = connectTransaction.sendInvite(SENDER, PartyRole.LENDER, RECEIVER, "가*").contractId();

        assertError(() -> connectTransaction.cancel(contractId, RECEIVER, 0), CommonErrorCode.NOT_PARTY);
        assertError(() -> connectTransaction.cancel(contractId, SENDER, 1), ContractErrorCode.VERSION_CONFLICT);

        assertUntouched(contractId, "SENT");
    }

    @Test
    void 수락하는_중에_거두면_기다렸다가_거절한다() {
        long contractId = connectTransaction.sendInvite(SENDER, PartyRole.LENDER, RECEIVER, "가*").contractId();
        connectTransaction.openInvite(contractId, RECEIVER);

        assertWaitsThenRejected(() -> connectTransaction.acceptInvite(contractId, RECEIVER, DEVICE, IP),
                () -> connectTransaction.cancel(contractId, SENDER, 0), CommonErrorCode.INVALID_STATE);

        assertThat(contract(contractId)).containsEntry("stts_cd", "NEGOTIATING");
        assertThat(invite()).containsEntry("stts_cd", "ACCEPTED");
    }

    @Test
    void 거두는_중에_열거나_수락하거나_거절하면_기다렸다가_거둔_초대로_답한다() {
        long contractId = connectTransaction.sendInvite(SENDER, PartyRole.LENDER, RECEIVER, "가*").contractId();
        connectTransaction.openInvite(contractId, RECEIVER);

        List<Supplier<Object>> late = List.of(
                () -> connectTransaction.openInvite(contractId, RECEIVER),
                () -> connectTransaction.acceptInvite(contractId, RECEIVER, DEVICE, IP),
                () -> connectTransaction.declineInvite(contractId, RECEIVER, DEVICE, IP));
        List<CompletableFuture<Object>> waiting = transaction.execute(status -> {
            connectTransaction.cancel(contractId, SENDER, 0);
            List<CompletableFuture<Object>> started = late.stream().map(CompletableFuture::supplyAsync).toList();
            started.forEach(call -> assertThat(call).failsWithin(Duration.ofMillis(500))
                    .withThrowableOfType(TimeoutException.class));
            return started;
        });

        waiting.forEach(call -> assertFailedWith(call, ContractErrorCode.INVITE_WITHDRAWN));
        assertThat(contract(contractId)).containsEntry("stts_cd", "CANCELLED")
                .containsEntry("end_rsn_cd", "INVITE_WITHDRAWN").containsEntry("ver", 1);
        assertThat(count("tb_ctpt_idnty_l")).isZero();
    }

    /** 먼저 온 요청이 커밋하기 전에 다음 요청이 온다 */
    private void assertWaitsThenRejected(Runnable first, Supplier<Object> second, ErrorCode code) {
        CompletableFuture<Object> waiting = transaction.execute(status -> {
            first.run();
            CompletableFuture<Object> started = CompletableFuture.supplyAsync(second);
            assertThat(started).failsWithin(Duration.ofMillis(500)).withThrowableOfType(TimeoutException.class);
            return started;
        });
        assertFailedWith(waiting, code);
    }

    private static void assertFailedWith(CompletableFuture<Object> call, ErrorCode code) {
        assertThat(call).failsWithin(10, TimeUnit.SECONDS).withThrowableOfType(ExecutionException.class)
                .havingCause().isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(code));
    }
    /** 조회의 앞부분과 뒷부분, 수락, 거절이 같은 기준으로 거절한다 */
    private void assertAllRejected(long contractId, long userId, ErrorCode code) {
        assertError(() -> connectTransaction.findInviteSender(contractId, userId), code);
        assertError(() -> connectTransaction.openInvite(contractId, userId), code);
        assertError(() -> connectTransaction.acceptInvite(contractId, userId, DEVICE, IP), code);
        assertError(() -> connectTransaction.declineInvite(contractId, userId, DEVICE, IP), code);
    }

    private void assertUntouched(long contractId, String inviteStatus) {
        assertThat(contract(contractId)).containsEntry("stts_cd", "WAITING_PEER").containsEntry("ver", 0);
        assertThat(link()).containsEntry("stts_cd", "OPEN").containsEntry("ctpt_sn", null);
        assertThat(invite()).containsEntry("stts_cd", inviteStatus).containsEntry("end_dt", null);
        assertThat(count("tb_ctpt_idnty_l")).isZero();
        assertThat(count("tb_otbx_evt_t")).isEqualTo(1);
    }

    private String lastSignal() {
        return jdbc.queryForObject("select telgm_cn from tb_otbx_evt_t order by sn desc limit 1", String.class);
    }

    private static void assertError(ThrowingCallable call, ErrorCode code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(code));
    }

    /** 3분을 기다리는 대신 만료 시각을 앞당긴다 */
    private void expire() {
        jdbc.update("update tb_rmte_sign_dmnd_t set expry_dt = date_sub(utc_timestamp(3), interval 1 second)");
    }

    /** 만료 작업이 아직 없어 초대 행만 끝난 상태로 바꾼다 */
    private void end(String status) {
        jdbc.update("update tb_rmte_sign_dmnd_t set stts_cd = ?, end_dt = utc_timestamp(3)", status);
    }

    private Map<String, Object> contract(long contractId) {
        return jdbc.queryForMap("select * from tb_ctrt_m where sn = ?", contractId);
    }

    private Map<String, Object> link() {
        return jdbc.queryForMap("select * from tb_ctpt_lnkg_t where mth_cd = 'INVITE'");
    }

    private Map<String, Object> invite() {
        return jdbc.queryForMap("select * from tb_rmte_sign_dmnd_t");
    }

    private Instant inviteTime(String column) {
        String at = jdbc.queryForObject("select date_format(" + column + ", '%Y-%m-%dT%H:%i:%s.%fZ')"
                + " from tb_rmte_sign_dmnd_t", String.class);
        return at == null ? null : Instant.parse(at);
    }

    private long count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Long.class);
    }
}
