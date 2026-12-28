package com.br.contract.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.br.common.error.BusinessException;
import com.br.common.error.CommonErrorCode;
import com.br.common.error.ErrorCode;
import com.br.common.event.EventPublisher;
import com.br.contract.TestcontainersConfiguration;
import com.br.contract.client.UserClient;
import com.br.contract.dto.JoinResponse;
import com.br.contract.entity.ContractStatus;
import com.br.contract.entity.PartyRole;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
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
                "tb_rmte_sign_dmnd_t", "tb_ctpt_lnkg_t"}) {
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

        assertRejected(contractId, userId, ContractErrorCode.NOT_INVITEE);
        expire();
        assertRejected(contractId, userId, ContractErrorCode.NOT_INVITEE);
        end("WITHDRAWN");
        assertRejected(contractId, userId, ContractErrorCode.NOT_INVITEE);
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

        assertRejected(qrContractId, RECEIVER, ContractErrorCode.NOT_INVITEE);
        assertRejected(999_999L, RECEIVER, ContractErrorCode.CONTRACT_NOT_FOUND);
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

        assertRejected(contractId, RECEIVER, ContractErrorCode.INVITE_EXPIRED);
        assertThat(invite()).containsEntry("stts_cd", opened ? "OPENED" : "SENT");
    }

    @Test
    void 끝난_초대는_끝난_이유에_맞는_오류로_답한다() {
        long contractId = connectTransaction.sendInvite(SENDER, PartyRole.LENDER, RECEIVER, "가*").contractId();

        end("DECLINED");
        assertRejected(contractId, RECEIVER, CommonErrorCode.INVALID_STATE);
        end("EXPIRED");
        assertRejected(contractId, RECEIVER, ContractErrorCode.INVITE_EXPIRED);
        end("WITHDRAWN");
        assertRejected(contractId, RECEIVER, ContractErrorCode.INVITE_WITHDRAWN);
        // 거둔 뒤에 3분이 지나도 거둔 초대다
        expire();
        assertRejected(contractId, RECEIVER, ContractErrorCode.INVITE_WITHDRAWN);
    }

    @Test
    void 계약을_잠그고_거두는_중에_열면_기다렸다가_거둔_초대로_답한다() {
        long contractId = connectTransaction.sendInvite(SENDER, PartyRole.LENDER, RECEIVER, "가*").contractId();

        // TODO(3.3.2.2): 거두기가 생기면 cancel을 부르게 바꾼다
        CompletableFuture<Object> waiting = transaction.execute(status -> {
            jdbc.queryForMap("select sn from tb_ctrt_m where sn = ? for update", contractId);
            CompletableFuture<Object> started =
                    CompletableFuture.supplyAsync(() -> connectTransaction.openInvite(contractId, RECEIVER));
            assertThat(started).failsWithin(Duration.ofMillis(500)).withThrowableOfType(TimeoutException.class);
            end("WITHDRAWN");
            return started;
        });

        assertThat(waiting).failsWithin(10, TimeUnit.SECONDS).withThrowableOfType(ExecutionException.class)
                .havingCause().isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ContractErrorCode.INVITE_WITHDRAWN));
        assertThat(invite()).containsEntry("stts_cd", "WITHDRAWN").containsEntry("opn_dt", null);
    }

    /** 조회의 앞부분과 뒷부분이 같은 기준으로 거절한다 */
    private void assertRejected(long contractId, long userId, ErrorCode code) {
        assertError(() -> connectTransaction.findInviteSender(contractId, userId), code);
        assertError(() -> connectTransaction.openInvite(contractId, userId), code);
    }

    private static void assertError(ThrowingCallable call, ErrorCode code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(code));
    }

    /** 3분을 기다리는 대신 만료 시각을 앞당긴다 */
    private void expire() {
        jdbc.update("update tb_rmte_sign_dmnd_t set expry_dt = date_sub(utc_timestamp(3), interval 1 second)");
    }

    /** 답하거나 거두는 기능이 아직 없어 초대 행만 끝난 상태로 바꾼다 */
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
