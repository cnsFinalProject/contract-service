package com.br.contract.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import com.br.contract.TestcontainersConfiguration;
import com.br.contract.entity.Offer;
import com.br.contract.entity.OfferInstallment;
import com.br.contract.entity.OfferStatus;
import com.br.contract.entity.RepaymentType;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

@DataJpaTest
@Import(TestcontainersConfiguration.class)
class OfferRepositoryTest {

    private static final LocalDate DUE = LocalDate.of(2027, 3, 5);

    @Autowired
    private OfferRepository offerRepository;

    @Autowired
    private OfferInstallmentRepository installmentRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private EntityManager entityManager;

    private long contractId;

    @BeforeEach
    void 협상_중인_계약을_만든다() {
        contractId = insertContract();
    }

    @Test
    void 제안과_회차를_저장하고_다시_읽는다() {
        Offer saved = offerRepository.save(Offer.propose(contractId, 1, 2L, 300_000, DUE, 2, "3월에 월급 받아요"));
        installmentRepository.saveAll(List.of(
                OfferInstallment.of(saved.getId(), 1, DUE.minusMonths(1), 100_000),
                OfferInstallment.of(saved.getId(), 2, DUE, 200_000)));
        entityManager.flush();
        entityManager.clear();

        Offer offer = offerRepository.findById(saved.getId()).orElseThrow();
        assertThat(offer.getContractId()).isEqualTo(contractId);
        assertThat(offer.getSequence()).isEqualTo(1);
        assertThat(offer.getProposerId()).isEqualTo(2L);
        assertThat(offer.getAmount()).isEqualTo(300_000);
        assertThat(offer.getInterestRate()).isZero();
        assertThat(offer.getDueDate()).isEqualTo(DUE);
        assertThat(offer.getRepaymentType()).isEqualTo(RepaymentType.INSTALLMENT);
        assertThat(offer.getInstallmentCount()).isEqualTo(2);
        assertThat(offer.getMessage()).isEqualTo("3월에 월급 받아요");
        assertThat(offer.getStatus()).isEqualTo(OfferStatus.PROPOSED);
        assertThat(installmentRepository.findByOfferIdInOrderByOfferIdAscSeqAsc(List.of(offer.getId())))
                .extracting(OfferInstallment::getSeq, OfferInstallment::getDueDate, OfferInstallment::getAmount)
                .containsExactly(
                        tuple(1, DUE.minusMonths(1), 100_000L),
                        tuple(2, DUE, 200_000L));
    }

    @Test
    void 한_번에_갚으면_상환_유형이_다르고_말은_비워_둘_수_있다() {
        Offer saved = propose(1, 2L);
        entityManager.clear();

        Offer offer = offerRepository.findById(saved.getId()).orElseThrow();
        assertThat(offer.getRepaymentType()).isEqualTo(RepaymentType.LUMP_SUM);
        assertThat(offer.getMessage()).isNull();
    }

    @Test
    void 그_계약의_제안만_보낸_순서대로_읽는다() {
        Offer second = propose(2, 1L);
        Offer first = propose(1, 2L);
        contractId = insertContract();
        propose(1, 2L);

        assertThat(offerRepository.findByContractIdOrderBySequence(first.getContractId()))
                .extracting(Offer::getId).containsExactly(first.getId(), second.getId());
    }

    @ParameterizedTest
    @EnumSource(value = OfferStatus.class, names = "PROPOSED", mode = EnumSource.Mode.EXCLUDE)
    void 답을_기다리는_제안만_한_번_바뀌고_바뀐_시각과_사람이_남는다(OfferStatus to) {
        Offer offer = propose(1, 2L);
        jdbc.update("update tb_ctrt_prp_d set crt_dt = '2026-12-01', mdfcn_dt = '2026-12-01' where sn = ?", offer.getId());

        assertThat(offerRepository.answer(offer.getId(), contractId, to, "MBR:1")).isEqualTo(1);
        assertThat(offerRepository.answer(offer.getId(), contractId, OfferStatus.WITHDRAWN, "MBR:2")).isZero();

        Offer answered = offerRepository.findById(offer.getId()).orElseThrow();
        assertThat(answered.getStatus()).isEqualTo(to);
        assertThat(answered.getUpdatedBy()).isEqualTo("MBR:1");
        assertThat(answered.getUpdatedAt()).isAfter(answered.getCreatedAt());
    }

    @Test
    void 다른_계약의_제안은_바꾸지_않는다() {
        Offer offer = propose(1, 2L);

        assertThat(offerRepository.answer(offer.getId(), insertContract(), OfferStatus.WITHDRAWN, "MBR:2")).isZero();
    }

    @Test
    void 한_계약에_같은_순서의_제안을_두_번_저장할_수_없다() {
        propose(1, 2L);

        assertThatThrownBy(() -> propose(1, 2L)).isInstanceOf(DataIntegrityViolationException.class);
    }

    private Offer propose(int sequence, Long proposerId) {
        return offerRepository.saveAndFlush(
                Offer.propose(contractId, sequence, proposerId, 300_000, DUE, 1, null));
    }

    private long insertContract() {
        jdbc.update("insert into tb_ctpt_lnkg_t (rqstr_sn, rqstr_role_cd, ctpt_sn, mth_cd, stts_cd, cfmtn_dt)"
                + " values (1, 'LENDER', 2, 'QR', 'CONFIRMED', now(3))");
        jdbc.update("insert into tb_ctrt_m (ctpt_lnkg_sn, crdtr_sn, dbtr_sn, stts_cd)"
                + " values (last_insert_id(), 1, 2, 'NEGOTIATING')");
        return jdbc.queryForObject("select last_insert_id()", Long.class);
    }
}
