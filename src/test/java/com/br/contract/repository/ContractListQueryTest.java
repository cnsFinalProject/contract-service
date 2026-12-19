package com.br.contract.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.br.contract.TestcontainersConfiguration;
import com.br.contract.entity.Contract;
import com.br.contract.entity.ContractStatus;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Limit;
import org.springframework.jdbc.core.JdbcTemplate;

/** API-CTR-01 목록 쿼리 */
@DataJpaTest
@Import(TestcontainersConfiguration.class)
class ContractListQueryTest {

    private static final long ME = 1L;
    private static final long PEER = 2L;
    private static final long STRANGER = 3L;
    private static final List<ContractStatus> ACTIVE = List.of(ContractStatus.SIGNING, ContractStatus.REPAYING);
    private static final List<ContractStatus> CLOSED =
            List.of(ContractStatus.COMPLETED, ContractStatus.CANCELLED, ContractStatus.ENDED);

    @Autowired
    private ContractRepository contractRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void 홈은_내_계약만_최근에_바뀐_순으로_준다() {
        long old = insert(ME, PEER, "SIGNING", null, "2026-12-01");
        long recent = insert(PEER, ME, "REPAYING", null, "2026-12-03");
        insert(STRANGER, PEER, "SIGNING", null, "2026-12-04");
        insert(ME, PEER, "COMPLETED", null, "2026-12-05");

        assertThat(findActive(null, null, 10)).extracting(Contract::getId).containsExactly(recent, old);
        assertThat(contractRepository.countActive(ME, ACTIVE)).isEqualTo(2);
    }

    @Test
    void 홈은_시각이_같아도_다음_쪽에서_빠지거나_겹치지_않는다() {
        long first = insert(ME, PEER, "SIGNING", null, "2026-12-01");
        long second = insert(ME, PEER, "SIGNING", null, "2026-12-01");
        long third = insert(ME, PEER, "SIGNING", null, "2026-12-01");

        Contract last = findActive(null, null, 2).getLast();

        assertThat(last.getId()).isEqualTo(second);
        assertThat(findActive(last.getUpdatedAt(), last.getId(), 2)).extracting(Contract::getId)
                .containsExactly(first)
                .doesNotContain(third);
    }

    @Test
    void 끝난_계약은_종류가_달라도_최근에_끝난_순으로_준다() {
        long completed = insert(ME, PEER, "COMPLETED", null, "2026-12-01");
        long ended = insert(ME, PEER, "ENDED", "QUIT", "2026-12-02");
        long cancelled = insert(ME, PEER, "CANCELLED", "UNSENT_24H", "2026-12-03");

        List<ClosedContract> closed = findClosed(CLOSED, null, null, null, null, 10);

        assertThat(ids(closed)).containsExactly(cancelled, ended, completed);
        assertThat(closed).extracting(ClosedContract::closedAt)
                .containsExactly(day("2026-12-03"), day("2026-12-02"), day("2026-12-01"));
        assertThat(closed).extracting(ClosedContract::enderId).containsExactly(null, PEER, null);
        assertThat(contractRepository.countClosed(ME, CLOSED, null, null)).isEqualTo(3);
    }

    @Test
    void 연결_단계에서_끊긴_것은_끝난_계약에_넣지_않는다() {
        insert(ME, PEER, "CANCELLED", "CONNECT_REJECTED", "2026-12-01");

        assertThat(findClosed(CLOSED, null, null, null, null, 10)).isEmpty();
        assertThat(contractRepository.countClosed(ME, CLOSED, null, null)).isZero();
    }

    @Test
    void 기간은_시작_시각을_넣고_끝_시각은_뺀다() {
        insert(ME, PEER, "COMPLETED", null, "2026-12-01");
        long start = insert(ME, PEER, "ENDED", "QUIT", "2026-12-02");
        insert(ME, PEER, "COMPLETED", null, "2026-12-03");

        assertThat(ids(findClosed(CLOSED, day("2026-12-02"), day("2026-12-03"), null, null, 10)))
                .containsExactly(start);
        assertThat(contractRepository.countClosed(ME, CLOSED, day("2026-12-02"), day("2026-12-03"))).isEqualTo(1);
    }

    @Test
    void 끝난_계약은_커서_다음부터_이어서_준다() {
        long first = insert(ME, PEER, "ENDED", "QUIT", "2026-12-01");
        long second = insert(ME, PEER, "COMPLETED", null, "2026-12-01");
        long third = insert(ME, PEER, "COMPLETED", null, "2026-12-02");

        List<ClosedContract> page = findClosed(CLOSED, null, null, null, null, 2);
        ClosedContract last = page.getLast();

        assertThat(ids(page)).containsExactly(third, second);
        assertThat(ids(findClosed(CLOSED, null, null, last.closedAt(), last.contract().getId(), 2)))
                .containsExactly(first);
    }

    private List<Contract> findActive(Instant cursorTime, Long cursorId, int size) {
        return contractRepository.findActive(ME, ACTIVE, cursorTime, cursorId, Limit.of(size));
    }

    private List<ClosedContract> findClosed(List<ContractStatus> statuses, Instant from, Instant to,
                                            Instant cursorTime, Long cursorId, int size) {
        return contractRepository.findClosed(ME, statuses, from, to, cursorTime, cursorId, Limit.of(size));
    }

    private static List<Long> ids(List<ClosedContract> closed) {
        return closed.stream().map(row -> row.contract().getId()).toList();
    }

    private static Instant day(String date) {
        return Instant.parse(date + "T00:00:00Z");
    }

    /** date(UTC 0시)에 마지막으로 바뀐 계약을 만든다. 끝난 상태면 끝난 시각도 같다 */
    private long insert(long lenderId, long borrowerId, String status, String endReason, String date) {
        jdbc.update("insert into tb_ctpt_lnkg_t (rqstr_sn, rqstr_role_cd, ctpt_sn, mth_cd, stts_cd, cfmtn_dt)"
                + " values (?, 'LENDER', ?, 'QR', 'CONFIRMED', now(3))", lenderId, borrowerId);
        long linkId = lastInsertId();
        jdbc.update("insert into tb_ctrt_m (doc_no, ctpt_lnkg_sn, crdtr_sn, dbtr_sn, stts_cd, prn_amt, dudt_ymd,"
                        + " rpmt_type_cd, end_rsn_cd, cmptn_dt, rtrcn_dt, mdfcn_dt)"
                        + " values (?, ?, ?, ?, ?, 100000, '2027-01-31', 'LUMP_SUM', ?, ?, ?, ?)",
                "TEST-" + linkId, linkId, lenderId, borrowerId, status, endReason,
                status.equals("COMPLETED") ? date : null, status.equals("CANCELLED") ? date : null, date);
        long contractId = lastInsertId();
        if (status.equals("ENDED")) {
            jdbc.update("insert into tb_ctrt_stts_hstry_l (ctrt_sn, bfr_stts_cd, aftr_stts_cd, actr_type_cd, actr_sn,"
                    + " crt_dt) values (?, 'NEGOTIATING', 'ENDED', 'USER', ?, ?)", contractId, borrowerId, date);
        }
        return contractId;
    }

    private long lastInsertId() {
        return jdbc.queryForObject("select last_insert_id()", Long.class);
    }
}
