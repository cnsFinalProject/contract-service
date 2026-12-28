package com.br.contract.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.br.common.web.GatewayHeaders;
import com.br.contract.TestcontainersConfiguration;
import com.br.contract.entity.ContractStatus;
import com.br.contract.entity.ContractStatusHistory;
import com.br.contract.entity.EndReason;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** 계약의 상태를 바꾸는 UPDATE 문. 결과는 1차 캐시를 거치지 않게 JdbcTemplate으로 읽는다. */
@DataJpaTest
@Import(TestcontainersConfiguration.class)
class ContractStatusChangeTest {

    private static final long LENDER = 1L;
    private static final long BORROWER = 2L;

    @Autowired
    private ContractRepository contractRepository;

    @Autowired
    private ContractStatusHistoryRepository historyRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TransactionTemplate transaction;

    private long contractId;

    @BeforeEach
    void 상대를_기다리는_계약을_만든다() {
        contractId = transaction.execute(status -> {
            jdbc.update("insert into tb_ctpt_lnkg_t (rqstr_sn, rqstr_role_cd, mth_cd, stts_cd)"
                    + " values (?, 'LENDER', 'QR', 'OPEN')", LENDER);
            jdbc.update("insert into tb_ctrt_m (ctpt_lnkg_sn, crdtr_sn, stts_cd, last_mdfr_id)"
                    + " values (last_insert_id(), ?, 'WAITING_PEER', 'MBR:1')", LENDER);
            return jdbc.queryForObject("select last_insert_id()", Long.class);
        });
    }

    /** 두 트랜잭션을 겹치는 테스트는 커밋하므로 직접 지운다. 나머지는 롤백된다 */
    @AfterEach
    void 만든_계약을_지운다() {
        long linkId = jdbc.queryForObject("select ctpt_lnkg_sn from tb_ctrt_m where sn = ?", Long.class, contractId);
        jdbc.update("delete from tb_ctrt_stts_hstry_l where ctrt_sn = ?", contractId);
        jdbc.update("delete from tb_ctrt_m where sn = ?", contractId);
        jdbc.update("delete from tb_ctpt_lnkg_t where sn = ?", linkId);
    }

    @Test
    void QR을_찍으면_빌리는_사람과_수정자가_함께_남는다() {
        assertThat(contractRepository.join(contractId, BORROWER, "MBR:2")).isEqualTo(1);

        assertThat(contract())
                .containsEntry("stts_cd", "PEER_JOINED")
                .containsEntry("dbtr_sn", BORROWER)
                .containsEntry("last_mdfr_id", "MBR:2");
    }

    @Test
    void 상태가_바뀔_때마다_version이_1씩_오른다() {
        contractRepository.join(contractId, BORROWER, "MBR:2");
        assertThat(contract()).containsEntry("ver", 1);

        contractRepository.changeStatus(
                contractId, ContractStatus.PEER_JOINED, ContractStatus.PEER_CONFIRMED, "MBR:2");
        assertThat(contract()).containsEntry("ver", 2);

        contractRepository.changeStatus(
                contractId, ContractStatus.PEER_CONFIRMED, ContractStatus.NEGOTIATING, "MBR:1");
        assertThat(contract()).containsEntry("ver", 3).containsEntry("last_mdfr_id", "MBR:1");
    }

    @Test
    void 지금_상태가_예상과_다르면_아무것도_바뀌지_않는다() {
        Map<String, Object> before = contract();

        assertThat(contractRepository.changeStatus(
                contractId, ContractStatus.PEER_JOINED, ContractStatus.PEER_CONFIRMED, "MBR:2")).isZero();
        assertThat(contractRepository.cancel(contractId, ContractStatus.PEER_JOINED, 0,
                EndReason.CONNECT_CANCELLED, Instant.now(), "MBR:2")).isZero();

        assertThat(contract()).isEqualTo(before);
    }

    @Test
    void 취소하면_이유와_시각과_수정자가_남고_version이_오른다() {
        Instant cancelledAt = Instant.parse("2026-12-27T01:02:03.456Z");
        contractRepository.join(contractId, BORROWER, "MBR:2");

        assertThat(contractRepository.cancel(contractId, ContractStatus.PEER_JOINED, 1,
                EndReason.CONNECT_CANCELLED, cancelledAt, "MBR:1")).isEqualTo(1);

        var cancelled = contractRepository.findById(contractId).orElseThrow();
        assertThat(cancelled.getStatus()).isEqualTo(ContractStatus.CANCELLED);
        assertThat(cancelled.getEndReason()).isEqualTo(EndReason.CONNECT_CANCELLED);
        assertThat(cancelled.getCancelledAt()).isEqualTo(cancelledAt);
        assertThat(cancelled.getUpdatedBy()).isEqualTo("MBR:1");
        assertThat(cancelled.getVersion()).isEqualTo(2);
    }

    @Test
    void 상태가_같아도_version이_다르면_취소되지_않는다() {
        contractRepository.join(contractId, BORROWER, "MBR:2");

        assertThat(contractRepository.cancel(contractId, ContractStatus.PEER_JOINED, 0,
                EndReason.CONNECT_CANCELLED, Instant.now(), "MBR:1")).isZero();

        assertThat(contract()).containsEntry("stts_cd", "PEER_JOINED").containsEntry("ver", 1);
    }

    @Test
    void 회원이_바꾼_이력에는_이전_상태와_누른_회원이_남는다() {
        var request = new MockHttpServletRequest();
        request.addHeader(GatewayHeaders.USER_ID, "2");
        request.addHeader(GatewayHeaders.USER_ROLE, "USER");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
        try {
            historyRepository.saveAndFlush(ContractStatusHistory.byUser(
                    contractId, ContractStatus.WAITING_PEER, ContractStatus.PEER_JOINED, BORROWER));
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }

        assertThat(jdbc.queryForMap("select * from tb_ctrt_stts_hstry_l where ctrt_sn = ?", contractId))
                .containsEntry("bfr_stts_cd", "WAITING_PEER")
                .containsEntry("aftr_stts_cd", "PEER_JOINED")
                .containsEntry("actr_type_cd", "USER")
                .containsEntry("actr_sn", BORROWER)
                .containsEntry("frst_rgtr_id", "MBR:2");
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void 읽은_뒤에_남이_먼저_바꾸면_0행이고_바뀐_상태를_읽는다() {
        transaction.executeWithoutResult(status -> {
            contractRepository.findById(contractId).orElseThrow();
            // 다른 스레드라 별도 트랜잭션으로 커밋된다
            CompletableFuture.runAsync(() -> transaction.executeWithoutResult(
                    other -> contractRepository.join(contractId, BORROWER, "MBR:2"))).join();

            assertThat(contractRepository.cancel(contractId, ContractStatus.WAITING_PEER, 0,
                    EndReason.CONNECT_CANCELLED, Instant.now(), "MBR:1")).isZero();
            var current = contractRepository.findByIdForUpdate(contractId).orElseThrow();
            assertThat(current.getStatus()).isEqualTo(ContractStatus.PEER_JOINED);
            assertThat(current.getBorrowerId()).isEqualTo(BORROWER);
            assertThat(current.getVersion()).isEqualTo(1);
        });
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void 여러_사람이_동시에_찍으면_한_명만_연결되고_이력도_1행이다() throws Exception {
        int people = 5;
        CyclicBarrier allRead = new CyclicBarrier(people);
        List<Future<Integer>> results = new ArrayList<>();
        try (var pool = Executors.newFixedThreadPool(people)) {
            for (long userId = BORROWER; userId < BORROWER + people; userId++) {
                long scanner = userId;
                results.add(pool.submit(() -> transaction.execute(status -> scan(scanner, allRead))));
            }
        }

        int joined = 0;
        for (Future<Integer> result : results) {
            joined += result.get();
        }
        assertThat(joined).isEqualTo(1);
        assertThat(contract()).containsEntry("stts_cd", "PEER_JOINED").containsEntry("ver", 1);
        assertThat(jdbc.queryForList("select actr_sn from tb_ctrt_stts_hstry_l where ctrt_sn = ?",
                Long.class, contractId)).containsExactly((Long) contract().get("dbtr_sn"));
    }

    /** 모두가 기다리는 상태를 읽은 다음에 함께 바꾼다 */
    private int scan(long scanner, CyclicBarrier allRead) {
        contractRepository.findById(contractId).orElseThrow();
        try {
            allRead.await(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
        int updated = contractRepository.join(contractId, scanner, "MBR:" + scanner);
        if (updated == 1) {
            historyRepository.save(ContractStatusHistory.byUser(
                    contractId, ContractStatus.WAITING_PEER, ContractStatus.PEER_JOINED, scanner));
        }
        return updated;
    }

    private Map<String, Object> contract() {
        return jdbc.queryForMap("select * from tb_ctrt_m where sn = ?", contractId);
    }
}
