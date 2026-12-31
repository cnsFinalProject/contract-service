package com.br.contract.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.br.common.error.BusinessException;
import com.br.contract.client.RemainingInstallmentsResponse;
import com.br.contract.client.TradeClient;
import com.br.contract.client.UserClient;
import com.br.contract.dto.UserSummaryResponse;
import com.br.contract.dto.BorrowedContractsResponse;
import com.br.contract.dto.ChangeValidateRequest;
import com.br.contract.dto.ChangeValidateResponse;
import com.br.contract.entity.ChangeRequest;
import com.br.contract.entity.ChangeStatus;
import com.br.contract.entity.ChangeType;
import com.br.contract.entity.Contract;
import com.br.contract.entity.ContractStatus;
import com.br.contract.entity.PartyRole;
import com.br.contract.entity.ScheduleItem;
import com.br.contract.repository.ChangeRequestRepository;
import com.br.contract.repository.ContractRepository;
import com.br.contract.repository.ContractVersionRepository;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.BeanUtils;
import org.springframework.test.util.ReflectionTestUtils;

class ChangeRequestServiceTest {

    private static final long CONTRACT = 10L;
    private static final long LENDER = 1L;
    private static final long BORROWER = 2L;
    private static final LocalDate TODAY = LocalDate.now(ZoneId.of("Asia/Seoul"));

    private final ContractRepository contracts = mock(ContractRepository.class);
    private final ChangeRequestRepository requests = mock(ChangeRequestRepository.class);
    private final UserClient users = mock(UserClient.class);
    private final TradeClient trade = mock(TradeClient.class);
    private final ChangeRequestService service =
            new ChangeRequestService(contracts, requests, mock(ContractVersionRepository.class), users, trade, 10_000_000L);

    @BeforeEach
    void 갚는_중이고_2회차와_3회차가_남은_계약() {
        when(contracts.findById(CONTRACT)).thenReturn(Optional.of(contract(CONTRACT, ContractStatus.REPAYING)));
        when(trade.getRemainingInstallments(CONTRACT)).thenReturn(remaining(300_000, null, "2", "3"));
    }

    @Test
    void 나누기와_미루기_모두_규칙에_맞으면_통과한다() {
        assertThat(validate(ChangeType.SPLIT, item("2-1", 0, 50_000), item("2-2", 10, 50_000),
                item("3", 30, 200_000))).isEqualTo(new ChangeValidateResponse(true, List.of()));
        assertThat(validate(ChangeType.POSTPONE, item("2", 7, 100_000), item("3", 30, 200_000)).valid()).isTrue();
    }

    @Test
    void 나눈_회차를_다시_나누면_그_이름_뒤에_번호를_붙인다() {
        when(trade.getRemainingInstallments(CONTRACT)).thenReturn(remaining(300_000, null, "2-1", "2-2"));

        assertThat(validate(ChangeType.SPLIT, item("2-1-1", 1, 100_000), item("2-1-2", 2, 100_000),
                item("2-2", 3, 100_000)).valid()).isTrue();
        // 어느 회차를 나눴는지 알 수 없는 이름
        assertInvalidSchedule(ChangeType.SPLIT, item("2-1", 1, 100_000), item("2-2", 2, 100_000),
                item("2-3", 3, 100_000));
        // 하나로는 나눈 게 아니고, 번호는 1부터 이어져야 한다
        assertInvalidSchedule(ChangeType.SPLIT, item("2-1-1", 1, 100_000), item("2-2", 2, 200_000));
        assertInvalidSchedule(ChangeType.SPLIT, item("2-1-1", 1, 100_000), item("2-1-3", 2, 100_000),
                item("2-2", 3, 100_000));
    }

    @Test
    void 날짜_미루기인데_원래_갚는_날보다_빨라지면_막는다() {
        when(trade.getRemainingInstallments(CONTRACT)).thenReturn(new RemainingInstallmentsResponse(300_000,
                List.of(new RemainingInstallmentsResponse.Item("2", TODAY.plusDays(10)),
                        new RemainingInstallmentsResponse.Item("3", TODAY.plusDays(30))), null));

        assertInvalidSchedule(ChangeType.POSTPONE, item("2", 9, 100_000), item("3", 30, 200_000));
        // 한 회차만 미루고 나머지는 그대로 두는 건 된다
        assertThat(validate(ChangeType.POSTPONE, item("2", 10, 100_000), item("3", 40, 200_000)).valid()).isTrue();
    }

    @Test
    void 나누기도_나누기_전_회차의_갚는_날보다_빨라지면_막는다() {
        when(trade.getRemainingInstallments(CONTRACT)).thenReturn(new RemainingInstallmentsResponse(300_000,
                List.of(new RemainingInstallmentsResponse.Item("2-1", TODAY.plusDays(10)),
                        new RemainingInstallmentsResponse.Item("3", TODAY.plusDays(30))), null));

        assertInvalidSchedule(ChangeType.SPLIT, item("2-1-1", 9, 50_000), item("2-1-2", 20, 50_000),
                item("3", 30, 200_000));
        // 나누지 않은 3회차만 앞당김
        assertInvalidSchedule(ChangeType.SPLIT, item("2-1-1", 10, 50_000), item("2-1-2", 20, 50_000),
                item("3", 29, 200_000));
        assertThat(validate(ChangeType.SPLIT, item("2-1-1", 10, 50_000), item("2-1-2", 20, 50_000),
                item("3", 30, 200_000)).valid()).isTrue();
    }

    @Test
    void 이미_나눈_회차는_번호까지_그대로_있어야_한다() {
        // 2-1은 끝났고 2-2와 2-3이 남은 계약
        when(trade.getRemainingInstallments(CONTRACT)).thenReturn(remaining(300_000, null, "2-2", "2-3"));

        assertThat(validate(ChangeType.POSTPONE, item("2-2", 1, 100_000), item("2-3", 2, 200_000)).valid()).isTrue();
        // 2-3이 빠지고 끝난 2-1이 들어옴
        assertInvalidSchedule(ChangeType.POSTPONE, item("2-1", 1, 100_000), item("2-2", 2, 200_000));
        assertInvalidSchedule(ChangeType.SPLIT, item("2-1", 1, 100_000), item("2-2", 2, 200_000));
    }

    @Test
    void 갚는_중이_아니면_trade를_부르지_않고_막는다() {
        when(contracts.findById(CONTRACT)).thenReturn(Optional.of(contract(CONTRACT, ContractStatus.COMPLETED)));

        assertThat(codes(postpone())).containsExactly("INVALID_STATE");
        verifyNoInteractions(trade);
    }

    @Test
    void 답을_기다리거나_서명을_기다리는_변경이_있으면_막는다() {
        history(request(1, 1, ChangeType.POSTPONE, LENDER, ChangeStatus.PENDING));
        assertThat(codes(postpone())).containsExactly("CHANGE_ALREADY_OPEN");

        history(request(1, 1, ChangeType.POSTPONE, BORROWER, ChangeStatus.ACCEPTED));
        assertThat(codes(postpone())).containsExactly("CHANGE_ALREADY_OPEN");

        history(request(1, 3, ChangeType.POSTPONE, BORROWER, ChangeStatus.PENDING));
        assertThat(codes(postpone())).containsExactly("CHANGE_ALREADY_OPEN", "REQUEST_LIMIT_EXCEEDED");
    }

    @Test
    void 수락된_변경이_세_번이면_변경도_나누기도_막는다() {
        history(request(1, 1, ChangeType.SPLIT, BORROWER, ChangeStatus.APPLIED),
                request(2, 1, ChangeType.SPLIT, BORROWER, ChangeStatus.APPLIED),
                request(3, 1, ChangeType.SPLIT, LENDER, ChangeStatus.APPLIED));

        assertThat(codes(postpone())).containsExactly("CHANGE_LIMIT_EXCEEDED");
        assertThat(codes(validate(ChangeType.SPLIT, item("2", 1, 100_000), item("3", 2, 200_000))))
                .containsExactly("CHANGE_LIMIT_EXCEEDED", "SPLIT_LIMIT_EXCEEDED");
    }

    @Test
    void 세_번째_요청까지_거절되거나_거둬지면_끝난_변경으로_보고_새로_센다() {
        history(request(1, 1, ChangeType.POSTPONE, BORROWER, ChangeStatus.REJECTED),
                request(1, 2, ChangeType.POSTPONE, BORROWER, ChangeStatus.WITHDRAWN),
                request(1, 3, ChangeType.POSTPONE, BORROWER, ChangeStatus.REJECTED));
        assertThat(validate(ChangeType.POSTPONE, item("2", 8, 100_000), item("3", 31, 200_000)).valid()).isTrue();

        history(request(1, 3, ChangeType.POSTPONE, BORROWER, ChangeStatus.WITHDRAWN));
        assertThat(validate(ChangeType.POSTPONE, item("2", 8, 100_000), item("3", 31, 200_000)).valid()).isTrue();
    }

    @Test
    void 상대가_보냈던_변경이면_새로_센다() {
        history(request(1, 2, ChangeType.POSTPONE, LENDER, ChangeStatus.REJECTED));
        assertThat(validate(ChangeType.POSTPONE, item("2", 8, 100_000), item("3", 31, 200_000)).valid()).isTrue();
    }

    @Test
    void 결과를_모르는_갚기가_있으면_막는다() {
        when(trade.getRemainingInstallments(CONTRACT)).thenReturn(remaining(300_000,
                new RemainingInstallmentsResponse.PendingRepayment(7L), "2", "3"));

        assertThat(codes(postpone())).containsExactly("REPAYMENT_IN_PROGRESS");
    }

    @Test
    void 회차표가_맞지_않으면_막는다() {
        // 합계가 다름
        assertInvalidSchedule(ChangeType.POSTPONE, item("2", 1, 100_000), item("3", 2, 199_999));
        // 3회차가 빠짐
        assertInvalidSchedule(ChangeType.SPLIT, item("2-1", 1, 100_000), item("2-2", 2, 200_000));
        // 없던 4회차가 생김
        assertInvalidSchedule(ChangeType.SPLIT, item("2", 1, 100_000), item("3", 2, 100_000), item("4", 3, 100_000));
        // 미루기인데 회차가 늘어남
        assertInvalidSchedule(ChangeType.POSTPONE, item("2-1", 1, 50_000), item("2-2", 2, 50_000),
                item("3", 3, 200_000));
        // 같은 번호가 두 번
        assertInvalidSchedule(ChangeType.SPLIT, item("2", 1, 50_000), item("2", 2, 50_000), item("3", 3, 200_000));
        // 어제 날짜
        assertInvalidSchedule(ChangeType.POSTPONE, item("2", -1, 100_000), item("3", 2, 200_000));
        // 두 회차가 같은 날
        assertInvalidSchedule(ChangeType.POSTPONE, item("2", 2, 100_000), item("3", 2, 200_000));
        // 0원
        assertInvalidSchedule(ChangeType.POSTPONE, item("2", 1, 0), item("3", 2, 300_000));
    }

    @Test
    void 회차_금액은_하루_출금_한도까지만_된다() {
        when(trade.getRemainingInstallments(CONTRACT)).thenReturn(remaining(10_000_000, null, "2"));
        assertThat(validate(ChangeType.POSTPONE, item("2", 1, 10_000_000)).valid()).isTrue();

        when(trade.getRemainingInstallments(CONTRACT)).thenReturn(remaining(10_000_001, null, "2"));
        assertInvalidSchedule(ChangeType.POSTPONE, item("2", 1, 10_000_001));
    }

    @Test
    void 바로_전에_거절된_표와_같으면_막고_그_전에_거절된_표는_된다() {
        ChangeRequest older = request(1, 1, ChangeType.POSTPONE, BORROWER, ChangeStatus.REJECTED);
        ChangeRequest latest = request(1, 2, ChangeType.POSTPONE, BORROWER, ChangeStatus.REJECTED);
        ReflectionTestUtils.setField(older, "schedule", List.of(item("2", 5, 100_000), item("3", 30, 200_000)));
        history(older, latest);

        assertThat(codes(postpone())).containsExactly("SAME_AS_REJECTED");
        assertThat(validate(ChangeType.POSTPONE, item("2", 5, 100_000), item("3", 30, 200_000)).valid()).isTrue();
    }

    @Test
    void 없는_계약이면_CONTRACT_NOT_FOUND() {
        when(contracts.findById(CONTRACT)).thenReturn(Optional.empty());

        assertThatThrownBy(this::postpone).isInstanceOfSatisfying(BusinessException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ContractErrorCode.CONTRACT_NOT_FOUND));
    }

    @Test
    void 빌린_계약마다_진행_중_변경과_남은_횟수와_내_요청의_거절_이력을_준다() {
        when(contracts.findByBorrowerIdAndStatusOrderById(BORROWER, ContractStatus.REPAYING))
                .thenReturn(List.of(contract(CONTRACT, ContractStatus.REPAYING), contract(11L, ContractStatus.REPAYING)));
        when(users.getSummary(LENDER)).thenReturn(new UserSummaryResponse("김테스트", null, null, null));
        history(request(1, 1, ChangeType.SPLIT, BORROWER, ChangeStatus.APPLIED),
                request(2, 1, ChangeType.POSTPONE, LENDER, ChangeStatus.REJECTED),
                request(3, 1, ChangeType.POSTPONE, BORROWER, ChangeStatus.REJECTED),
                request(3, 2, ChangeType.POSTPONE, BORROWER, ChangeStatus.PENDING));

        List<BorrowedContractsResponse.Item> items = service.getBorrowedContracts(BORROWER).items();

        assertThat(items).extracting(BorrowedContractsResponse.Item::contractId).containsExactly(CONTRACT, 11L);
        BorrowedContractsResponse.Item first = items.getFirst();
        assertThat(first.lenderName()).isEqualTo("김테스트");
        assertThat(first.pendingChange().changeId()).isEqualTo(32L);
        assertThat(first.pendingChange().requesterRole()).isEqualTo(PartyRole.BORROWER);
        assertThat(first.limits()).isEqualTo(new BorrowedContractsResponse.Limits(1, 3, 2, 3, 1, 3));
        assertThat(first.rejections()).extracting(BorrowedContractsResponse.Rejection::changeId).containsExactly(31L);
        assertThat(first.rejections().getFirst().reasonCode()).isEqualTo("DATE");
        assertThat(first.rejections().getFirst().reason()).isEqualTo("날짜가 너무 늦어요");
        BorrowedContractsResponse.Item second = items.getLast();
        assertThat(second.pendingChange()).isNull();
        assertThat(second.limits()).isEqualTo(new BorrowedContractsResponse.Limits(0, 3, 0, 3, 0, 3));
        assertThat(second.rejections()).isEmpty();
        // 빌려준 사람이 같으면 이름은 한 번만 묻는다
        verify(users, times(1)).getSummary(anyLong());
    }

    private ChangeValidateResponse postpone() {
        return validate(ChangeType.POSTPONE, item("2", 7, 100_000), item("3", 30, 200_000));
    }

    private ChangeValidateResponse validate(ChangeType type, ScheduleItem... schedule) {
        return service.validate(new ChangeValidateRequest(CONTRACT, type, List.of(schedule)));
    }

    private void assertInvalidSchedule(ChangeType type, ScheduleItem... schedule) {
        assertThat(codes(validate(type, schedule))).containsExactly("SCHEDULE_INVALID");
    }

    private static List<String> codes(ChangeValidateResponse response) {
        assertThat(response.valid()).isEqualTo(response.errors().isEmpty());
        return response.errors().stream().map(ChangeValidateResponse.Error::code).toList();
    }

    private void history(ChangeRequest... history) {
        when(requests.findByContractIdInOrderByChangeNoAscRequestNoAsc(any())).thenReturn(List.of(history));
    }

    private static ScheduleItem item(String label, int daysFromToday, long amount) {
        return new ScheduleItem(label, TODAY.plusDays(daysFromToday), amount);
    }

    private static RemainingInstallmentsResponse remaining(long remaining,
            RemainingInstallmentsResponse.PendingRepayment pending, String... labels) {
        return new RemainingInstallmentsResponse(remaining,
                Stream.of(labels).map(label -> new RemainingInstallmentsResponse.Item(label, TODAY)).toList(),
                pending);
    }

    private static Contract contract(long id, ContractStatus status) {
        Contract contract = BeanUtils.instantiateClass(Contract.class);
        ReflectionTestUtils.setField(contract, "id", id);
        ReflectionTestUtils.setField(contract, "lenderId", LENDER);
        ReflectionTestUtils.setField(contract, "borrowerId", BORROWER);
        ReflectionTestUtils.setField(contract, "status", status);
        return contract;
    }

    /** id는 변경 번호와 요청 번호를 이어 붙인 값 (3번째 변경의 2번째 요청 = 32) */
    private static ChangeRequest request(int changeNo, int requestNo, ChangeType type, long requesterId,
            ChangeStatus status) {
        ChangeRequest request = BeanUtils.instantiateClass(ChangeRequest.class);
        ReflectionTestUtils.setField(request, "id", changeNo * 10L + requestNo);
        ReflectionTestUtils.setField(request, "contractId", CONTRACT);
        ReflectionTestUtils.setField(request, "requesterId", requesterId);
        ReflectionTestUtils.setField(request, "changeNo", changeNo);
        ReflectionTestUtils.setField(request, "requestNo", requestNo);
        ReflectionTestUtils.setField(request, "type", type);
        ReflectionTestUtils.setField(request, "status", status);
        ReflectionTestUtils.setField(request, "rejectReasonCode", "DATE");
        ReflectionTestUtils.setField(request, "rejectMessage", "날짜가 너무 늦어요");
        ReflectionTestUtils.setField(request, "schedule", List.of(item("2", 7, 100_000), item("3", 30, 200_000)));
        return request;
    }
}
