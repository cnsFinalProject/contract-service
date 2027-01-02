package com.br.contract.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.br.common.error.BusinessException;
import com.br.common.error.CommonErrorCode;
import com.br.common.error.ErrorCode;
import com.br.contract.dto.ContractDetailResponse;
import com.br.contract.dto.ContractPartyResponse;
import com.br.contract.dto.MyAction;
import com.br.contract.entity.ConnectMethod;
import com.br.contract.entity.Contract;
import com.br.contract.entity.ContractStatus;
import com.br.contract.entity.ContractStatusHistory;
import com.br.contract.entity.ContractVersion;
import com.br.contract.entity.EndReason;
import com.br.contract.entity.Invite;
import com.br.contract.entity.PartyRole;
import com.br.contract.entity.PeerLink;
import com.br.contract.repository.ContractRepository;
import com.br.contract.repository.ContractStatusHistoryRepository;
import com.br.contract.repository.ContractVersionRepository;
import com.br.contract.repository.InviteRepository;
import com.br.contract.repository.OfferInstallmentRepository;
import com.br.contract.repository.OfferRepository;
import com.br.contract.repository.PeerLinkRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.BeanUtils;
import org.springframework.test.util.ReflectionTestUtils;

@ExtendWith(MockitoExtension.class)
class ContractQueryServiceTest {

    private static final Long CONTRACT_ID = 10L;
    private static final Long LINK_ID = 20L;
    private static final Long LENDER = 1L;
    private static final Long BORROWER = 2L;
    private static final Instant OPENED_AT = Instant.parse("2026-12-18T01:00:00Z");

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

    private final List<ContractStatusHistory> histories = new ArrayList<>();
    private Contract contract;
    private PeerLink link;

    /** 빌려주는 사람이 QR을 띄운 계약 */
    @BeforeEach
    void setUp() {
        service = new ContractQueryService(contractRepository, peerLinkRepository, historyRepository, inviteRepository,
                versionRepository,
                new NegotiationQueryService(contractRepository, offerRepository, installmentRepository),
                changeRequestService);
        contract = entity(Contract.class);
        set(contract, "id", CONTRACT_ID);
        set(contract, "linkId", LINK_ID);
        set(contract, "lenderId", LENDER);
        set(contract, "borrowerId", BORROWER);

        link = entity(PeerLink.class);
        set(link, "id", LINK_ID);
        set(link, "requesterId", LENDER);
        set(link, "method", ConnectMethod.QR);
        set(link, "createdAt", OPENED_AT);

        // 거절되는 경우에는 쓰지 않는 것이 있다
        lenient().when(contractRepository.findById(CONTRACT_ID)).thenReturn(Optional.of(contract));
        lenient().when(peerLinkRepository.findById(LINK_ID)).thenReturn(Optional.of(link));
        lenient().when(historyRepository.findByContractIdOrderById(CONTRACT_ID)).thenReturn(histories);
        lenient().when(changeRequestService.history(contract))
                .thenReturn(new ChangeHistory(List.of(), List.of(), Set.of()));
        changeStatus(ContractStatus.WAITING_PEER, LENDER, 0);
    }

    @Test
    void 없는_계약이면_CONTRACT_NOT_FOUND다() {
        given(contractRepository.findById(99L)).willReturn(Optional.empty());

        assertRejected(99L, LENDER, ContractErrorCode.CONTRACT_NOT_FOUND);
    }

    @Test
    void 당사자가_아니면_NOT_PARTY다() {
        assertRejected(CONTRACT_ID, 3L, CommonErrorCode.NOT_PARTY);
    }

    @Test
    void 상대가_아직_없으면_남은_당사자만_볼_수_있다() {
        set(contract, "borrowerId", null);

        var detail = detailFor(LENDER);

        assertThat(detail.myRole()).isEqualTo(PartyRole.LENDER);
        assertThat(detail.firstWithPeer()).isFalse();
        verify(contractRepository, never()).existsOtherDisbursedContract(any(), any(), any());
        assertRejected(CONTRACT_ID, BORROWER, CommonErrorCode.NOT_PARTY);
    }

    @ParameterizedTest
    @CsvSource({
            "WAITING_PEER,   WAIT_PEER,    CONFIRM_PEER",
            "PEER_JOINED,    WAIT_PEER,    CONFIRM_PEER",
            "PEER_CONFIRMED, CONFIRM_PEER, WAIT_PEER",
    })
    void QR_연결_단계는_찍은_사람이_먼저_확인하고_연_때부터_3분_뒤_만료된다(
            ContractStatus status, MyAction requesterAction, MyAction peerAction) {
        set(contract, "status", status);

        assertThat(detailFor(LENDER).myAction()).isEqualTo(requesterAction);
        assertThat(detailFor(BORROWER).myAction()).isEqualTo(peerAction);
        assertThat(detailFor(LENDER).expiresAt()).isEqualTo(Instant.parse("2026-12-18T01:03:00Z"));
    }

    @Test
    void 초대는_저장된_만료_시각을_준다() {
        set(link, "method", ConnectMethod.INVITE);
        Invite invite = entity(Invite.class);
        set(invite, "expiresAt", at(7));
        given(inviteRepository.findFirstByLinkIdOrderByIdDesc(LINK_ID)).willReturn(Optional.of(invite));

        assertThat(detailFor(LENDER).expiresAt()).isEqualTo(at(7));
    }

    @ParameterizedTest
    @EnumSource(value = ContractStatus.class, names = {"WAITING_PEER", "PEER_JOINED", "PEER_CONFIRMED"},
            mode = EnumSource.Mode.EXCLUDE)
    void 연결_단계가_아니면_연결_만료_시각이_없다(ContractStatus status) {
        changeStatus(status, LENDER, 10);
        set(link, "connectedAt", at(10));

        assertThat(detailFor(LENDER).expiresAt()).isNull();
    }

    @Test
    void 송금이_실패해_돌아와도_체결_시각과_송금_기한은_처음_서명이_끝난_때_기준이다() {
        changeStatus(ContractStatus.CONCLUDED, BORROWER, 30);
        changeStatus(ContractStatus.DISBURSING, LENDER, 60);
        assertThat(detailFor(BORROWER).myAction()).isEqualTo(MyAction.WAIT_MONEY);
        changeStatus(ContractStatus.CONCLUDED, null, 61);

        var detail = detailFor(LENDER);

        assertThat(detail.concludedAt()).isEqualTo(at(30));
        assertThat(detail.disburseDueAt()).isEqualTo(Instant.parse("2026-12-19T01:30:00Z"));
    }

    @Test
    void QR은_상대가_찍은_때가_연결된_시각이다() {
        changeStatus(ContractStatus.PEER_JOINED, BORROWER, 1);
        changeStatus(ContractStatus.NEGOTIATING, LENDER, 2);
        set(link, "connectedAt", at(2));

        var detail = detailFor(LENDER);

        assertThat(detail.joinedAt()).isEqualTo(at(1));
        assertThat(detail.connectedAt()).isEqualTo(at(2));
    }

    @Test
    void 초대는_수락한_때가_연결된_시각이다() {
        set(link, "method", ConnectMethod.INVITE);
        set(link, "connectedAt", at(2));
        changeStatus(ContractStatus.NEGOTIATING, BORROWER, 2);

        assertThat(detailFor(LENDER).joinedAt()).isEqualTo(at(2));
    }

    @Test
    void 협상_전에는_차례와_제안이_없고_시작하면_빌리는_사람이_24시간_안에_제안한다() {
        assertThat(detailFor(LENDER)).satisfies(detail -> {
            assertThat(detail.turnRole()).isNull();
            assertThat(detail.counterRemaining()).isNull();
        });
        changeStatus(ContractStatus.NEGOTIATING, LENDER, 2);
        set(link, "connectedAt", at(2));

        var detail = detailFor(BORROWER);

        assertThat(detail.myAction()).isEqualTo(MyAction.PROPOSE);
        assertThat(detailFor(LENDER).myAction()).isEqualTo(MyAction.WAIT_OFFER);
        assertThat(detail.turnRole()).isEqualTo(PartyRole.BORROWER);
        assertThat(detail.turnExpiresAt()).isEqualTo(at(2).plus(Duration.ofHours(24)));
        assertThat(detail.latestOffer()).isNull();
        assertThat(detail.counterRemaining()).isEqualTo(5);
    }

    @Test
    void 안전_확인에서_멈춘_것은_본인에게만_알리고_상대에게는_QUIT으로_준다() {
        end(ContractStatus.ENDED, EndReason.SAFETY_STOP, BORROWER, 25);

        var mine = detailFor(BORROWER);
        var peers = detailFor(LENDER);

        assertThat(mine.endReason()).isEqualTo(EndReason.SAFETY_STOP);
        assertThat(peers.endReason()).isEqualTo(EndReason.QUIT);
        assertThat(peers.endedAt()).isEqualTo(at(25));
        assertThat(peers.endedByRole()).isEqualTo(PartyRole.BORROWER);
        assertThat(peers.closedAt()).isEqualTo(at(25));
        assertThat(peers.offersPurgeAt()).isEqualTo(at(25).plus(Duration.ofDays(30)));
        assertThat(peers.myAction()).isEqualTo(MyAction.NONE);
    }

    @Test
    void 연결이_만료되면_끝난_시각은_있고_끝낸_사람은_없다() {
        end(ContractStatus.CANCELLED, EndReason.CONNECT_EXPIRED, null, 3);
        set(contract, "cancelledAt", at(3));

        var detail = detailFor(LENDER);

        assertThat(detail.endReason()).isEqualTo(EndReason.CONNECT_EXPIRED);
        assertThat(detail.endedAt()).isEqualTo(at(3));
        assertThat(detail.endedByRole()).isNull();
        assertThat(detail.closedAt()).isEqualTo(at(3));
        assertThat(detail.offersPurgeAt()).isNull();
    }

    @Test
    void 끝난_계약에_상태_이력이_없으면_예외를_던진다() {
        set(contract, "status", ContractStatus.ENDED);

        assertThatThrownBy(() -> detailFor(LENDER)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void 서명_뒤_취소는_closedAt만_채운다() {
        changeStatus(ContractStatus.CONCLUDED, BORROWER, 30);
        end(ContractStatus.CANCELLED, EndReason.CANCEL_AGREED, LENDER, 40);
        set(contract, "cancelledAt", at(40));

        var detail = detailFor(LENDER);

        assertThat(detail.closedAt()).isEqualTo(at(40));
        assertThat(detail.endedAt()).isNull();
        assertThat(detail.endedByRole()).isNull();
    }

    @Test
    void 완납은_마지막_회차를_갚은_시각이_closedAt이다() {
        changeStatus(ContractStatus.COMPLETED, null, 90);
        set(contract, "completedAt", at(89));

        var detail = detailFor(BORROWER);

        assertThat(detail.closedAt()).isEqualTo(at(89));
        assertThat(detail.endedAt()).isNull();
        assertThat(detail.myAction()).isEqualTo(MyAction.NONE);
    }

    @Test
    void 돈이_오간_다른_계약이_없을_때만_firstWithPeer가_참이다() {
        assertThat(detailFor(LENDER).firstWithPeer()).isTrue();

        given(contractRepository.existsOtherDisbursedContract(CONTRACT_ID, LENDER, BORROWER)).willReturn(true);

        assertThat(detailFor(LENDER).firstWithPeer()).isFalse();
    }

    @Test
    void 당사자_확인도_없는_계약이면_CONTRACT_NOT_FOUND다() {
        given(contractRepository.findById(99L)).willReturn(Optional.empty());

        assertThatThrownBy(() -> service.getParty(99L, LENDER))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ContractErrorCode.CONTRACT_NOT_FOUND));
    }

    @Test
    void 당사자_확인은_두_당사자에게_각자의_역할을_준다() {
        assertThat(service.getParty(CONTRACT_ID, LENDER))
                .isEqualTo(new ContractPartyResponse(true, PartyRole.LENDER, ContractStatus.WAITING_PEER, false, null));
        assertThat(service.getParty(CONTRACT_ID, BORROWER))
                .isEqualTo(new ContractPartyResponse(true, PartyRole.BORROWER, ContractStatus.WAITING_PEER, false, null));
    }

    @Test
    void 당사자가_아니면_송금이_끝난_계약이라도_상태와_송금_여부를_주지_않는다() {
        set(contract, "status", ContractStatus.REPAYING);

        assertThat(service.getParty(CONTRACT_ID, 3L))
                .isEqualTo(new ContractPartyResponse(false, null, null, false, null));
    }

    @ParameterizedTest
    @EnumSource(value = ContractStatus.class, names = {"REPAYING", "COMPLETED"})
    void 상환_중과_완납만_송금이_끝난_것이다(ContractStatus status) {
        set(contract, "status", status);

        assertThat(service.getParty(CONTRACT_ID, LENDER).disbursed()).isTrue();
    }

    @ParameterizedTest
    @EnumSource(value = ContractStatus.class, names = {"REPAYING", "COMPLETED"}, mode = EnumSource.Mode.EXCLUDE)
    void 보내는_중을_포함한_나머지_상태는_송금이_끝나지_않은_것이다(ContractStatus status) {
        set(contract, "status", status);
        ContractVersion version = entity(ContractVersion.class);
        set(version, "docHash", "a".repeat(64));
        lenient().when(versionRepository.findByContractIdAndVersion(CONTRACT_ID, 1)).thenReturn(Optional.of(version));

        var party = service.getParty(CONTRACT_ID, LENDER);

        assertThat(party.status()).isEqualTo(status);
        assertThat(party.disbursed()).isFalse();
        // 서명할 지문은 서명 단계에서만 준다
        assertThat(party.docHash()).isEqualTo(status == ContractStatus.SIGNING ? "a".repeat(64) : null);
    }

    @Test
    void 연결된_뒤에는_두_사람이_서로의_상대다() {
        changeStatus(ContractStatus.PEER_JOINED, BORROWER, 1);

        assertThat(service.getDetail(CONTRACT_ID, LENDER).peerId()).isEqualTo(BORROWER);
        assertThat(service.getDetail(CONTRACT_ID, BORROWER).peerId()).isEqualTo(LENDER);
    }

    @Test
    void 상대가_들어오기_전에는_상대가_없다() {
        set(contract, "borrowerId", null);
        assertThat(service.getDetail(CONTRACT_ID, LENDER).peerId()).isNull();

        // QR 화면을 닫아 상대 없이 끝난 계약
        end(ContractStatus.CANCELLED, EndReason.CONNECT_CANCELLED, LENDER, 1);
        assertThat(service.getDetail(CONTRACT_ID, LENDER).peerId()).isNull();
    }

    @Test
    void 초대를_보내고_기다리는_동안의_상대는_초대_행의_받은_사람이다() {
        set(contract, "borrowerId", null);
        set(link, "method", ConnectMethod.INVITE);
        Invite invite = entity(Invite.class);
        set(invite, "receiverId", BORROWER);
        set(invite, "expiresAt", OPENED_AT.plusSeconds(180));
        given(inviteRepository.findFirstByLinkIdOrderByIdDesc(LINK_ID)).willReturn(Optional.of(invite));

        ContractQueryService.Detail waiting = service.getDetail(CONTRACT_ID, LENDER);
        assertThat(waiting.peerId()).isEqualTo(BORROWER);
        assertThat(waiting.invitee()).isTrue();

        // 수락 없이 끝난 뒤에도 앱이 같은 상대를 다시 초대할 수 있어야 한다
        end(ContractStatus.CANCELLED, EndReason.INVITE_WITHDRAWN, LENDER, 1);
        ContractQueryService.Detail closed = service.getDetail(CONTRACT_ID, LENDER);
        assertThat(closed.peerId()).isEqualTo(BORROWER);
        assertThat(closed.invitee()).isTrue();
    }

    @ParameterizedTest
    @EnumSource(PartyRole.class)
    void 초대를_거절한_사람은_당사자가_아니어도_끝낸_사람의_역할로_나온다(PartyRole senderRole) {
        boolean lender = senderRole == PartyRole.LENDER;
        Long sender = lender ? LENDER : BORROWER;
        Long receiver = lender ? BORROWER : LENDER;
        set(contract, lender ? "borrowerId" : "lenderId", null);
        set(link, "method", ConnectMethod.INVITE);
        set(link, "requesterId", sender);
        set(link, "requesterRole", senderRole);
        Invite invite = entity(Invite.class);
        set(invite, "receiverId", receiver);
        set(invite, "expiresAt", OPENED_AT.plusSeconds(180));
        given(inviteRepository.findFirstByLinkIdOrderByIdDesc(LINK_ID)).willReturn(Optional.of(invite));

        end(ContractStatus.CANCELLED, EndReason.INVITE_DECLINED, receiver, 1);
        assertThat(detailFor(sender).endedByRole()).isEqualTo(lender ? PartyRole.BORROWER : PartyRole.LENDER);
    }

    private ContractDetailResponse detailFor(Long userId) {
        return service.getDetail(CONTRACT_ID, userId).response();
    }

    private void assertRejected(Long contractId, Long userId, ErrorCode expected) {
        assertThatThrownBy(() -> service.getDetail(contractId, userId))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(expected));
    }

    private void end(ContractStatus status, EndReason reason, Long actorId, int minute) {
        changeStatus(status, actorId, minute);
        set(contract, "endReason", reason);
    }

    private void changeStatus(ContractStatus status, Long actorId, int minute) {
        set(contract, "status", status);
        var history = entity(ContractStatusHistory.class);
        set(history, "status", status);
        set(history, "actorId", actorId);
        set(history, "createdAt", at(minute));
        histories.add(history);
    }

    private static Instant at(int minute) {
        return OPENED_AT.plus(Duration.ofMinutes(minute));
    }

    private static <T> T entity(Class<T> type) {
        return BeanUtils.instantiateClass(type);
    }

    private static void set(Object target, String field, Object value) {
        ReflectionTestUtils.setField(target, field, value);
    }
}
