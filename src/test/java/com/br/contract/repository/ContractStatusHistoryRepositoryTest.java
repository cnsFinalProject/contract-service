package com.br.contract.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.br.contract.TestcontainersConfiguration;
import com.br.contract.entity.ContractStatus;
import com.br.contract.entity.ContractStatusHistory;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@DataJpaTest
@Import(TestcontainersConfiguration.class)
class ContractStatusHistoryRepositoryTest {

    @Autowired
    private ContractStatusHistoryRepository historyRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void 한_계약의_상태_변경만_일어난_순서대로_읽는다() {
        long contractId = insertContract();
        long otherContractId = insertContract();
        insertHistory(contractId, "WAITING_PEER", 1L, "2026-12-18 01:00:00.000");
        insertHistory(otherContractId, "WAITING_PEER", 1L, "2026-12-18 01:01:00.000");
        insertHistory(contractId, "CANCELLED", null, "2026-12-18 01:03:00.000");

        assertThat(historyRepository.findByContractIdOrderById(contractId))
                .extracting(ContractStatusHistory::getStatus, ContractStatusHistory::getActorId,
                        ContractStatusHistory::getCreatedAt)
                .containsExactly(
                        tuple(ContractStatus.WAITING_PEER, 1L, Instant.parse("2026-12-18T01:00:00Z")),
                        tuple(ContractStatus.CANCELLED, null, Instant.parse("2026-12-18T01:03:00Z")));
    }

    private long insertContract() {
        jdbc.update("insert into tb_ctpt_lnkg_t (rqstr_sn, rqstr_role_cd, mth_cd, stts_cd)"
                + " values (1, 'LENDER', 'QR', 'OPEN')");
        jdbc.update("insert into tb_ctrt_m (ctpt_lnkg_sn, crdtr_sn, stts_cd) values (?, 1, 'WAITING_PEER')",
                lastInsertId());
        return lastInsertId();
    }

    private void insertHistory(long contractId, String status, Long actorId, String createdAt) {
        jdbc.update("insert into tb_ctrt_stts_hstry_l (ctrt_sn, aftr_stts_cd, actr_type_cd, actr_sn, crt_dt)"
                + " values (?, ?, ?, ?, ?)", contractId, status, actorId == null ? "SYSTEM" : "USER", actorId, createdAt);
    }

    private long lastInsertId() {
        return jdbc.queryForObject("select last_insert_id()", Long.class);
    }
}
