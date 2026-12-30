package com.br.contract.service;

import com.br.common.error.ErrorResponse.FieldError;
import com.br.contract.dto.OfferProposeRequest;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 제안한 조건 검사(API-CTR-15 TERMS_INVALID). 앱도 같은 규칙으로 먼저 막는다 */
@Component
class OfferTermsValidator {

    private static final int INSTALLMENT_MAX = 12;

    private static final int MESSAGE_MAX = 100;

    /** DB DATE와 차용증이 다룰 수 있는 마지막 해 */
    private static final int YEAR_MAX = 9999;

    private final long amountMax;

    /** @param amountMax 원금과 회차 금액의 상한. 하루에 보낼 수 있는 돈과 같다 */
    OfferTermsValidator(@Value("${br.change.daily-transfer-limit}") long amountMax) {
        this.amountMax = amountMax;
    }

    /**
     * @param today 한국 날짜
     * @return 틀린 칸. 모두 맞으면 빈 목록
     */
    List<FieldError> validate(OfferProposeRequest request, LocalDate today) {
        List<FieldError> errors = new ArrayList<>();
        if (outOfRange(request.amount())) {
            errors.add(new FieldError("amount", "1원부터 " + amountMax + "원까지 쓸 수 있어요."));
        }
        if (!request.dueDate().isAfter(today) || request.dueDate().getYear() > YEAR_MAX) {
            errors.add(new FieldError("dueDate", "내일부터 고를 수 있어요."));
        }
        List<OfferProposeRequest.Installment> items = request.installments();
        if (items.isEmpty() || items.size() > INSTALLMENT_MAX) {
            errors.add(new FieldError("installments", "1번부터 " + INSTALLMENT_MAX + "번까지 나눌 수 있어요."));
            return errors; // 회차가 없거나 너무 많으면 하나씩 보지 않는다
        }
        validateEach(items, today, errors);
        if (errors.isEmpty()) {
            validateTotals(request, errors);
        }
        // 앱과 DB가 세는 대로 이모지도 한 글자로 센다
        String message = request.message();
        if (message != null && message.codePointCount(0, message.length()) > MESSAGE_MAX) {
            errors.add(new FieldError("message", MESSAGE_MAX + "자까지 쓸 수 있어요."));
        }
        return errors;
    }

    private void validateEach(List<OfferProposeRequest.Installment> items, LocalDate today, List<FieldError> errors) {
        LocalDate previous = null;
        for (int i = 0; i < items.size(); i++) {
            OfferProposeRequest.Installment item = items.get(i);
            String field = "installments[" + i + "]";
            if (item.seq() != i + 1) {
                errors.add(new FieldError(field + ".seq", "회차 번호는 1부터 차례대로예요."));
            }
            if (outOfRange(item.amount())) {
                errors.add(new FieldError(field + ".amount", "1원부터 " + amountMax + "원까지 쓸 수 있어요."));
            }
            if (!item.dueDate().isAfter(today)) {
                errors.add(new FieldError(field + ".dueDate", "내일부터 고를 수 있어요."));
            } else if (previous != null && !YearMonth.from(item.dueDate()).isAfter(YearMonth.from(previous))) {
                errors.add(new FieldError(field + ".dueDate", "한 달에 한 번, 앞 회차보다 뒤여야 해요."));
            }
            previous = item.dueDate();
        }
    }

    /** 칸마다 맞을 때만 본다. 금액이 모두 상한 안이라 합이 넘치지 않는다 */
    private static void validateTotals(OfferProposeRequest request, List<FieldError> errors) {
        long sum = request.installments().stream().mapToLong(OfferProposeRequest.Installment::amount).sum();
        if (sum != request.amount()) {
            errors.add(new FieldError("installments", "회차 금액을 모두 더하면 빌리는 돈과 같아야 해요."));
        }
        // 차용증에는 갚을 기한 칸이 따로 없어 마지막 회차 날짜가 기한이 된다
        if (!request.installments().getLast().dueDate().equals(request.dueDate())) {
            errors.add(new FieldError("dueDate", "마지막 회차 날짜와 같아야 해요."));
        }
    }

    private boolean outOfRange(long amount) {
        return amount < 1 || amount > amountMax;
    }
}
