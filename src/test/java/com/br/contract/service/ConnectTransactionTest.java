package com.br.contract.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

import com.br.common.error.BusinessException;
import com.br.common.error.CommonErrorCode;
import com.br.common.error.ErrorCode;
import com.br.contract.TestcontainersConfiguration;
import com.br.contract.dto.JoinResponse;
import com.br.contract.dto.QrTokenResponse;
import com.br.contract.entity.ContractStatus;
import com.br.contract.repository.ContractRepository;
import com.br.contract.repository.QrIssueRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** 여러 테이블을 함께 저장하고 잠그는 코드라 실제 MariaDB로 본다. 메서드마다 실제로 커밋하고 끝나면 지운다. */
@DataJpaTest
@ExtendWith(OutputCaptureExtension.class)
@Import({TestcontainersConfiguration.class, ConnectTransaction.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class ConnectTransactionTest {

    private static final long LENDER = 1L;
    private static final long BORROWER = 2L;

    @Autowired
    private ConnectTransaction connectTransaction;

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
