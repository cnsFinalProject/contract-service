package com.br.contract.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.br.contract.dto.MyAction;
import com.br.contract.dto.OfferTermsResponse;
import com.br.contract.entity.Offer;
import com.br.contract.entity.OfferStatus;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.test.util.ReflectionTestUtils;

class NegotiationCalculatorTest {

    private static final Long LENDER = 1L;
    private static final Long BORROWER = 2L;
    private static final Instant STARTED = Instant.parse("2026-12-29T01:00:00.123Z");
    private static final Instant SENT = Instant.parse("2026-12-29T02:00:00.123456Z");
    private static final Instant ANSWERED = Instant.parse("2026-12-29T03:00:00.123Z");
    private static final LocalDate DUE = LocalDate.of(2027, 3, 5);

    private final List<Offer> offers = new ArrayList<>();

    @Test
    void 첫_제안_전에는_빌리는_사람이_쓰고_협상이_시작된_때부터_24시간이다() {
        var calculator = calculator();

        assertThat(calculator.latest()).isNull();
        assertThat(calculator.turnUserId()).isEqualTo(BORROWER);
        assertThat(calculator.myActionOf(BORROWER)).isEqualTo(MyAction.PROPOSE);
        assertThat(calculator.myActionOf(LENDER)).isEqualTo(MyAction.WAIT_OFFER);
        assertThat(calculator.turnExpiresAt()).isEqualTo(Instant.parse("2026-12-30T01:00:00.123Z"));
        assertThat(calculator.counterRemaining()).isEqualTo(5);
        assertThat(calculator.nextIsCounter()).isFalse();
        assertThat(calculator.nextSequence()).isEqualTo(1);
    }

    @Test
    void 제안을_보내면_받은_사람이_답할_차례이고_보낸_때부터_24시간이다() {
        add(BORROWER, OfferStatus.PROPOSED);
        var calculator = calculator();

        assertThat(calculator.turnUserId()).isEqualTo(LENDER);
        assertThat(calculator.myActionOf(LENDER)).isEqualTo(MyAction.RESPOND_OFFER);
        assertThat(calculator.myActionOf(BORROWER)).isEqualTo(MyAction.WAIT_OFFER);
        // DB에서 다시 읽은 값과 같게 밀리초까지다
        assertThat(calculator.turnExpiresAt()).isEqualTo(Instant.parse("2026-12-30T02:00:00.123Z"));
        assertThat(calculator.counterRemaining()).isEqualTo(5);
        assertThat(calculator.nextIsCounter()).isTrue();
    }

    @Test
    void 제안을_거두면_거둔_사람이_다시_쓰고_거둔_때부터_24시간이다() {
        add(BORROWER, OfferStatus.COUNTERED);
        add(LENDER, OfferStatus.WITHDRAWN);
        var calculator = calculator();

        assertThat(calculator.turnUserId()).isEqualTo(LENDER);
        assertThat(calculator.myActionOf(LENDER)).isEqualTo(MyAction.PROPOSE);
        assertThat(calculator.myActionOf(BORROWER)).isEqualTo(MyAction.WAIT_OFFER);
        assertThat(calculator.turnExpiresAt()).isEqualTo(Instant.parse("2026-12-30T03:00:00.123Z"));
    }

    @ParameterizedTest
    @EnumSource(value = OfferStatus.class, names = {"REJECTED", "EXPIRED"})
    void 끝난_협상은_답할_차례였던_사람을_알려_주고_기한은_없다(OfferStatus last) {
        add(BORROWER, last);
        var calculator = calculator();

        assertThat(calculator.turnUserId()).isEqualTo(LENDER);
        assertThat(calculator.turnExpiresAt()).isNull();
    }

    @Test
    void 합의하면_누구의_차례도_아니다() {
        add(BORROWER, OfferStatus.ACCEPTED);
        var calculator = calculator();

        assertThat(calculator.turnUserId()).isNull();
        assertThat(calculator.turnExpiresAt()).isNull();
    }

    @Test
    void 거둔_제안은_역제안_횟수에_세지_않는다() {
        add(BORROWER, OfferStatus.WITHDRAWN);
        assertThat(calculator().nextIsCounter()).isFalse();
        assertThat(calculator().counterRemaining()).isEqualTo(5);

        add(BORROWER, OfferStatus.COUNTERED);
        add(LENDER, OfferStatus.COUNTERED);
        add(BORROWER, OfferStatus.COUNTERED);
        add(LENDER, OfferStatus.COUNTERED);
        add(BORROWER, OfferStatus.COUNTERED);
        assertThat(calculator().counterRemaining()).isEqualTo(1);

        // 5번째 역제안을 거두면 한 번이 돌아온다
        add(LENDER, OfferStatus.WITHDRAWN);
        assertThat(calculator().counterRemaining()).isEqualTo(1);

        add(LENDER, OfferStatus.PROPOSED);
        assertThat(calculator().counterRemaining()).isZero();
    }

    @Test
    void 거두기는_한_사람당_3번이고_상대가_거둔_것은_세지_않는다() {
        add(BORROWER, OfferStatus.WITHDRAWN);
        add(BORROWER, OfferStatus.WITHDRAWN);
        add(BORROWER, OfferStatus.COUNTERED);
        assertThat(calculator().withdrawRemaining(BORROWER)).isEqualTo(1);
        assertThat(calculator().withdrawRemaining(LENDER)).isEqualTo(3);

        add(LENDER, OfferStatus.COUNTERED);
        add(BORROWER, OfferStatus.WITHDRAWN);
        assertThat(calculator().withdrawRemaining(BORROWER)).isZero();
        assertThat(calculator().withdrawRemaining(LENDER)).isEqualTo(3);
    }

    @Test
    void 차수와_앞_제안은_거둔_제안을_건너뛴다() {
        Offer first = add(BORROWER, OfferStatus.COUNTERED);
        Offer withdrawn = add(LENDER, OfferStatus.WITHDRAWN);
        Offer second = add(LENDER, OfferStatus.PROPOSED);
        var calculator = calculator();

        assertThat(calculator.roundOf(first)).isEqualTo(1);
        assertThat(calculator.roundOf(withdrawn)).isEqualTo(2);
        assertThat(calculator.roundOf(second)).isEqualTo(2);
        assertThat(calculator.previousOf(first)).isNull();
        assertThat(calculator.previousOf(second)).isSameAs(first);
        assertThat(calculator.nextSequence()).isEqualTo(4);
    }

    @Test
    void 바뀐_칸은_0부터_세고_회차_수가_다르면_한_번만_적는다() {
        var before = new OfferTermsResponse(300_000, DUE, List.of(
                item(1, DUE.minusMonths(1), 100_000), item(2, DUE, 200_000)));

        assertThat(NegotiationCalculator.changedFields(null, before)).isEmpty();
        assertThat(NegotiationCalculator.changedFields(before, before)).isEmpty();
        assertThat(NegotiationCalculator.changedFields(before, new OfferTermsResponse(400_000, DUE.plusDays(1), List.of(
                item(1, DUE.minusMonths(1), 200_000), item(2, DUE.plusDays(1), 200_000)))))
                .containsExactly("amount", "dueDate", "installments[0].amount", "installments[1].dueDate");
        assertThat(NegotiationCalculator.changedFields(before, new OfferTermsResponse(300_000, DUE, List.of(item(1, DUE, 300_000)))))
                .containsExactly("installments");
    }

    private NegotiationCalculator calculator() {
        return new NegotiationCalculator(LENDER, BORROWER, STARTED, List.copyOf(offers));
    }

    private Offer add(Long proposerId, OfferStatus status) {
        Offer offer = Offer.propose(7L, offers.size() + 1, proposerId, 300_000, DUE, 1, null);
        ReflectionTestUtils.setField(offer, "status", status);
        ReflectionTestUtils.setField(offer, "createdAt", SENT);
        ReflectionTestUtils.setField(offer, "updatedAt", ANSWERED);
        offers.add(offer);
        return offer;
    }

    private static OfferTermsResponse.Installment item(int seq, LocalDate dueDate, long amount) {
        return new OfferTermsResponse.Installment(seq, dueDate, amount);
    }
}
