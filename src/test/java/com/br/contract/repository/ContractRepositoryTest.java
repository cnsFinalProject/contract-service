package com.br.contract.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.br.contract.TestcontainersConfiguration;
import com.br.contract.entity.Contract;
import com.br.contract.entity.PeerLink;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@DataJpaTest
@Import(TestcontainersConfiguration.class)
class ContractRepositoryTest {

    private static final long ME = 1L;
    private static final long PEER = 2L;
    private static final long STRANGER = 3L;

    @Autowired
    private ContractRepository contractRepository;

    @Autowired
    private PeerLinkRepository peerLinkRepository;

    @Autowired
    private JdbcTemplate jdbc;

    private long contractId;

    @BeforeEach
    void 지금_보는_계약을_만든다() {
        contractId = insertContract(ME, PEER, "SIGNING");
    }

    @Test
    void 계약을_id로_읽는다() {
        var contract = contractRepository.findById(contractId).orElseThrow();

        assertThat(contract.getLenderId()).isEqualTo(ME);
        assertThat(contract.getBorrowerId()).isEqualTo(PEER);
        assertThat(contract.getStatus().name()).isEqualTo("SIGNING");
        assertThat(contract.getCreatedAt()).isNotNull();
        assertThat(contract.getUpdatedAt()).isNotNull();
    }

    @Test
    void QR로_연_계약은_빌리는_사람과_조건_없이_상대를_기다린다() {
        long linkId = peerLinkRepository.save(PeerLink.openByQr(ME)).getId();

        long opened = contractRepository.saveAndFlush(Contract.openByQr(linkId, ME)).getId();

        assertThat(jdbc.queryForMap("select * from tb_ctrt_m where sn = ?", opened))
                .containsEntry("ctpt_lnkg_sn", linkId)
                .containsEntry("crdtr_sn", ME)
                .containsEntry("dbtr_sn", null)
                .containsEntry("stts_cd", "WAITING_PEER")
                .containsEntry("doc_no", null)
                .containsEntry("prn_amt", null)
                .containsEntry("inst_cnt", 1)
                .containsEntry("ver", 0);
    }

    @ParameterizedTest
    @ValueSource(strings = {"REPAYING", "COMPLETED"})
    void 돈이_오간_다른_계약이_있으면_참이다(String status) {
        insertContract(ME, PEER, status);

        assertThat(exists()).isTrue();
    }

    @Test
    void 빌려준_사람과_빌린_사람이_반대였어도_참이다() {
        insertContract(PEER, ME, "COMPLETED");

        assertThat(exists()).isTrue();
    }

    @Test
    void 서명만_하고_취소된_계약은_세지_않는다() {
        insertContract(ME, PEER, "CANCELLED");

        assertThat(exists()).isFalse();
    }

    @Test
    void 지금_보는_계약은_세지_않는다() {
        contractId = insertContract(ME, PEER, "REPAYING");

        assertThat(exists()).isFalse();
    }

    @Test
    void 다른_사람과의_계약은_세지_않는다() {
        insertContract(ME, STRANGER, "COMPLETED");
        insertContract(STRANGER, PEER, "COMPLETED");

        assertThat(exists()).isFalse();
    }

    private boolean exists() {
        return contractRepository.existsOtherDisbursedContract(contractId, ME, PEER);
    }

    private long insertContract(long lenderId, long borrowerId, String status) {
        jdbc.update("insert into tb_ctpt_lnkg_t (rqstr_sn, rqstr_role_cd, ctpt_sn, mth_cd, stts_cd, cfmtn_dt)"
                + " values (?, 'LENDER', ?, 'QR', 'CONFIRMED', now(3))", lenderId, borrowerId);
        long linkId = lastInsertId();
        boolean cancelled = status.equals("CANCELLED");
        jdbc.update("insert into tb_ctrt_m (doc_no, ctpt_lnkg_sn, crdtr_sn, dbtr_sn, stts_cd, prn_amt, dudt_ymd,"
                        + " rpmt_type_cd, end_rsn_cd, rtrcn_dt, cmptn_dt)"
                        + " values (?, ?, ?, ?, ?, 100000, '2027-01-31', 'LUMP_SUM', ?,"
                        + " if(?, now(3), null), if(?, now(3), null))",
                "TEST-" + linkId, linkId, lenderId, borrowerId, status, cancelled ? "UNSENT_24H" : null, cancelled,
                status.equals("COMPLETED"));
        return lastInsertId();
    }

    private long lastInsertId() {
        return jdbc.queryForObject("select last_insert_id()", Long.class);
    }
}
