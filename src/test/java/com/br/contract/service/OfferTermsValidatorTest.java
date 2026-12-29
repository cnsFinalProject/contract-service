package com.br.contract.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.br.common.error.ErrorResponse.FieldError;
import com.br.contract.dto.OfferProposeRequest;
import java.time.LocalDate;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class OfferTermsValidatorTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 29);

    private final OfferTermsValidator validator = new OfferTermsValidator(10_000_000);

    @Test
    void 내일_한_번에_갚는_조건과_상한_금액은_맞다() {
        assertThat(fields(terms(1, item(1, "2026-12-30", 1)))).isEmpty();
        assertThat(fields(terms(10_000_000, item(1, "2027-01-31", 10_000_000)))).isEmpty();
    }

    @Test
    void 말일로_이어지는_회차와_달을_건너뛴_회차는_맞다() {
        assertThat(fields(terms(300, item(1, "2026-12-31", 100), item(2, "2027-01-31", 100),
                item(3, "2027-02-28", 100)))).isEmpty();
        assertThat(fields(terms(200, item(1, "2027-01-31", 100), item(2, "2027-05-01", 100)))).isEmpty();
    }

    @Test
    void 원금은_1원부터_상한까지다() {
        assertThat(fields(terms(0, item(1, "2027-01-31", 1)))).containsExactly("amount");
        assertThat(fields(terms(10_000_001, item(1, "2027-01-31", 1)))).containsExactly("amount");
    }

    @Test
    void 오늘은_고를_수_없다() {
        assertThat(fields(terms(100, item(1, "2026-12-29", 100))))
                .containsExactly("dueDate", "installments[0].dueDate");
    }

    @Test
    void DB에_담을_수_없는_먼_날짜는_막는다() {
        var far = LocalDate.of(10_000, 1, 1);
        assertThat(fields(request(100, far, List.of(new OfferProposeRequest.Installment(1, far, 100L)))))
                .containsExactly("dueDate");
    }

    @Test
    void 회차는_1번부터_12번까지다() {
        assertThat(fields(request(100, TODAY.plusDays(1), List.of()))).containsExactly("installments");
        assertThat(fields(monthly(12))).isEmpty();
        assertThat(fields(monthly(13))).containsExactly("installments");
    }

    @Test
    void 회차_번호는_1부터_빠짐없이_이어진다() {
        assertThat(fields(terms(200, item(1, "2027-01-31", 100), item(1, "2027-02-28", 100))))
                .containsExactly("installments[1].seq");
        assertThat(fields(terms(200, item(1, "2027-01-31", 100), item(3, "2027-02-28", 100))))
                .containsExactly("installments[1].seq");
    }

    @Test
    void 같은_달에_두_번이거나_순서가_거꾸로면_막는다() {
        assertThat(fields(terms(200, item(1, "2027-01-01", 100), item(2, "2027-01-31", 100))))
                .containsExactly("installments[1].dueDate");
        assertThat(fields(terms(200, item(1, "2027-03-01", 100), item(2, "2027-02-01", 100))))
                .containsExactly("installments[1].dueDate");
    }

    @Test
    void 회차_금액은_1원부터이고_합이_원금과_같다() {
        assertThat(fields(terms(100, item(1, "2027-01-31", 100), item(2, "2027-02-28", 0))))
                .containsExactly("installments[1].amount");
        assertThat(fields(terms(300, item(1, "2027-01-31", 100), item(2, "2027-02-28", 100))))
                .containsExactly("installments");
        // 합이 long을 넘겨 원금과 같아지는 값도 회차 금액에서 막힌다
        assertThat(fields(terms(100, item(1, "2027-01-31", Long.MAX_VALUE), item(2, "2027-02-28", Long.MAX_VALUE))))
                .containsExactly("installments[0].amount", "installments[1].amount");
    }

    @Test
    void 마지막_회차는_갚을_기한과_같은_날이다() {
        assertThat(fields(request(100, LocalDate.of(2027, 2, 1), List.of(item(1, "2027-01-31", 100)))))
                .containsExactly("dueDate");
    }

    private List<String> fields(OfferProposeRequest request) {
        return validator.validate(request, TODAY).stream().map(FieldError::field).toList();
    }

    @Test
    void 보낼_말은_이모지도_한_글자로_세어_100자까지다() {
        assertThat(fields(message("😀".repeat(100)))).isEmpty();
        assertThat(fields(message("  " + "가".repeat(100) + "\n"))).isEmpty();
        assertThat(fields(message("가".repeat(101)))).containsExactly("message");
    }

    @Test
    void 공백뿐인_말은_안_쓴_것으로_본다() {
        assertThat(message(" \n ").message()).isNull();
        assertThat(message(" 안녕 ").message()).isEqualTo("안녕");
    }

    private static OfferProposeRequest message(String message) {
        var day = LocalDate.of(2027, 1, 31);
        return new OfferProposeRequest(1, 100L, day,
                List.of(new OfferProposeRequest.Installment(1, day, 100L)), message);
    }

    private static OfferProposeRequest request(long amount, LocalDate dueDate,
                                               List<OfferProposeRequest.Installment> items) {
        return new OfferProposeRequest(1, amount, dueDate, items, null);
    }

    /** 갚을 기한을 마지막 회차 날짜로 맞춘 조건 */
    private static OfferProposeRequest terms(long amount, OfferProposeRequest.Installment... items) {
        return request(amount, items[items.length - 1].dueDate(), List.of(items));
    }

    private static OfferProposeRequest monthly(int count) {
        return terms(count, IntStream.rangeClosed(1, count)
                .mapToObj(seq -> new OfferProposeRequest.Installment(seq, TODAY.plusMonths(seq), 1L))
                .toArray(OfferProposeRequest.Installment[]::new));
    }

    private static OfferProposeRequest.Installment item(int seq, String dueDate, long amount) {
        return new OfferProposeRequest.Installment(seq, LocalDate.parse(dueDate), amount);
    }
}
