package com.br.contract.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.br.contract.TestcontainersConfiguration;
import com.br.contract.entity.QrIssue;
import com.br.contract.entity.QrIssueStatus;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@DataJpaTest
@Import(TestcontainersConfiguration.class)
class QrIssueRepositoryTest {

    private static final long LENDER = 1L;
    private static final Instant EXPIRES_AT = Instant.parse("2026-12-27T01:02:33.456Z");

    @Autowired
    private QrIssueRepository qrIssueRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void 발급한_QR은_해시와_만료_시각이_남고_바로_쓸_수_있는_상태다() {
        long linkId = insertLink();

        issue(linkId, "a");

        assertThat(jdbc.queryForMap("select *, cast(expry_dt as char) as expires"
                + " from tb_qrcd_issu_l where ctpt_lnkg_sn = ?", linkId))
                .containsEntry("tkn_hash", "a".repeat(64))
                .containsEntry("rqstr_sn", LENDER)
                .containsEntry("stts_cd", "ISSUED")
                .containsEntry("expires", "2026-12-27 01:02:33.456");
    }

    @Test
    void 옛_QR만_버리고_찍힌_QR과_다른_연결의_QR은_그대로_둔다() {
        long linkId = insertLink();
        long issued = issue(linkId, "a");
        long scanned = issue(linkId, "b");
        jdbc.update("update tb_qrcd_issu_l set stts_cd = 'SCANNED' where sn = ?", scanned);
        long other = issue(insertLink(), "c");

        assertThat(qrIssueRepository.expireIssued(linkId, "MBR:1")).isEqualTo(1);

        var expired = qrIssueRepository.findById(issued).orElseThrow();
        assertThat(expired.getStatus()).isEqualTo(QrIssueStatus.EXPIRED);
        assertThat(expired.getUpdatedBy()).isEqualTo("MBR:1");
        assertThat(statusOf(scanned)).isEqualTo(QrIssueStatus.SCANNED);
        assertThat(statusOf(other)).isEqualTo(QrIssueStatus.ISSUED);
    }

    @Test
    void 찍힌_QR은_한_번만_바뀌고_버린_QR은_찍히지_않는다() {
        long linkId = insertLink();
        long expired = issue(linkId, "a");
        qrIssueRepository.expireIssued(linkId, "MBR:1");
        long issued = issue(linkId, "b");

        assertThat(qrIssueRepository.markScanned(expired, "MBR:2")).isZero();
        assertThat(qrIssueRepository.markScanned(issued, "MBR:2")).isEqualTo(1);
        assertThat(qrIssueRepository.markScanned(issued, "MBR:3")).isZero();

        var scanned = qrIssueRepository.findByTokenHash("b".repeat(64)).orElseThrow();
        assertThat(scanned.getStatus()).isEqualTo(QrIssueStatus.SCANNED);
        assertThat(scanned.getUpdatedBy()).isEqualTo("MBR:2");
        assertThat(statusOf(expired)).isEqualTo(QrIssueStatus.EXPIRED);
    }

    private QrIssueStatus statusOf(long id) {
        return qrIssueRepository.findById(id).orElseThrow().getStatus();
    }

    private long issue(long linkId, String hashLetter) {
        return qrIssueRepository.saveAndFlush(
                QrIssue.issue(linkId, LENDER, hashLetter.repeat(64), EXPIRES_AT)).getId();
    }

    private long insertLink() {
        jdbc.update("insert into tb_ctpt_lnkg_t (rqstr_sn, rqstr_role_cd, mth_cd, stts_cd)"
                + " values (?, 'LENDER', 'QR', 'OPEN')", LENDER);
        return jdbc.queryForObject("select last_insert_id()", Long.class);
    }
}
