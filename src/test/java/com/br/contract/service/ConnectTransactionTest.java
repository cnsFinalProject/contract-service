package com.br.contract.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doThrow;

import com.br.common.error.BusinessException;
import com.br.common.error.CommonErrorCode;
import com.br.common.error.ErrorCode;
import com.br.common.event.EventPublisher;
import com.br.contract.TestcontainersConfiguration;
import com.br.contract.client.UserClient;
import com.br.contract.dto.CancelConnectResponse;
import com.br.contract.dto.JoinResponse;
import com.br.contract.dto.QrTokenResponse;
import com.br.contract.dto.UserSummaryResponse;
import com.br.contract.entity.ContractStatus;
import com.br.contract.entity.EndReason;
import com.br.contract.repository.ContractRepository;
import com.br.contract.repository.QrIssueRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.function.Function;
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
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 여러 테이블을 함께 저장하고 잠그는 코드라 실제 MariaDB로 본다. 메서드마다 실제로 커밋하고 끝나면 지운다. */
@DataJpaTest
@ExtendWith(OutputCaptureExtension.class)
@Import({TestcontainersConfiguration.class, ConnectTransaction.class, ConnectService.class,
        EventPublisher.class, JacksonAutoConfiguration.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class ConnectTransactionTest {

    private static final long LENDER = 1L;
    private static final long BORROWER = 2L;
    private static final long STRANGER = 3L;

    @Autowired
    private ConnectTransaction connectTransaction;

    @Autowired
    private ConnectService connectService;

    @MockitoBean
    private UserClient userClient;

    @Autowired
    private ContractRepository contractRepository;

    @MockitoSpyBean
    private QrIssueRepository qrIssueRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TransactionTemplate transaction;

    @AfterEach
    void 만든_행을_지운다() {
        jdbc.update("delete from tb_otbx_evt_t");
        jdbc.update("delete from tb_ctrt_stts_hstry_l");
        jdbc.update("delete from tb_ctrt_m");
        jdbc.update("delete from tb_qrcd_issu_l");
        jdbc.update("delete from tb_ctpt_lnkg_t");
    }

    @Test
    void QR을_띄우면_계약과_첫_이력과_QR이_함께_남는다(CapturedOutput output) {
        JoinResponse joined = connectTransaction.openByQr(LENDER);

        assertThat(joined.status()).isEqualTo(ContractStatus.WAITING_PEER);
        assertThat(jdbc.queryForMap("select * from tb_ctrt_stts_hstry_l where ctrt_sn = ?", joined.contractId()))
                .containsEntry("bfr_stts_cd", null)
                .containsEntry("aftr_stts_cd", "WAITING_PEER")
                .containsEntry("actr_sn", LENDER);
        assertThat(joined.token()).hasSize(43);
        assertThat(qrs(joined.contractId())).singleElement().satisfies(qr -> assertThat(qr)
                .containsEntry("tkn_hash", QrTokens.hash(joined.token()))
                .containsEntry("stts_cd", "ISSUED")
                .containsEntry("rqstr_sn", LENDER)
                .hasEntrySatisfying("tkn_hash", hash -> assertThat(hash.toString()).matches("[0-9a-f]{64}")));
        assertThat(jdbc.queryForObject("select date_format(expry_dt, '%Y-%m-%dT%H:%i:%s.%fZ') from tb_qrcd_issu_l",
                String.class)).satisfies(at -> assertThat(Instant.parse(at)).isEqualTo(joined.tokenExpiresAt()));
        assertThat(output).contains("contractId=" + joined.contractId()).doesNotContain(joined.token());
        assertThat(Duration.between(joined.tokenExpiresAt(), joined.expiresAt()))
                .isBetween(Duration.ofSeconds(149), Duration.ofSeconds(150));
    }

    @Test
    void QR을_저장하지_못하면_계약도_남지_않는다() {
        doThrow(new IllegalStateException("저장 실패")).when(qrIssueRepository).save(any());

        assertThatThrownBy(() -> connectTransaction.openByQr(LENDER)).isInstanceOf(IllegalStateException.class);

        assertThat(count("tb_ctrt_m")).isZero();
        assertThat(count("tb_ctpt_lnkg_t")).isZero();
        assertThat(count("tb_ctrt_stts_hstry_l")).isZero();
    }

    @Test
    void 갱신하면_옛_QR은_버리고_연결_만료_시각과_version은_그대로다() {
        JoinResponse joined = connectTransaction.openByQr(LENDER);

        QrTokenResponse refreshed = connectTransaction.refreshQr(joined.contractId(), LENDER);

        assertThat(refreshed.token()).isNotEqualTo(joined.token());
        assertThat(refreshed.expiresAt()).isEqualTo(joined.expiresAt());
        assertThat(qrs(joined.contractId())).extracting(qr -> qr.get("tkn_hash"), qr -> qr.get("stts_cd"))
                .containsExactly(
                        tuple(QrTokens.hash(joined.token()), "EXPIRED"),
                        tuple(QrTokens.hash(refreshed.token()), "ISSUED"));
        assertThat(contract(joined.contractId())).containsEntry("ver", 0);
    }

    @Test
    void 마지막_QR은_연결_만료_시각을_넘지_않는다() {
        long contractId = connectTransaction.openByQr(LENDER).contractId();
        openedAgo(contractId, Duration.ofSeconds(170));

        QrTokenResponse last = connectTransaction.refreshQr(contractId, LENDER);

        assertThat(last.tokenExpiresAt()).isEqualTo(last.expiresAt()).isAfter(Instant.now());
    }

    @Test
    void 삼_분이_지나면_새_QR을_주지_않고_옛_QR도_그대로_둔다() {
        long contractId = connectTransaction.openByQr(LENDER).contractId();
        openedAgo(contractId, Duration.ofMinutes(3));

        assertError(() -> connectTransaction.refreshQr(contractId, LENDER), ContractErrorCode.JOIN_EXPIRED);

        assertThat(qrs(contractId)).hasSize(1);
    }

    @Test
    void 초대로_연_연결에는_QR을_주지_않는다() {
        long contractId = connectTransaction.openByQr(LENDER).contractId();
        jdbc.update("update tb_ctpt_lnkg_t set mth_cd = 'INVITE'");

        assertError(() -> connectTransaction.refreshQr(contractId, LENDER), CommonErrorCode.INVALID_STATE);

        assertThat(qrs(contractId)).hasSize(1);
    }

    @Test
    void 당사자가_아니면_끝난_계약이어도_상태를_알려_주지_않는다() {
        long contractId = connectTransaction.openByQr(LENDER).contractId();
        jdbc.update("update tb_ctrt_m set stts_cd = 'CANCELLED', end_rsn_cd = 'CONNECT_CANCELLED', rtrcn_dt = now(3)");

        assertError(() -> connectTransaction.refreshQr(contractId, 3L), CommonErrorCode.NOT_PARTY);
    }

    @Test
    void 당사자가_아니거나_없는_계약이면_갱신할_수_없다() {
        long contractId = connectTransaction.openByQr(LENDER).contractId();

        assertError(() -> connectTransaction.refreshQr(contractId, 3L), CommonErrorCode.NOT_PARTY);
        assertError(() -> connectTransaction.refreshQr(contractId + 1000, LENDER),
                ContractErrorCode.CONTRACT_NOT_FOUND);
    }

    @Test
    void 상대가_찍는_중에_갱신하면_기다렸다가_거절하고_새_QR을_만들지_않는다() {
        long contractId = connectTransaction.openByQr(LENDER).contractId();

        CompletableFuture<QrTokenResponse> refresh = transaction.execute(status -> {
            contractRepository.join(contractId, BORROWER, "MBR:2");
            CompletableFuture<QrTokenResponse> started =
                    CompletableFuture.supplyAsync(() -> connectTransaction.refreshQr(contractId, LENDER));
            // 아직 커밋하지 않았으므로 갱신은 끝나지 못한다
            assertThat(started).failsWithin(Duration.ofMillis(500))
                    .withThrowableOfType(TimeoutException.class);
            return started;
        });

        assertThat(refresh).failsWithin(10, TimeUnit.SECONDS)
                .withThrowableOfType(ExecutionException.class)
                .havingCause().isInstanceOfSatisfying(BusinessException.class, e -> {
                    assertThat(e.getErrorCode()).isEqualTo(CommonErrorCode.INVALID_STATE);
                    assertThat(e.getDetails()).containsEntry("status", ContractStatus.PEER_JOINED);
                });
        assertThat(qrs(contractId)).hasSize(1);
    }

    @Test
    void 상대가_찍으면_계약과_연결과_QR이_함께_바뀌고_띄운_사람에게_신호가_간다() {
        JoinResponse joined = connectTransaction.openByQr(LENDER);
        long contractId = joined.contractId();

        Instant joinedAt = scan(joined, BORROWER);

        assertThat(contract(contractId))
                .containsEntry("stts_cd", "PEER_JOINED").containsEntry("dbtr_sn", BORROWER).containsEntry("ver", 1);
        assertThat(jdbc.queryForMap("select * from tb_ctpt_lnkg_t where sn = ?",
                contract(contractId).get("ctpt_lnkg_sn")))
                .containsEntry("stts_cd", "PAIRED").containsEntry("ctpt_sn", BORROWER);
        assertThat(qrs(contractId)).singleElement().satisfies(qr -> assertThat(qr).containsEntry("stts_cd", "SCANNED"));
        assertThat(jdbc.queryForList("select date_format(crt_dt, '%Y-%m-%dT%H:%i:%s.%fZ') from tb_ctrt_stts_hstry_l"
                + " where ctrt_sn = ? and bfr_stts_cd = 'WAITING_PEER' and aftr_stts_cd = 'PEER_JOINED' and actr_sn = ?",
                String.class, contractId, BORROWER)).singleElement()
                .satisfies(at -> assertThat(Instant.parse(at)).isEqualTo(joinedAt));
        assertThat(jdbc.queryForMap("select * from tb_otbx_evt_t"))
                .containsEntry("evt_type_cd", "signal").containsEntry("aggr_sn", contractId)
                .containsEntry("telgm_cn", "{\"type\":\"CONNECT_JOINED\",\"contractId\":" + contractId
                        + ",\"version\":1,\"targetUserIds\":[" + LENDER + "],\"lenderUserId\":" + LENDER
                        + ",\"borrowerUserId\":" + BORROWER + ","
                        + "\"inPerson\":null,\"actorNameMasked\":null}");
    }

    @Test
    void 같은_사람이_다시_찍으면_처음_시각을_주고_아무것도_더하지_않는다() {
        JoinResponse joined = connectTransaction.openByQr(LENDER);
        Instant first = scan(joined, BORROWER);
        // 다시 찍을 때는 QR의 30초가 지났을 수 있다
        jdbc.update("update tb_qrcd_issu_l set expry_dt = date_sub(utc_timestamp(3), interval 1 second)");

        assertThat(scan(joined, BORROWER)).isEqualTo(first);

        assertThat(contract(joined.contractId())).containsEntry("ver", 1);
        assertThat(count("tb_ctrt_stts_hstry_l")).isEqualTo(2);
        assertThat(count("tb_otbx_evt_t")).isEqualTo(1);
    }

    @Test
    void 이미_찍힌_QR은_남이_찍거나_확인으로_넘어간_뒤면_쓸_수_없다() {
        JoinResponse joined = connectTransaction.openByQr(LENDER);
        scan(joined, BORROWER);

        assertScanRejected(joined, STRANGER, ContractErrorCode.JOIN_ALREADY_USED);

        jdbc.update("update tb_ctrt_m set stts_cd = 'PEER_CONFIRMED'");
        assertScanRejected(joined, BORROWER, ContractErrorCode.JOIN_ALREADY_USED);
    }

    @Test
    void 내가_띄운_QR은_찍을_수_없다() {
        JoinResponse joined = connectTransaction.openByQr(LENDER);
        assertScanRejected(joined, LENDER, ContractErrorCode.SELF_SCAN);

        // 이미 찍혔거나 시간이 지났어도 내 QR이라는 답이 먼저다
        scan(joined, BORROWER);
        assertScanRejected(joined, LENDER, ContractErrorCode.SELF_SCAN);
        JoinResponse expired = connectTransaction.openByQr(LENDER);
        jdbc.update("update tb_qrcd_issu_l set expry_dt = date_sub(utc_timestamp(3), interval 1 second)"
                + " where tkn_hash = ?", QrTokens.hash(expired.token()));
        assertScanRejected(expired, LENDER, ContractErrorCode.SELF_SCAN);
    }

    @Test
    void user를_기다리는_동안_트랜잭션을_잡지_않고_QR과_개인정보를_로그에_남기지_않는다(CapturedOutput output) {
        JoinResponse joined = connectTransaction.openByQr(LENDER);
        List<Boolean> inTransaction = new ArrayList<>();
        given(userClient.getSummary(LENDER)).willAnswer(call -> {
            inTransaction.add(TransactionSynchronizationManager.isActualTransactionActive());
            return new UserSummaryResponse("가짜이름", LocalDate.of(1999, 3, 5), "010-****-5678", "fake01");
        });

        connectService.scan(joined.token(), BORROWER);

        assertThat(inTransaction).containsExactly(false);
        assertThat(output).contains("to=PEER_JOINED")
                .doesNotContain(joined.token(), "가짜이름", "1999.03", "1999-03", "5678");
    }

    @Test
    void 모르는_QR이면_시간이_지난_QR로_답한다() {
        assertError(() -> connectTransaction.findContractToScan("unknown", BORROWER), ContractErrorCode.JOIN_EXPIRED);
    }

    @Test
    void 새_QR로_바뀐_옛_QR은_찍을_수_없다() {
        JoinResponse joined = connectTransaction.openByQr(LENDER);
        connectTransaction.refreshQr(joined.contractId(), LENDER);

        assertScanRejected(joined, BORROWER, ContractErrorCode.JOIN_EXPIRED);
    }

    @Test
    void 삼십_초가_지난_QR은_찍을_수_없다() {
        JoinResponse joined = connectTransaction.openByQr(LENDER);
        jdbc.update("update tb_qrcd_issu_l set expry_dt = utc_timestamp(3)");

        assertScanRejected(joined, BORROWER, ContractErrorCode.JOIN_EXPIRED);
    }

    @Test
    void 띄운_사람이_취소한_연결의_QR은_찍을_수_없다() {
        JoinResponse joined = connectTransaction.openByQr(LENDER);
        jdbc.update("update tb_ctrt_m set stts_cd = 'CANCELLED', end_rsn_cd = 'CONNECT_CANCELLED', rtrcn_dt = now(3)");

        assertScanRejected(joined, BORROWER, ContractErrorCode.JOIN_EXPIRED);
    }

    @Test
    void 연결이_계약과_어긋나_있으면_찍기를_모두_되돌린다() {
        JoinResponse joined = connectTransaction.openByQr(LENDER);
        jdbc.update("update tb_ctpt_lnkg_t set stts_cd = 'CANCELLED'");

        assertThatThrownBy(() -> scan(joined, BORROWER)).isInstanceOf(IllegalStateException.class);

        assertThat(contract(joined.contractId())).containsEntry("stts_cd", "WAITING_PEER").containsEntry("ver", 0);
        assertThat(qrs(joined.contractId())).extracting(qr -> qr.get("stts_cd")).containsExactly("ISSUED");
        assertThat(count("tb_otbx_evt_t")).isZero();
    }

    @Test
    void 먼저_찍은_사람이_저장하는_중이면_기다렸다가_거절한다() {
        assertWaitsThenRejected(joined -> scan(joined, STRANGER), joined -> scan(joined, BORROWER),
                ContractErrorCode.JOIN_ALREADY_USED);
    }

    @Test
    void QR을_갱신하는_중이면_기다렸다가_거절한다() {
        assertWaitsThenRejected(joined -> connectTransaction.refreshQr(joined.contractId(), LENDER),
                joined -> scan(joined, BORROWER), ContractErrorCode.JOIN_EXPIRED);
    }

    @ParameterizedTest
    @CsvSource({"PEER_JOINED, 1, 2", "PEER_JOINED, 2, 1", "PEER_CONFIRMED, 1, 2", "PEER_CONFIRMED, 2, 1"})
    void 상대가_찍은_뒤에는_두_사람_모두_끊을_수_있고_상대에게_신호가_간다(String from, long userId, long peerId) {
        JoinResponse joined = connectTransaction.openByQr(LENDER);
        long contractId = joined.contractId();
        scan(joined, BORROWER);
        jdbc.update("update tb_ctrt_m set stts_cd = ?", from);
        jdbc.update("delete from tb_otbx_evt_t");

        assertThat(connectTransaction.cancel(contractId, userId, 1))
                .isEqualTo(new CancelConnectResponse(ContractStatus.CANCELLED, EndReason.CONNECT_CANCELLED));

        assertCancelled(contractId, from, userId, 2);
        assertThat(jdbc.queryForMap("select * from tb_otbx_evt_t"))
                .containsEntry("evt_type_cd", "signal").containsEntry("aggr_sn", contractId)
                .containsEntry("telgm_cn", "{\"type\":\"CONNECT_CANCELLED\",\"contractId\":" + contractId
                        + ",\"version\":2,\"targetUserIds\":[" + peerId + "],\"lenderUserId\":" + LENDER
                        + ",\"borrowerUserId\":" + BORROWER + ",\"inPerson\":null,"
                        + "\"actorNameMasked\":null}");
    }

    @ParameterizedTest
    @ValueSource(longs = {0, 200})
    void 상대가_찍기_전이면_삼_분이_지나도_끊을_수_있고_신호는_보내지_않는다(long openedSecondsAgo) {
        long contractId = connectTransaction.openByQr(LENDER).contractId();
        openedAgo(contractId, Duration.ofSeconds(openedSecondsAgo));

        connectTransaction.cancel(contractId, LENDER, 0);

        assertCancelled(contractId, "WAITING_PEER", LENDER, 1);
        assertThat(count("tb_otbx_evt_t")).isZero();
    }

    @Test
    void 그사이_상대가_찍었으면_끊지_않는다() {
        JoinResponse joined = connectTransaction.openByQr(LENDER);
        scan(joined, BORROWER);

        assertCancelRejected(joined.contractId(), LENDER, 0, ContractErrorCode.VERSION_CONFLICT);
    }

    @ParameterizedTest
    @EnumSource(value = ContractStatus.class, mode = EnumSource.Mode.EXCLUDE,
            names = {"WAITING_PEER", "PEER_JOINED", "PEER_CONFIRMED"})
    void 연결_단계가_아니면_version과_상관없이_끊을_수_없다(ContractStatus status) {
        JoinResponse joined = connectTransaction.openByQr(LENDER);
        scan(joined, BORROWER);
        String endReason = switch (status) {
            case CANCELLED -> "CONNECT_CANCELLED";
            case ENDED -> "QUIT";
            default -> null;
        };
        jdbc.update("update tb_ctrt_m set stts_cd = ?, end_rsn_cd = ?, rtrcn_dt = if(? = 'CANCELLED', now(3), null),"
                        + " cmptn_dt = if(? = 'COMPLETED', now(3), null), doc_no = 'TEST-1', prn_amt = 100000,"
                        + " dudt_ymd = '2027-01-31', rpmt_type_cd = 'LUMP_SUM',"
                        + " dtbn_rfrnc_no = 'TEST-1', dtbn_idem_key = 'TEST-1', dtbn_bgng_dt = now(3)",
                status.name(), endReason, status.name(), status.name());

        assertCancelRejected(joined.contractId(), LENDER, 1, CommonErrorCode.INVALID_STATE);
        assertCancelRejected(joined.contractId(), LENDER, 99, CommonErrorCode.INVALID_STATE);
    }

    @Test
    void 초대로_연_연결은_아직_끊지_않는다() {
        long contractId = connectTransaction.openByQr(LENDER).contractId();
        jdbc.update("update tb_ctpt_lnkg_t set mth_cd = 'INVITE'");

        assertCancelRejected(contractId, LENDER, 0, CommonErrorCode.INVALID_STATE);
    }

    @Test
    void 당사자가_아니거나_없는_계약이면_끊을_수_없다() {
        long contractId = connectTransaction.openByQr(LENDER).contractId();

        assertCancelRejected(contractId, STRANGER, 99, CommonErrorCode.NOT_PARTY);
        jdbc.update("update tb_ctrt_m set stts_cd = 'CANCELLED', end_rsn_cd = 'CONNECT_CANCELLED', rtrcn_dt = now(3)");
        assertCancelRejected(contractId, STRANGER, 0, CommonErrorCode.NOT_PARTY);
        assertError(() -> connectTransaction.cancel(contractId + 1000, LENDER, 0),
                ContractErrorCode.CONTRACT_NOT_FOUND);
    }

    @Test
    void 연결이_계약과_어긋나_있으면_끊기를_모두_되돌린다() {
        long contractId = connectTransaction.openByQr(LENDER).contractId();
        jdbc.update("update tb_ctpt_lnkg_t set stts_cd = 'EXPIRED'");

        assertThatThrownBy(() -> connectTransaction.cancel(contractId, LENDER, 0))
                .isInstanceOf(IllegalStateException.class);

        assertThat(contract(contractId)).containsEntry("stts_cd", "WAITING_PEER").containsEntry("ver", 0);
        assertThat(count("tb_ctrt_stts_hstry_l")).isEqualTo(1);
    }

    @Test
    void 상대가_찍는_중에_끊으면_기다렸다가_거절한다() {
        assertWaitsThenRejected(joined -> scan(joined, BORROWER),
                joined -> connectTransaction.cancel(joined.contractId(), LENDER, 0),
                ContractErrorCode.VERSION_CONFLICT);
    }

    @Test
    void 끊는_중에_찍거나_갱신하거나_다시_끊으면_기다렸다가_거절한다() {
        Consumer<JoinResponse> cancel = joined -> connectTransaction.cancel(joined.contractId(), LENDER, 0);

        assertWaitsThenRejected(cancel, joined -> scan(joined, BORROWER), ContractErrorCode.JOIN_EXPIRED);
        assertWaitsThenRejected(cancel, joined -> connectTransaction.refreshQr(joined.contractId(), LENDER),
                CommonErrorCode.INVALID_STATE);
        assertWaitsThenRejected(cancel, joined -> connectTransaction.cancel(joined.contractId(), LENDER, 0),
                CommonErrorCode.INVALID_STATE);
    }

    private void assertCancelled(long contractId, String from, long userId, int version) {
        assertThat(contract(contractId)).containsEntry("stts_cd", "CANCELLED")
                .containsEntry("end_rsn_cd", "CONNECT_CANCELLED").containsEntry("ver", version);
        assertThat(jdbc.queryForObject("select abs(timestampdiff(second, rtrcn_dt, utc_timestamp(3))) from tb_ctrt_m",
                Long.class)).isLessThan(10);
        assertThat(jdbc.queryForObject("select stts_cd from tb_ctpt_lnkg_t", String.class)).isEqualTo("CANCELLED");
        // 찍힌 QR은 기록으로 두고, 아직 열린 QR만 버린다
        assertThat(qrs(contractId)).extracting(qr -> qr.get("stts_cd"))
                .containsExactly(from.equals("WAITING_PEER") ? "EXPIRED" : "SCANNED");
        assertThat(jdbc.queryForList("select * from tb_ctrt_stts_hstry_l where aftr_stts_cd = 'CANCELLED'"))
                .singleElement().satisfies(history -> assertThat(history)
                        .containsEntry("ctrt_sn", contractId).containsEntry("bfr_stts_cd", from)
                        .containsEntry("actr_type_cd", "USER").containsEntry("actr_sn", userId));
    }

    private void assertCancelRejected(long contractId, long userId, int version, ErrorCode code) {
        var before = contract(contractId);

        assertError(() -> connectTransaction.cancel(contractId, userId, version), code);

        assertThat(contract(contractId)).isEqualTo(before);
    }

    /** 먼저 온 요청이 커밋하기 전에 다음 요청이 온다 */
    private void assertWaitsThenRejected(
            Consumer<JoinResponse> first, Function<JoinResponse, Object> second, ErrorCode code) {
        JoinResponse joined = connectTransaction.openByQr(LENDER);

        CompletableFuture<Object> waiting = transaction.execute(status -> {
            first.accept(joined);
            CompletableFuture<Object> started = CompletableFuture.supplyAsync(() -> second.apply(joined));
            assertThat(started).failsWithin(Duration.ofMillis(500)).withThrowableOfType(TimeoutException.class);
            return started;
        });

        assertThat(waiting).failsWithin(10, TimeUnit.SECONDS).withThrowableOfType(ExecutionException.class)
                .havingCause().isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(code));
    }

    private Instant scan(JoinResponse joined, long userId) {
        return connectTransaction.scan(joined.contractId(), joined.token(), userId);
    }

    /** user를 부르기 전과 잠근 뒤가 같은 기준으로 거절한다 */
    private void assertScanRejected(JoinResponse joined, long userId, ErrorCode code) {
        assertThat(code.status()).isEqualTo(HttpStatus.CONFLICT);
        assertError(() -> connectTransaction.findContractToScan(joined.token(), userId), code);
        assertError(() -> scan(joined, userId), code);
    }

    private static void assertError(ThrowingCallable call, ErrorCode code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(code));
    }

    /** 3분을 기다리는 대신 연결을 연 시각을 앞당긴다 */
    private void openedAgo(long contractId, Duration ago) {
        jdbc.update("update tb_ctpt_lnkg_t set crt_dt = date_sub(utc_timestamp(3), interval ? second)"
                + " where sn = ?", ago.toSeconds(), contract(contractId).get("ctpt_lnkg_sn"));
    }

    private Map<String, Object> contract(long contractId) {
        return jdbc.queryForMap("select * from tb_ctrt_m where sn = ?", contractId);
    }

    private List<Map<String, Object>> qrs(long contractId) {
        return jdbc.queryForList("select * from tb_qrcd_issu_l where ctpt_lnkg_sn = ? order by sn",
                contract(contractId).get("ctpt_lnkg_sn"));
    }

    private long count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Long.class);
    }
}
