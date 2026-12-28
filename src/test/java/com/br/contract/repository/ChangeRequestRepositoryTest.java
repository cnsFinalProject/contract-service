package com.br.contract.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.br.contract.TestcontainersConfiguration;
import com.br.contract.entity.ChangeRequest;
import com.br.contract.entity.ChangeSource;
import com.br.contract.entity.ChangeStatus;
import com.br.contract.entity.ChangeType;
import com.br.contract.entity.Contract;
import com.br.contract.entity.ContractStatus;
import com.br.contract.entity.ScheduleItem;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@DataJpaTest
@Import(TestcontainersConfiguration.class)
class ChangeRequestRepositoryTest {

    private static final long LENDER = 1L;
    private static final long BORROWER = 2L;

    @Autowired
    private ChangeRequestRepository changeRequestRepository;
    @Autowired
    private ContractRepository contractRepository;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void 요청한_순서대로_회차표까지_읽는다() {
        long contractId = insertContract("REPAYING");
        long other = insertContract("REPAYING");
        insertChange(contractId, 2, 1, "PENDING");
        insertChange(contractId, 1, 2, "REJECTED");
        insertChange(contractId, 1, 1, "REJECTED");
        insertChange(other, 1, 1, "PENDING");

        List<ChangeRequest> found = changeRequestRepository
                .findByContractIdInOrderByChangeNoAscRequestNoAsc(List.of(contractId));

        assertThat(found).extracting(r -> r.getChangeNo() + "-" + r.getRequestNo())
                .containsExactly("1-1", "1-2", "2-1");
        ChangeRequest rejected = found.getFirst();
        assertThat(rejected.getStatus()).isEqualTo(ChangeStatus.REJECTED);
        assertThat(rejected.getType()).isEqualTo(ChangeType.SPLIT);
        assertThat(rejected.getSource()).isEqualTo(ChangeSource.MANUAL);
        assertThat(rejected.getRequesterId()).isEqualTo(BORROWER);
        assertThat(rejected.getRejectMessage()).isEqualTo("날짜가 너무 늦어요");
        assertThat(rejected.getSchedule()).containsExactly(
                new ScheduleItem("2-1", LocalDate.of(2027, 1, 10), 50_000),
                new ScheduleItem("2-2", LocalDate.of(2027, 1, 20), 50_000));
    }

    @Test
    void 빌린_사람이_갚는_중인_계약만_찾는다() {
        long first = insertContract("REPAYING");
        insertContract("COMPLETED");
        long second = insertContract("REPAYING");

        assertThat(contractRepository.findByBorrowerIdAndStatusOrderById(BORROWER, ContractStatus.REPAYING))
                .extracting(Contract::getId).containsExactly(first, second);
        assertThat(contractRepository.findByBorrowerIdAndStatusOrderById(LENDER, ContractStatus.REPAYING)).isEmpty();
    }

    private long insertContract(String status) {
        jdbc.update("insert into tb_ctpt_lnkg_t (rqstr_sn, rqstr_role_cd, ctpt_sn, mth_cd, stts_cd, cfmtn_dt)"
                + " values (?, 'LENDER', ?, 'QR', 'CONFIRMED', now(3))", LENDER, BORROWER);
        long linkId = lastInsertId();
        jdbc.update("insert into tb_ctrt_m (doc_no, ctpt_lnkg_sn, crdtr_sn, dbtr_sn, stts_cd, prn_amt, dudt_ymd,"
                        + " rpmt_type_cd, cmptn_dt)"
                        + " values (?, ?, ?, ?, ?, 100000, '2027-01-31', 'LUMP_SUM', if(?, now(3), null))",
                "TEST-" + linkId, linkId, LENDER, BORROWER, status, status.equals("COMPLETED"));
        return lastInsertId();
    }

    private void insertChange(long contractId, int changeNo, int requestNo, String status) {
        boolean rejected = status.equals("REJECTED");
        jdbc.update("insert into tb_chg_dmnd_t (ctrt_sn, rqstr_sn, chg_no, cycl_no, chg_type_cd, prp_cnd_cn, stts_cd,"
                        + " expry_dt, rfsl_rsn_cd, rfsl_msg_cn, prcs_dt)"
                        + " values (?, ?, ?, ?, 'SPLIT', ?, ?, now(3) + interval 1 day, ?, ?, if(?, now(3), null))",
                contractId, BORROWER, changeNo, requestNo,
                "[{\"label\":\"2-1\",\"dueDate\":\"2027-01-10\",\"amount\":50000},"
                        + "{\"label\":\"2-2\",\"dueDate\":\"2027-01-20\",\"amount\":50000}]",
                status, rejected ? "DATE" : null, rejected ? "날짜가 너무 늦어요" : null, rejected);
    }

    private long lastInsertId() {
        return jdbc.queryForObject("select last_insert_id()", Long.class);
    }
}
