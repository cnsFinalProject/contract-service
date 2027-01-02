package com.br.contract.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

import com.br.common.error.BusinessException;
import com.br.common.error.CommonErrorCode;
import com.br.contract.dto.ActiveContractsResponse;
import com.br.contract.dto.ClosedType;
import com.br.contract.dto.ContractCardResponse;
import com.br.contract.dto.ContractListRequest;
import com.br.contract.dto.ContractScope;
import com.br.contract.dto.MyAction;
import com.br.contract.entity.Contract;
import com.br.contract.entity.ContractStatus;
import com.br.contract.entity.EndReason;
import com.br.contract.entity.PartyRole;
import com.br.contract.entity.PeerLink;
import com.br.contract.repository.ClosedContract;
import com.br.contract.repository.ContractRepository;
import com.br.contract.repository.ContractStatusHistoryRepository;
import com.br.contract.repository.ContractVersionRepository;
import com.br.contract.repository.InviteRepository;
import com.br.contract.repository.OfferInstallmentRepository;
import com.br.contract.repository.OfferRepository;
import com.br.contract.repository.PeerLinkRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.BeanUtils;
import org.springframework.data.domain.Limit;
import org.springframework.test.util.ReflectionTestUtils;

/** API-CTR-01, INT-CTR-01 */
@ExtendWith(MockitoExtension.class)
class ContractQueryServiceListTest {

    private static final Long ME = 1L;
    private static final Long PEER = 2L;
    private static final Instant TIME = Instant.parse("2026-12-19T01:00:00Z");
    private static final String TIME_MILLIS = "1797642000000";

    private static final Set<ContractStatus> ACTIVE = EnumSet.of(
            ContractStatus.WAITING_PEER, ContractStatus.PEER_JOINED, ContractStatus.PEER_CONFIRMED,
            ContractStatus.NEGOTIATING, ContractStatus.SIGNING, ContractStatus.CONCLUDED,
            ContractStatus.DISBURSING, ContractStatus.REPAYING);
    private static final Set<ContractStatus> CLOSED =
            EnumSet.of(ContractStatus.COMPLETED, ContractStatus.CANCELLED, ContractStatus.ENDED);

    @Mock
    private ContractRepository contractRepository;

    @Mock
    private PeerLinkRepository peerLinkRepository;

    @Mock
    private ContractStatusHistoryRepository historyRepository;

    @Mock
    private InviteRepository inviteRepository;

    @Mock
    private ContractVersionRepository versionRepository;

    @Mock
    private OfferRepository offerRepository;

    @Mock
    private OfferInstallmentRepository installmentRepository;

    @Mock
    private ChangeRequestService changeRequestService;

    private ContractQueryService service;

    @BeforeEach
    void setUp() {
        service = new ContractQueryService(contractRepository, peerLinkRepository, historyRepository, inviteRepository,
                versionRepository,
                new NegotiationQueryService(contractRepository, offerRepository, installmentRepository),
                changeRequestService);
    }

    @Test
    void 홈은_끝나지_않은_상태만_읽고_합의_전이면_금액과_회차_수가_null이다() {
        Contract contract = contract(10L, ContractStatus.PEER_JOINED);
        given(contractRepository.findActive(ME, ACTIVE, null, null, Limit.of(21))).willReturn(List.of(contract));
        given(contractRepository.countActive(ME, ACTIVE)).willReturn(1L);
        given(peerLinkRepository.findAllById(List.of(110L))).willReturn(List.of(link(110L, PEER)));

        var list = service.getList(ME, active(null, null, null));

        assertThat(list.nextCursor()).isNull();
        assertThat(list.totalCount()).isEqualTo(1);
        assertThat(list.items()).containsExactly(ContractCardResponse.builder()
                .contractId(10L)
                .status(ContractStatus.PEER_JOINED)
                .myRole(PartyRole.LENDER)
                .myAction(MyAction.CONFIRM_PEER)
                .updatedAt(TIME)
                .build());
    }

    @Test
    void 완납_포함이면_완납한_계약도_읽고_끝난_시각을_준다() {
        Contract completed = agreed(contract(10L, ContractStatus.COMPLETED));
        set(completed, "completedAt", TIME);
        Set<ContractStatus> statuses = EnumSet.copyOf(ACTIVE);
        statuses.add(ContractStatus.COMPLETED);
        given(contractRepository.findActive(ME, statuses, null, null, Limit.of(21))).willReturn(List.of(completed));
        given(peerLinkRepository.findAllById(List.of(110L))).willReturn(List.of(link(110L, ME)));

        var card = service.getList(ME, active(true, null, null)).items().getFirst();

        assertThat(card.closedAt()).isEqualTo(TIME);
        assertThat(card.myAction()).isEqualTo(MyAction.NONE);
        assertThat(card.contractNo()).isEqualTo("TEST-10");
        assertThat(card.amount()).isEqualTo(300_000);
        assertThat(card.installmentCount()).isEqualTo(3);
        verify(contractRepository).countActive(ME, statuses);
    }

    @Test
    void 다음_쪽이_있으면_커서를_주고_그_커서로_이어서_읽는다() {
        given(contractRepository.findActive(ME, ACTIVE, null, null, Limit.of(2))).willReturn(List.of(
                contract(11L, ContractStatus.WAITING_PEER), contract(10L, ContractStatus.WAITING_PEER)));
        given(peerLinkRepository.findAllById(List.of(111L))).willReturn(List.of(link(111L, ME)));

        var first = service.getList(ME, active(null, null, 1));
        service.getList(ME, active(null, first.nextCursor(), 1));

        assertThat(first.items()).extracting(ContractCardResponse::contractId).containsExactly(11L);
        assertThat(first.nextCursor()).isEqualTo(TIME_MILLIS + "_11");
        verify(contractRepository).findActive(ME, ACTIVE, TIME, 11L, Limit.of(2));
    }

    /** 첫 쪽이 비었을 때와 커서 뒤에 남은 것이 없을 때. 리포지토리 목은 빈 목록을 준다 */
    @ParameterizedTest
    @NullSource
    @ValueSource(strings = TIME_MILLIS + "_11")
    void 목록이_0개면_빈_items와_null_커서를_준다(String cursor) {
        var active = service.getList(ME, active(null, cursor, null));
        var closed = service.getList(ME,
                new ContractListRequest(ContractScope.CLOSED, null, null, null, null, cursor, null));

        assertThat(List.of(active, closed)).allSatisfy(list -> {
            assertThat(list.items()).isEmpty();
            assertThat(list.nextCursor()).isNull();
            assertThat(list.totalCount()).isZero();
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"abc", "123", "123_", "_10", "123_10_5"})
    void 커서_형식이_틀리면_VALIDATION_FAILED다(String cursor) {
        assertThatThrownBy(() -> service.getList(ME, active(null, cursor, null)))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CommonErrorCode.VALIDATION_FAILED));
    }

    @Test
    void 끝난_계약의_기간은_한국_날짜이고_양쪽_날짜를_포함한다() {
        var request = new ContractListRequest(ContractScope.CLOSED, null, null,
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 19), null, null);
        Instant from = Instant.parse("2026-11-30T15:00:00Z");
        Instant to = Instant.parse("2026-12-19T15:00:00Z");

        service.getList(ME, request);

        verify(contractRepository).findClosed(ME, CLOSED, from, to, null, null, Limit.of(21));
        verify(contractRepository).countClosed(ME, CLOSED, from, to);
    }

    @Test
    void 끝난_계약은_종류로_거른다() {
        service.getList(ME, closed(ClosedType.PAID_OFF));
        service.getList(ME, closed(ClosedType.CANCELLED_OR_ENDED));

        verify(contractRepository).countClosed(ME, EnumSet.of(ContractStatus.COMPLETED), null, null);
        verify(contractRepository).countClosed(
                ME, EnumSet.of(ContractStatus.CANCELLED, ContractStatus.ENDED), null, null);
    }

    @Test
    void 상대가_안전_확인에서_멈춘_카드는_QUIT이고_내가_멈췄으면_그대로다() {
        Contract contract = contract(10L, ContractStatus.ENDED);
        set(contract, "endReason", EndReason.SAFETY_STOP);
        given(contractRepository.findClosed(ME, CLOSED, null, null, null, null, Limit.of(21))).willReturn(List.of(
                new ClosedContract(contract, PEER, TIME), new ClosedContract(contract, ME, TIME)));

        var items = service.getList(ME, closed(null)).items();

        assertThat(items).extracting(ContractCardResponse::endReason)
                .containsExactly(EndReason.QUIT, EndReason.SAFETY_STOP);
        assertThat(items).extracting(ContractCardResponse::closedAt).containsOnly(TIME);
        assertThat(items).extracting(ContractCardResponse::myAction).containsOnly(MyAction.NONE);
    }

    @Test
    void 탈퇴_확인은_완납을_뺀_끝나지_않은_계약을_개수_제한_없이_읽는다() {
        given(contractRepository.findActive(ME, ACTIVE, null, null, Limit.unlimited())).willReturn(List.of(
                agreed(contract(11L, ContractStatus.REPAYING)), contract(10L, ContractStatus.WAITING_PEER)));

        var active = service.getActiveContracts(ME);

        assertThat(active.count()).isEqualTo(2);
        assertThat(active.contracts()).containsExactly(
                new ActiveContractsResponse.Item(11L, "TEST-11", ContractStatus.REPAYING),
                new ActiveContractsResponse.Item(10L, null, ContractStatus.WAITING_PEER));
    }

    @Test
    void 탈퇴_확인에서_끝나지_않은_계약이_없으면_count가_0이다() {
        given(contractRepository.findActive(ME, ACTIVE, null, null, Limit.unlimited())).willReturn(List.of());

        var active = service.getActiveContracts(ME);

        assertThat(active.count()).isZero();
        assertThat(active.contracts()).isEmpty();
    }

    private static ContractListRequest active(Boolean includeCompleted, String cursor, Integer size) {
        return new ContractListRequest(ContractScope.ACTIVE, includeCompleted, null, null, null, cursor, size);
    }

    private static ContractListRequest closed(ClosedType type) {
        return new ContractListRequest(ContractScope.CLOSED, null, type, null, null, null, null);
    }

    /** 내가 빌려주는 합의 전 계약. 연결 번호는 계약 번호 + 100이다 */
    private static Contract contract(Long id, ContractStatus status) {
        Contract contract = BeanUtils.instantiateClass(Contract.class);
        set(contract, "id", id);
        set(contract, "linkId", id + 100);
        set(contract, "lenderId", ME);
        set(contract, "borrowerId", PEER);
        set(contract, "status", status);
        set(contract, "installmentCount", 1);
        set(contract, "updatedAt", TIME);
        return contract;
    }

    private static Contract agreed(Contract contract) {
        set(contract, "contractNo", "TEST-" + contract.getId());
        set(contract, "amount", 300_000L);
        set(contract, "installmentCount", 3);
        return contract;
    }

    private static PeerLink link(Long id, Long requesterId) {
        PeerLink link = BeanUtils.instantiateClass(PeerLink.class);
        set(link, "id", id);
        set(link, "requesterId", requesterId);
        return link;
    }

    private static void set(Object target, String field, Object value) {
        ReflectionTestUtils.setField(target, field, value);
    }
}
