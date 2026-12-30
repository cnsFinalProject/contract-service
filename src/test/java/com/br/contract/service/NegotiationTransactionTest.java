package com.br.contract.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.br.common.error.BusinessException;
import com.br.common.error.CommonErrorCode;
import com.br.common.error.ErrorCode;
import com.br.common.event.EventPublisher;
import com.br.contract.TestcontainersConfiguration;
import com.br.contract.dto.ContractEndResponse;
import com.br.contract.dto.OfferAgreeRequest;
import com.br.contract.dto.OfferAgreeResponse;
import com.br.contract.dto.OfferProposeRequest;
import com.br.contract.dto.OfferProposeResponse;
import com.br.contract.dto.OfferResponse;
import com.br.contract.dto.OfferTermsResponse;
import com.br.contract.dto.OfferWithdrawResponse;
import com.br.contract.entity.ConnectMethod;
import com.br.contract.entity.ContractStatus;
import com.br.contract.entity.ContractVersion;
import com.br.contract.entity.EndReason;
import com.br.contract.entity.OfferStatus;
import com.br.contract.entity.PartyRole;
import com.br.contract.repository.ContractVersionRepository;
import com.br.contract.service.NegotiationTransaction.Agreement;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** 협상의 저장. 여러 테이블을 함께 바꾸고 잠그는 코드라 실제 MariaDB로 본다. 메서드마다 실제로 커밋하고 끝나면 지운다. */
@DataJpaTest
@ExtendWith(OutputCaptureExtension.class)
@Import({TestcontainersConfiguration.class, ConnectTransaction.class, NegotiationTransaction.class,
        NegotiationQueryService.class, OfferTermsValidator.class, EventPublisher.class,
        JacksonAutoConfiguration.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class NegotiationTransactionTest {

    private static final long LENDER = 1L;
    private static final long BORROWER = 2L;
    private static final long STRANGER = 3L;
    private static final String HASH = "a".repeat(64);
    private static final LocalDate DUE = LocalDate.now().plusYears(1).withDayOfMonth(28);

    @Autowired
    private ConnectTransaction connectTransaction;

    @Autowired
    private NegotiationTransaction negotiationTransaction;

    @Autowired
    private ContractVersionRepository versionRepository;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TransactionTemplate transaction;

    @AfterEach
    void 만든_행을_지운다() {
        for (String table : new String[] {"tb_otbx_evt_t", "tb_ctrt_stts_hstry_l", "tb_ctrt_ver_d", "tb_prp_inst_d", "tb_ctrt_prp_d",
                "tb_ctrt_m", "tb_ctpt_idnty_l", "tb_rmte_sign_dmnd_t", "tb_ctpt_lnkg_t"}) {
            jdbc.update("delete from " + table);
        }
    }

    // 제안(API-CTR-15)

    @Test
    void 첫_제안은_빌리는_사람이_하고_조건과_회차와_신호가_남는다(CapturedOutput output) {
        long id = negotiating();

        OfferProposeResponse sent = propose(id, BORROWER, terms(version(id), 300_000, 3, "잘 부탁해"), "나*");

        OfferResponse offer = sent.offer();
        assertThat(offer.round()).isEqualTo(1);
        assertThat(offer.proposerRole()).isEqualTo(PartyRole.BORROWER);
        assertThat(offer.status()).isEqualTo(OfferStatus.PROPOSED);
        assertThat(offer.terms().amount()).isEqualTo(300_000);
        assertThat(offer.terms().installments()).hasSize(3);
        assertThat(offer.changedFields()).isEmpty();
        assertThat(offer.respondedAt()).isNull();
        assertThat(sent.counterRemaining()).isEqualTo(5);
        assertThat(sent.turnExpiresAt()).isEqualTo(offer.createdAt().plus(Duration.ofHours(24)));
        assertThat(contract(id)).containsEntry("stts_cd", "NEGOTIATING").containsEntry("ver", 2)
                .containsEntry("prn_amt", null).containsEntry("doc_no", null);
        assertThat(offers(id)).singleElement().satisfies(row -> assertThat(row)
                .containsEntry("cycl_no", 1).containsEntry("prpsr_sn", BORROWER).containsEntry("stts_cd", "PROPOSED")
                .containsEntry("rpmt_type_cd", "INSTALLMENT").containsEntry("inst_cnt", 3).containsEntry("msg_cn", "잘 부탁해"));
        assertThat(createdAt("tb_ctrt_prp_d", offer.offerId())).isEqualTo(offer.createdAt());
        assertThat(count("tb_prp_inst_d")).isEqualTo(3);
        assertThat(lastEvent()).containsEntry("evt_type_cd", "signal").containsEntry("telgm_cn",
                "{\"type\":\"OFFER_SENT\",\"contractId\":" + id + ",\"version\":2,\"targetUserIds\":[1],"
                        + "\"lenderUserId\":1,\"borrowerUserId\":2,\"inPerson\":false,\"actorNameMasked\":\"나*\"}");
        assertThat(output).doesNotContain("잘 부탁해").doesNotContain("300000").doesNotContain("나*");
    }

    @Test
    void QR로_만난_계약의_제안_신호는_화면만_바꾸라고_알린다() {
        long id = negotiating();
        jdbc.update("update tb_ctpt_lnkg_t set mth_cd = 'QR'");

        assertThat(negotiationTransaction.checkPropose(id, BORROWER, terms(1, 100, 1, null)))
                .isEqualTo(ConnectMethod.QR);
        propose(id, BORROWER, terms(1, 100, 1, null), null);

        assertThat((String) lastEvent().get("telgm_cn")).contains("\"inPerson\":true,\"actorNameMasked\":null");
    }

    @Test
    void 역제안하면_앞_제안은_COUNTERED가_되고_바뀐_칸을_알려_준다() {
        long id = negotiating();
        propose(id, BORROWER, 300_000, 3);

        OfferProposeResponse counter = propose(id, LENDER, 200_000, 2);

        assertThat(counter.offer().round()).isEqualTo(2);
        assertThat(counter.offer().changedFields()).containsExactly("amount", "dueDate", "installments");
        assertThat(counter.counterRemaining()).isEqualTo(4);
        assertThat(statuses(id)).containsExactly("COUNTERED", "PROPOSED");
        assertThat(contract(id)).containsEntry("ver", 3);
        assertThat((String) lastEvent().get("telgm_cn")).contains("\"targetUserIds\":[2]");
    }

    @Test
    void 역제안_5번을_다_쓰면_더_보낼_수_없고_협상은_그대로다() {
        long id = negotiating();
        proposeInTurn(id, 6);

        assertProposeRejected(id, BORROWER, 7, ContractErrorCode.COUNTER_LIMIT_EXCEEDED);

        assertThat(contract(id)).containsEntry("stts_cd", "NEGOTIATING").containsEntry("ver", 7);
        assertThat(statuses(id)).hasSize(6).last().isEqualTo("PROPOSED");
        checkAgree(id, BORROWER, (long) offers(id).getLast().get("sn"));
    }

    @Test
    void 볼_수_없거나_차례가_아니거나_바뀐_계약이면_아무것도_남기지_않는다() {
        long id = negotiating();
        assertProposeRejected(id + 1000, BORROWER, 1, ContractErrorCode.CONTRACT_NOT_FOUND);
        assertProposeRejected(id, STRANGER, 1, CommonErrorCode.NOT_PARTY);
        assertProposeRejected(id, LENDER, 1, CommonErrorCode.INVALID_STATE);
        assertProposeRejected(id, BORROWER, 0, ContractErrorCode.VERSION_CONFLICT);

        jdbc.update("update tb_ctpt_lnkg_t set cfmtn_dt = date_sub(cfmtn_dt, interval 24 hour)");
        assertProposeRejected(id, BORROWER, 1, CommonErrorCode.INVALID_STATE);

        assertThat(contract(id)).containsEntry("ver", 1);
        assertThat(count("tb_ctrt_prp_d")).isZero();
    }

    @Test
    void 조건이_틀리면_틀린_칸을_모두_알리고_저장하지_않는다() {
        long id = negotiating();
        var request = new OfferProposeRequest(1, 100L, DUE,
                List.of(new OfferProposeRequest.Installment(2, DUE, 90L)), "가".repeat(101));

        assertThatThrownBy(() -> propose(id, BORROWER, request, null))
                .isInstanceOfSatisfying(TermsInvalidException.class, e -> assertThat(e.getFieldErrors())
                        .extracting("field").containsExactly("installments[0].seq", "message"));
        assertThat(count("tb_ctrt_prp_d")).isZero();
    }

    @Test
    void 같은_제안을_동시에_두_번_보내면_하나만_남는다() {
        long id = negotiating();
        assertWaitsThenRejected(() -> propose(id, BORROWER, 100, 1),
                () -> propose(id, BORROWER, terms(1, 100, 1, null), null), ContractErrorCode.VERSION_CONFLICT);

        assertThat(statuses(id)).containsExactly("PROPOSED");
    }

    // 거두기(API-CTR-16)

    @Test
    void 거두면_차례가_돌아오고_역제안_수는_줄지_않는다() {
        long id = negotiating();
        propose(id, BORROWER, 100, 1);
        long counterId = propose(id, LENDER, 200, 1).offer().offerId();

        OfferResponse withdrawn = withdraw(id, counterId, LENDER).offer();

        assertThat(withdrawn.status()).isEqualTo(OfferStatus.WITHDRAWN);
        assertThat(withdrawn.terms().amount()).isEqualTo(200);
        assertThat(withdrawn.respondedAt()).isNotNull();
        assertThat(statuses(id)).containsExactly("COUNTERED", "WITHDRAWN");
        assertThat(contract(id)).containsEntry("stts_cd", "NEGOTIATING").containsEntry("ver", 4);
        assertThat((String) lastEvent().get("telgm_cn")).startsWith("{\"type\":\"OFFER_WITHDRAWN\"")
                .contains("\"version\":4,\"targetUserIds\":[2]");

        OfferProposeResponse again = propose(id, LENDER, 300, 1);
        assertThat(again.offer().round()).isEqualTo(2);
        assertThat(again.offer().changedFields()).containsExactly("amount", "installments[0].amount");
        assertThat(again.counterRemaining()).isEqualTo(4);
    }

    @Test
    void 한_사람이_3번까지만_거둘_수_있고_4번째_제안은_그대로_남는다() {
        long id = negotiating();
        for (int i = 0; i < 3; i++) {
            withdraw(id, propose(id, BORROWER, 100, 1).offer().offerId(), BORROWER);
        }
        long fourth = propose(id, BORROWER, 100, 1).offer().offerId();
        int version = version(id);

        assertError(() -> withdraw(id, fourth, BORROWER), ContractErrorCode.WITHDRAW_LIMIT_EXCEEDED);
        assertThat(statuses(id)).last().isEqualTo("PROPOSED");
        assertThat(version(id)).isEqualTo(version);

        // 상대의 횟수는 따로 센다
        withdraw(id, propose(id, LENDER, 200, 1).offer().offerId(), LENDER);
    }

    @Test
    void 이미_답했거나_내_제안이_아니면_거둘_수_없다() {
        long id = negotiating();
        long first = propose(id, BORROWER, 100, 1).offer().offerId();
        int version = version(id);
        assertError(() -> negotiationTransaction.withdraw(id, first, STRANGER, version), CommonErrorCode.NOT_PARTY);
        assertError(() -> negotiationTransaction.withdraw(id, first, LENDER, version), CommonErrorCode.INVALID_STATE);
        assertError(() -> negotiationTransaction.withdraw(id, first + 1000, BORROWER, version), CommonErrorCode.INVALID_STATE);
        assertError(() -> negotiationTransaction.withdraw(id, first, BORROWER, version - 1), ContractErrorCode.VERSION_CONFLICT);

        propose(id, LENDER, 200, 1);
        assertError(() -> withdraw(id, first, BORROWER), CommonErrorCode.INVALID_STATE);
        long second = (long) offers(id).getLast().get("sn");
        jdbc.update("update tb_ctrt_prp_d set crt_dt = date_sub(crt_dt, interval 24 hour)");
        assertError(() -> withdraw(id, second, LENDER), CommonErrorCode.INVALID_STATE);
        assertThat(statuses(id)).containsExactly("COUNTERED", "PROPOSED");
    }

    @Test
    void 거두는_중에_상대가_역제안하면_역제안이_거절된다() {
        long id = negotiating();
        long first = propose(id, BORROWER, 100, 1).offer().offerId();
        int version = version(id);

        assertWaitsThenRejected(() -> negotiationTransaction.withdraw(id, first, BORROWER, version),
                () -> propose(id, LENDER, terms(version, 200, 1, null), null), ContractErrorCode.VERSION_CONFLICT);

        assertThat(statuses(id)).containsExactly("WITHDRAWN");
    }

    // 합의(API-CTR-18)

    @Test
    void 합의하면_조건과_문서번호와_버전이_한_번에_남고_서명_단계가_된다(CapturedOutput output) {
        long id = negotiating();
        long offerId = propose(id, BORROWER, 300_000, 3).offer().offerId();
        var request = new OfferAgreeRequest(version(id), offerId);

        Agreement agreement = negotiationTransaction.checkAgree(id, LENDER, request);
        // 원문을 만들기 전에는 계약에 아무것도 남기지 않는다
        assertThat(contract(id)).containsEntry("doc_no", null).containsEntry("inst_cnt", 1).containsEntry("ver", 2);
        assertThat(agreement.contractNo()).matches("L-\\d{8}-\\d{4,}").endsWith("-%04d".formatted(id));
        assertThat(negotiationTransaction.checkAgree(id, LENDER, request)).isEqualTo(agreement);

        OfferAgreeResponse agreed = negotiationTransaction.agree(id, LENDER, request, agreement, HASH);

        assertThat(agreed.status()).isEqualTo(ContractStatus.SIGNING);
        assertThat(agreed.summary().amount()).isEqualTo(300_000);
        assertThat(contract(id)).containsEntry("stts_cd", "SIGNING").containsEntry("ver", 3)
                .containsEntry("doc_no", agreement.contractNo()).containsEntry("prn_amt", 300_000L)
                .containsEntry("dudt_ymd", java.sql.Date.valueOf(DUE.plusMonths(2)))
                .containsEntry("rpmt_type_cd", "INSTALLMENT").containsEntry("inst_cnt", 3);
        assertThat(statuses(id)).containsExactly("ACCEPTED");
        Map<String, Object> saved = jdbc.queryForMap("select * from tb_ctrt_ver_d");
        assertThat(saved).containsEntry("ver_no", 1).containsEntry("chg_type_cd", "INITIAL")
                .containsEntry("ver_doc_no", agreement.contractNo()).containsEntry("doc_hash", HASH)
                .containsEntry("bss_prp_sn", offerId);
        assertThat(versionRepository.findByContractIdAndVersion(id, 1).orElseThrow().getTerms().installments())
                .hasSize(3).last().isEqualTo(new ContractVersion.Installment(3, DUE.plusMonths(2), 100_000));
        assertThat((String) saved.get("cnd_cn")).contains("\"" + DUE + "\"");
        assertThat((String) lastEvent().get("telgm_cn")).startsWith("{\"type\":\"AGREED\"")
                .contains("\"version\":3,\"targetUserIds\":[2]");
        assertThat(jdbc.queryForMap("select * from tb_ctrt_stts_hstry_l order by sn desc limit 1"))
                .containsEntry("bfr_stts_cd", "NEGOTIATING").containsEntry("aftr_stts_cd", "SIGNING")
                .containsEntry("actr_sn", LENDER);
        assertThat(output).doesNotContain("300000").doesNotContain(HASH);
    }

    @Test
    void 한_번에_갚는_합의와_서명_단계에서_그만두기() {
        long id = agreed();
        assertThat(contract(id)).containsEntry("rpmt_type_cd", "LUMP_SUM").containsEntry("inst_cnt", 1);

        end(id, BORROWER, EndReason.QUIT);

        assertThat(contract(id)).containsEntry("stts_cd", "ENDED").containsEntry("prn_amt", 100L);
        assertThat(statuses(id)).containsExactly("ACCEPTED");
        assertThat(count("tb_ctrt_ver_d")).isEqualTo(1);
        assertEnded(id, "SIGNING", BORROWER, LENDER);
    }

    @Test
    void 두_사람이_서명을_마치면_그만둘_수_없다() {
        long id = agreed();
        jdbc.update("update tb_ctrt_m set stts_cd = 'CONCLUDED', now_ver_no = 1 where sn = ?", id);

        assertError(() -> end(id, BORROWER, EndReason.QUIT), CommonErrorCode.INVALID_STATE);
        assertError(() -> end(id, LENDER, EndReason.PEER_DENIED), CommonErrorCode.INVALID_STATE);
    }

    @Test
    void 답할_차례인_마지막_제안에만_합의할_수_있다() {
        long id = negotiating();
        assertError(() -> checkAgree(id, BORROWER, 1), CommonErrorCode.INVALID_STATE);
        long first = propose(id, BORROWER, 100, 1).offer().offerId();

        assertError(() -> checkAgree(id + 1000, LENDER, first, 2), ContractErrorCode.CONTRACT_NOT_FOUND);
        assertError(() -> checkAgree(id, STRANGER, first), CommonErrorCode.NOT_PARTY);
        assertError(() -> checkAgree(id, BORROWER, first), CommonErrorCode.INVALID_STATE);
        assertError(() -> checkAgree(id, LENDER, first, 1), ContractErrorCode.VERSION_CONFLICT);
        assertError(() -> checkAgree(id, LENDER, first + 1000), ContractErrorCode.VERSION_CONFLICT);

        assertThat(contract(id)).containsEntry("stts_cd", "NEGOTIATING");
    }

    @Test
    void 기한은_원문을_만들기_전에만_보고_만드는_동안_지나면_받는다() {
        long id = negotiating();
        long offerId = propose(id, BORROWER, 100, 1).offer().offerId();
        var request = new OfferAgreeRequest(version(id), offerId);
        Agreement agreement = negotiationTransaction.checkAgree(id, LENDER, request);
        jdbc.update("update tb_ctrt_prp_d set crt_dt = date_sub(crt_dt, interval 24 hour)");

        assertError(() -> negotiationTransaction.checkAgree(id, LENDER, request), CommonErrorCode.INVALID_STATE);
        assertThat(negotiationTransaction.agree(id, LENDER, request, agreement, HASH).status())
                .isEqualTo(ContractStatus.SIGNING);
    }

    @Test
    void 첫_회차가_오늘이면_합의할_수_없고_날짜를_고쳐_역제안할_수_있다() {
        long id = negotiating();
        long offerId = propose(id, BORROWER, 200, 2).offer().offerId();
        var request = new OfferAgreeRequest(version(id), offerId);
        Agreement before = negotiationTransaction.checkAgree(id, LENDER, request);
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Seoul"));
        jdbc.update("update tb_prp_inst_d set dudt_ymd = ? where prp_sn = ? and inst_no = 1", today, offerId);

        assertError(() -> negotiationTransaction.checkAgree(id, LENDER, request), ContractErrorCode.OFFER_DATE_PASSED);
        // 원문을 만드는 동안 자정이 지난 경우
        var terms = new OfferTermsResponse(200, DUE,
                List.of(new OfferTermsResponse.Installment(1, today, 100), new OfferTermsResponse.Installment(2, DUE, 100)));
        var late = new Agreement(LENDER, BORROWER, before.contractNo(), terms);
        assertError(() -> negotiationTransaction.agree(id, LENDER, request, late, HASH),
                ContractErrorCode.OFFER_DATE_PASSED);

        assertThat(contract(id)).containsEntry("stts_cd", "NEGOTIATING").containsEntry("doc_no", null)
                .containsEntry("ver", request.version());
        assertThat(statuses(id)).containsExactly("PROPOSED");
        propose(id, LENDER, 200, 1);
        assertThat(statuses(id)).containsExactly("COUNTERED", "PROPOSED");
    }

    @Test
    void 원문을_만드는_동안_상대가_거두거나_끝내면_합의를_저장하지_않는다() {
        long id = negotiating();
        long offerId = propose(id, BORROWER, 100, 1).offer().offerId();
        var request = new OfferAgreeRequest(version(id), offerId);
        Agreement agreement = negotiationTransaction.checkAgree(id, LENDER, request);

        withdraw(id, offerId, BORROWER);
        assertError(() -> negotiationTransaction.agree(id, LENDER, request, agreement, HASH),
                ContractErrorCode.VERSION_CONFLICT);
        end(id, BORROWER, EndReason.QUIT);
        assertError(() -> negotiationTransaction.agree(id, LENDER, request, agreement, HASH),
                CommonErrorCode.INVALID_STATE);

        assertThat(count("tb_ctrt_ver_d")).isZero();
        assertThat(contract(id)).containsEntry("doc_no", null);
    }

    @Test
    void 합의를_동시에_두_번_누르면_한_번만_저장된다() {
        long id = negotiating();
        long offerId = propose(id, BORROWER, 100, 1).offer().offerId();
        var request = new OfferAgreeRequest(version(id), offerId);
        Agreement agreement = negotiationTransaction.checkAgree(id, LENDER, request);

        assertWaitsThenRejected(() -> negotiationTransaction.agree(id, LENDER, request, agreement, HASH),
                () -> negotiationTransaction.agree(id, LENDER, request, agreement, HASH), CommonErrorCode.INVALID_STATE);

        assertThat(count("tb_ctrt_ver_d")).isEqualTo(1);
    }

    // 끝내기(API-CTR-19)

    @Test
    void 받은_제안을_거절하면_제안과_협상이_함께_끝난다() {
        long id = negotiating();
        propose(id, BORROWER, 100, 1);

        ContractEndResponse ended = negotiationTransaction.end(id, LENDER, EndReason.REJECTED, version(id));

        assertThat(ended).isEqualTo(new ContractEndResponse(ContractStatus.ENDED, EndReason.REJECTED));
        assertThat(contract(id)).containsEntry("stts_cd", "ENDED").containsEntry("end_rsn_cd", "REJECTED")
                .containsEntry("ver", 3);
        assertThat(statuses(id)).containsExactly("REJECTED");
        assertEnded(id, "NEGOTIATING", LENDER, BORROWER);
        assertError(() -> negotiationTransaction.end(id, LENDER, EndReason.QUIT, null), CommonErrorCode.INVALID_STATE);
    }

    @Test
    void 거절은_답할_차례이고_version이_맞을_때만_된다() {
        long id = negotiating();
        assertError(() -> end(id, BORROWER, EndReason.REJECTED), CommonErrorCode.INVALID_STATE);
        propose(id, BORROWER, 100, 1);

        assertError(() -> end(id, BORROWER, EndReason.REJECTED), CommonErrorCode.INVALID_STATE);
        assertError(() -> end(id, STRANGER, EndReason.REJECTED), CommonErrorCode.NOT_PARTY);
        assertError(() -> negotiationTransaction.end(id, LENDER, EndReason.REJECTED, 1), ContractErrorCode.VERSION_CONFLICT);
        jdbc.update("update tb_ctrt_prp_d set crt_dt = date_sub(crt_dt, interval 24 hour)");
        assertError(() -> end(id, LENDER, EndReason.REJECTED), CommonErrorCode.INVALID_STATE);

        assertThat(contract(id)).containsEntry("stts_cd", "NEGOTIATING");
        assertThat(statuses(id)).containsExactly("PROPOSED");
    }

    @ParameterizedTest
    @CsvSource({"PEER_DENIED, 1, 2", "PEER_DENIED, 2, 1", "QUIT, 1, 2", "QUIT, 2, 1"})
    void 모르는_사람과_그만두기는_차례와_기한에_상관없이_끝낸다(EndReason reason, long actor, long peer) {
        long id = negotiating();
        propose(id, BORROWER, 100, 1);
        jdbc.update("update tb_ctrt_prp_d set crt_dt = date_sub(crt_dt, interval 24 hour)");
        assertError(() -> end(id, STRANGER, reason), CommonErrorCode.NOT_PARTY);

        assertThat(negotiationTransaction.end(id, actor, reason, null).endReason()).isEqualTo(reason);

        // 상대가 이미 본 제안이라 상태를 바꾸지 않는다
        assertThat(statuses(id)).containsExactly("PROPOSED");
        assertEnded(id, "NEGOTIATING", actor, peer);
    }

    @Test
    void 연결_단계에서는_끝낼_수_없다() {
        long id = connectTransaction.sendInvite(LENDER, PartyRole.LENDER, BORROWER, null).contractId();

        assertError(() -> end(id, LENDER, EndReason.QUIT), CommonErrorCode.INVALID_STATE);
    }

    @Test
    void 두_사람이_동시에_그만두면_한_번만_끝난다() {
        long id = negotiating();
        assertWaitsThenRejected(() -> end(id, LENDER, EndReason.QUIT),
                () -> negotiationTransaction.end(id, BORROWER, EndReason.QUIT, null), CommonErrorCode.INVALID_STATE);

        assertEnded(id, "NEGOTIATING", LENDER, BORROWER);
    }

    // 도움 메서드

    /** 초대를 수락해 협상이 시작된 계약. version은 1이다 */
    private long negotiating() {
        long id = connectTransaction.sendInvite(LENDER, PartyRole.LENDER, BORROWER, null).contractId();
        connectTransaction.openInvite(id, BORROWER);
        connectTransaction.acceptInvite(id, BORROWER, "device-2");
        return id;
    }

    /** 100원을 한 번에 갚기로 합의한 계약 */
    private long agreed() {
        long id = negotiating();
        var request = new OfferAgreeRequest(2, propose(id, BORROWER, 100, 1).offer().offerId());
        negotiationTransaction.agree(id, LENDER, request, negotiationTransaction.checkAgree(id, LENDER, request), HASH);
        return id;
    }

    private void checkAgree(long id, long userId, long offerId) {
        checkAgree(id, userId, offerId, version(id));
    }

    private void checkAgree(long id, long userId, long offerId, int version) {
        negotiationTransaction.checkAgree(id, userId, new OfferAgreeRequest(version, offerId));
    }

    /** 빌리는 사람부터 번갈아 제안한다 */
    private void proposeInTurn(long id, int count) {
        for (int i = 0; i < count; i++) {
            propose(id, i % 2 == 0 ? BORROWER : LENDER, 100 + i, 1);
        }
    }

    private OfferProposeResponse propose(long id, long userId, long amount, int installments) {
        return propose(id, userId, terms(version(id), amount, installments, null), null);
    }

    private OfferProposeResponse propose(
            long id, long userId, OfferProposeRequest request, String nameMasked) {
        return negotiationTransaction.propose(id, userId, request, nameMasked);
    }

    private OfferWithdrawResponse withdraw(long id, long offerId, long userId) {
        return negotiationTransaction.withdraw(id, offerId, userId, version(id));
    }

    private ContractEndResponse end(long id, long userId, EndReason reason) {
        return negotiationTransaction.end(id, userId, reason, version(id));
    }

    private static OfferProposeRequest terms(int version, long amount, int count, String message) {
        List<OfferProposeRequest.Installment> items = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            items.add(new OfferProposeRequest.Installment(i, DUE.plusMonths(i - 1), amount / count));
        }
        return new OfferProposeRequest(version, amount, items.getLast().dueDate(), items, message);
    }

    /** 협상이 끝난 기록과 신호, 원문을 지우라는 이벤트가 같은 시각으로 남는다 */
    private void assertEnded(long id, String from, long actor, long peer) {
        Map<String, Object> history = jdbc.queryForMap(
                "select * from tb_ctrt_stts_hstry_l where ctrt_sn = ? order by sn desc limit 1", id);
        assertThat(history).containsEntry("bfr_stts_cd", from).containsEntry("aftr_stts_cd", "ENDED")
                .containsEntry("actr_sn", actor);
        List<Map<String, Object>> events = jdbc.queryForList("select * from tb_otbx_evt_t order by sn desc limit 2");
        assertThat((String) events.get(1).get("telgm_cn")).startsWith("{\"type\":\"ENDED\"")
                .contains("\"version\":" + version(id)).contains("\"targetUserIds\":[" + peer + "]");
        assertThat(events.get(0)).containsEntry("evt_type_cd", "contract-ended").containsEntry("telgm_cn",
                "{\"contractId\":" + id + ",\"endedAt\":\"" + createdAt("tb_ctrt_stts_hstry_l", (long) history.get("sn")) + "\"}");
    }

    /** 미리 보는 것과 저장하는 것이 같은 기준으로 거절한다 */
    private void assertProposeRejected(long id, long userId, int version, ErrorCode code) {
        OfferProposeRequest request = terms(version, 100, 1, null);
        assertError(() -> negotiationTransaction.checkPropose(id, userId, request), code);
        assertError(() -> propose(id, userId, request, null), code);
    }

    /** 먼저 온 요청이 커밋하기 전에 다음 요청이 온다 */
    private void assertWaitsThenRejected(Runnable first, Supplier<Object> second, ErrorCode code) {
        CompletableFuture<Object> waiting = transaction.execute(status -> {
            first.run();
            CompletableFuture<Object> started = CompletableFuture.supplyAsync(second);
            assertThat(started).failsWithin(Duration.ofMillis(500)).withThrowableOfType(TimeoutException.class);
            return started;
        });
        assertThat(waiting).failsWithin(10, TimeUnit.SECONDS).withThrowableOfType(ExecutionException.class)
                .havingCause().isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(code));
    }

    private static void assertError(ThrowingCallable call, ErrorCode code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(code));
    }

    private int version(long id) {
        return (int) contract(id).get("ver");
    }

    private Map<String, Object> contract(long id) {
        return jdbc.queryForMap("select * from tb_ctrt_m where sn = ?", id);
    }

    private List<Map<String, Object>> offers(long id) {
        return jdbc.queryForList("select * from tb_ctrt_prp_d where ctrt_sn = ? order by cycl_no", id);
    }

    private List<Object> statuses(long id) {
        return offers(id).stream().map(row -> row.get("stts_cd")).toList();
    }

    private Map<String, Object> lastEvent() {
        return jdbc.queryForMap("select * from tb_otbx_evt_t order by sn desc limit 1");
    }

    private int count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Integer.class);
    }

    private Instant createdAt(String table, long id) {
        return Instant.parse(jdbc.queryForObject(
                "select date_format(crt_dt, '%Y-%m-%dT%H:%i:%s.%fZ') from " + table + " where sn = ?", String.class, id));
    }
}
