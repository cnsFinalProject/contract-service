package com.br.contract.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.br.contract.entity.ChangeRequest;
import com.br.contract.entity.ChangeType;
import com.br.contract.entity.ScheduleItem;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ChangeHistoryTest {

    private static final long LENDER = 1L;
    private static final long BORROWER = 2L;
    private static final LocalDate TODAY = LocalDate.now(ZoneId.of("Asia/Seoul"));
    private static final ScheduleItem FIRST = new ScheduleItem("1", TODAY.minusDays(20), 30_000);
    private static final ScheduleItem SECOND = new ScheduleItem("2", TODAY.plusDays(10), 60_000);
    private static final ScheduleItem THIRD = new ScheduleItem("3", TODAY.plusDays(40), 60_000);

    @Test
    void 바꾸기_전_표에는_요청에_담긴_회차만_남는다() {
        ChangeRequest request = split(BORROWER, 1, 1);
        ChangeHistory history = new ChangeHistory(List.of(request), List.of(FIRST, SECOND, THIRD), Set.of());

        assertThat(history.before(request)).containsExactly(SECOND, THIRD);
    }

    @Test
    void 거절되면_바꾸려던_회차의_원래_날_전날까지_다시_보낼_수_있다() {
        ChangeRequest request = split(BORROWER, 1, 1);
        request.reject("DATE", null, Instant.now());
        ChangeHistory history = new ChangeHistory(List.of(request), List.of(FIRST, SECOND, THIRD), Set.of());

        assertThat(history.reproposeUntil(request)).isEqualTo(SECOND.dueDate().minusDays(1));
        assertThat(history.nextChangeNo(BORROWER)).isEqualTo(1);
        assertThat(history.nextRequestNo(BORROWER)).isEqualTo(2);
    }

    @Test
    void 상대가_보내면_새_변경이다() {
        ChangeRequest request = split(BORROWER, 1, 1);
        request.withdraw(Instant.now());
        ChangeHistory history = new ChangeHistory(List.of(request), List.of(FIRST, SECOND, THIRD), Set.of());

        assertThat(history.nextChangeNo(LENDER)).isEqualTo(2);
        assertThat(history.nextRequestNo(LENDER)).isEqualTo(1);
    }

    @Test
    void 다시_보낼_수_있는_날이_지나면_새_변경이다() {
        ScheduleItem dueToday = new ScheduleItem("2", TODAY, 60_000);
        ChangeRequest request = split(BORROWER, 1, 1);
        request.reject(null, null, Instant.now());
        ChangeHistory history = new ChangeHistory(List.of(request), List.of(dueToday, THIRD), Set.of());

        assertThat(history.reproposeUntil(request)).isNull();
        assertThat(history.nextChangeNo(BORROWER)).isEqualTo(2);
        assertThat(history.nextRequestNo(BORROWER)).isEqualTo(1);
    }

    @Test
    void 세_번째_요청까지_거절되면_새_변경이다() {
        ChangeRequest request = split(BORROWER, 1, 3);
        request.reject(null, null, Instant.now());
        ChangeHistory history = new ChangeHistory(List.of(request), List.of(FIRST, SECOND, THIRD), Set.of());

        assertThat(history.reproposeUntil(request)).isNull();
        assertThat(history.nextChangeNo(BORROWER)).isEqualTo(2);
        assertThat(history.nextRequestNo(BORROWER)).isEqualTo(1);
    }

    /** 2회차만 둘로 나누고 3회차는 그대로 둔다 */
    private static ChangeRequest split(long requesterId, int changeNo, int requestNo) {
        return ChangeRequest.propose(10L, requesterId, changeNo, requestNo, ChangeType.SPLIT,
                List.of(new ScheduleItem("2-1", TODAY.plusDays(10), 30_000),
                        new ScheduleItem("2-2", TODAY.plusDays(25), 30_000), THIRD),
                null, null, null, Instant.now());
    }
}
