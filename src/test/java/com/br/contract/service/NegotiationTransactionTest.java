package com.br.contract.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.br.common.error.BusinessException;
import com.br.common.error.CommonErrorCode;
import com.br.common.error.ErrorCode;
import com.br.common.event.EventPublisher;
import com.br.contract.TestcontainersConfiguration;
import com.br.contract.dto.OfferProposeRequest;
import com.br.contract.dto.OfferProposeResponse;
import com.br.contract.dto.OfferResponse;
import com.br.contract.entity.ConnectMethod;
import com.br.contract.entity.OfferStatus;
import com.br.contract.entity.PartyRole;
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
import java.util.function.Supplier;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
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
    private static final LocalDate DUE = LocalDate.now().plusYears(1).withDayOfMonth(28);

    @Autowired
    private ConnectTransaction connectTransaction;

    @Autowired
    private NegotiationTransaction negotiationTransaction;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private TransactionTemplate transaction;

    @AfterEach
    void 만든_행을_지운다() {
        for (String table : new String[] {"tb_otbx_evt_t", "tb_ctrt_stts_hstry_l", "tb_prp_inst_d", "tb_ctrt_prp_d",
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

    // 도움 메서드

    /** 초대를 수락해 협상이 시작된 계약. version은 1이다 */
    private long negotiating() {
        long id = connectTransaction.sendInvite(LENDER, PartyRole.LENDER, BORROWER, null).contractId();
        connectTransaction.openInvite(id, BORROWER);
        connectTransaction.acceptInvite(id, BORROWER, "device-2");
        return id;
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

    private static OfferProposeRequest terms(int version, long amount, int count, String message) {
        List<OfferProposeRequest.Installment> items = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            items.add(new OfferProposeRequest.Installment(i, DUE.plusMonths(i - 1), amount / count));
        }
        return new OfferProposeRequest(version, amount, items.getLast().dueDate(), items, message);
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
