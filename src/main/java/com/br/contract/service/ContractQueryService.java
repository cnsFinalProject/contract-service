package com.br.contract.service;

import com.br.common.error.BusinessException;
import com.br.common.error.CommonErrorCode;
import com.br.common.page.CursorPage;
import com.br.contract.dto.ActiveContractsResponse;
import com.br.contract.dto.ClosedType;
import com.br.contract.dto.ContractCardResponse;
import com.br.contract.dto.ContractDetailResponse;
import com.br.contract.dto.ContractListRequest;
import com.br.contract.dto.ContractListResponse;
import com.br.contract.dto.ContractPartyResponse;
import com.br.contract.dto.ContractScope;
import com.br.contract.dto.MyAction;
import com.br.contract.entity.ConnectMethod;
import com.br.contract.entity.Contract;
import com.br.contract.entity.ContractStatus;
import com.br.contract.entity.ContractStatusHistory;
import com.br.contract.entity.ContractVersion;
import com.br.contract.entity.EndReason;
import com.br.contract.entity.Invite;
import com.br.contract.entity.Offer;
import com.br.contract.entity.PartyRole;
import com.br.contract.entity.PeerLink;
import com.br.contract.repository.ClosedContract;
import com.br.contract.repository.ContractRepository;
import com.br.contract.repository.ContractStatusHistoryRepository;
import com.br.contract.repository.ContractVersionRepository;
import com.br.contract.repository.InviteRepository;
import com.br.contract.repository.PeerLinkRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 계약 목록과 상세 조회 */
@Service
@RequiredArgsConstructor
public class ContractQueryService {

    private static final Duration DISBURSE_TTL = Duration.ofHours(24);
    private static final Duration OFFERS_KEEP = Duration.ofDays(30);
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private static final Set<ContractStatus> CLOSED_STATUSES =
            EnumSet.of(ContractStatus.COMPLETED, ContractStatus.CANCELLED, ContractStatus.ENDED);
    private static final Set<ContractStatus> ACTIVE_STATUSES =
            EnumSet.complementOf(EnumSet.copyOf(CLOSED_STATUSES));

    private final ContractRepository contractRepository;
    private final PeerLinkRepository peerLinkRepository;
    private final ContractStatusHistoryRepository historyRepository;
    private final InviteRepository inviteRepository;
    private final ContractVersionRepository versionRepository;
    private final NegotiationQueryService negotiationQueryService;
    private final ChangeRequestService changeRequestService;

    /** API-CTR-01 */
    @Transactional(readOnly = true)
    public ContractListResponse getList(Long userId, ContractListRequest request) {
        return request.scope() == ContractScope.ACTIVE
                ? activeList(userId, request) : closedList(userId, request);
    }

    private ContractListResponse activeList(Long userId, ContractListRequest request) {
        Set<ContractStatus> statuses = EnumSet.copyOf(ACTIVE_STATUSES);
        if (Boolean.TRUE.equals(request.includeCompleted())) {
            statuses.add(ContractStatus.COMPLETED);
        }
        Cursor cursor = Cursor.parse(request.cursor());
        int size = CursorPage.normalizeSize(request.size());

        CursorPage<Contract> page = CursorPage.of(
                contractRepository.findActive(userId, statuses, cursor.time(), cursor.id(), Limit.of(size + 1)),
                size, contract -> Cursor.format(contract.getUpdatedAt(), contract.getId()));

        // 카드마다 읽지 않고 한 쪽의 연결을 한 번에 읽는다
        Map<Long, PeerLink> links = peerLinkRepository
                .findAllById(page.items().stream().map(Contract::getLinkId).toList()).stream()
                .collect(Collectors.toMap(PeerLink::getId, Function.identity()));
        Map<Long, NegotiationCalculator> negotiations = negotiationQueryService.readAll(page.items());
        Map<Long, ChangeHistory> changes = changeRequestService.histories(page.items().stream()
                .filter(contract -> contract.getStatus() == ContractStatus.REPAYING).map(Contract::getId).toList());
        List<ContractCardResponse> items = page.items().stream()
                .map(contract -> card(contract, userId, null, contract.getCompletedAt(),
                        userId.equals(links.get(contract.getLinkId()).getRequesterId()),
                        negotiations.get(contract.getId()), changes.get(contract.getId())))
                .toList();
        return new ContractListResponse(items, page.nextCursor(), contractRepository.countActive(userId, statuses));
    }

    private ContractListResponse closedList(Long userId, ContractListRequest request) {
        Set<ContractStatus> statuses = closedStatuses(request.closedType());
        Instant from = startOfDay(request.from());
        // 끝 날짜도 포함하므로 다음 날 0시 전까지 본다
        Instant to = request.to() == null ? null : startOfDay(request.to().plusDays(1));
        Cursor cursor = Cursor.parse(request.cursor());
        int size = CursorPage.normalizeSize(request.size());

        CursorPage<ClosedContract> page = CursorPage.of(
                contractRepository.findClosed(
                        userId, statuses, from, to, cursor.time(), cursor.id(), Limit.of(size + 1)),
                size, row -> Cursor.format(row.closedAt(), row.contract().getId()));

        Map<Long, NegotiationCalculator> negotiations = negotiationQueryService.readAll(
                page.items().stream().map(ClosedContract::contract).toList());
        // 끝난 계약은 할 일이 없어 누가 연결을 시작했는지 볼 필요가 없다
        List<ContractCardResponse> items = page.items().stream()
                .map(row -> card(row.contract(), userId, row.enderId(), row.closedAt(), false,
                        negotiations.get(row.contract().getId()), null))
                .toList();
        return new ContractListResponse(
                items, page.nextCursor(), contractRepository.countClosed(userId, statuses, from, to));
    }

    private static ContractCardResponse card(
            Contract contract, Long userId, Long enderId, Instant closedAt, boolean requester,
            NegotiationCalculator negotiation, ChangeHistory changes) {
        Offer lastOffer = negotiation.latestKept();
        Long offeredAmount = lastOffer == null ? null : Long.valueOf(lastOffer.getAmount());
        return ContractCardResponse.builder()
                .contractId(contract.getId())
                .contractNo(contract.getContractNo())
                .status(contract.getStatus())
                .endReason(endReasonFor(userId, contract.getEndReason(), enderId))
                .myRole(contract.roleOf(userId))
                .amount(contract.getAmount() == null ? offeredAmount : contract.getAmount())
                // DB 기본값이 1이라 합의 전에도 1이 들어 있다
                .installmentCount(contract.getContractNo() == null ? null : contract.getInstallmentCount())
                .myAction(myAction(contract, requester, negotiation, changes, userId))
                .changePending(changes != null && changes.hasOpen())
                .updatedAt(contract.getUpdatedAt())
                .closedAt(closedAt)
                .build();
    }

    private static Set<ContractStatus> closedStatuses(ClosedType type) {
        return switch (type) {
            case null -> CLOSED_STATUSES;
            case PAID_OFF -> EnumSet.of(ContractStatus.COMPLETED);
            case CANCELLED_OR_ENDED -> EnumSet.of(ContractStatus.CANCELLED, ContractStatus.ENDED);
        };
    }

    private static Instant startOfDay(LocalDate date) {
        return date == null ? null : date.atStartOfDay(KST).toInstant();
    }

    /** 초대를 거절한 사람은 당사자 컬럼에 없다. 보낸 사람 역할의 반대가 그 사람의 역할이다 */
    private static PartyRole enderRole(Contract contract, PeerLink link, Long enderId) {
        PartyRole role = contract.roleOf(enderId);
        if (role != null || link.getMethod() != ConnectMethod.INVITE) {
            return role;
        }
        return link.getRequesterRole().opposite();
    }

    /** API-CTR-02 */
    @Transactional(readOnly = true)
    public Detail getDetail(Long contractId, Long userId) {
        Contract contract = contractRepository.findById(contractId)
                .orElseThrow(() -> new BusinessException(ContractErrorCode.CONTRACT_NOT_FOUND));
        PartyRole myRole = contract.roleOf(userId);
        if (myRole == null) {
            throw new BusinessException(CommonErrorCode.NOT_PARTY);
        }
        PeerLink link = peerLinkRepository.findById(contract.getLinkId()).orElseThrow();
        List<ContractStatusHistory> histories = historyRepository.findByContractIdOrderById(contractId);

        ContractStatus status = contract.getStatus();
        // 송금이 실패하면 CONCLUDED로 돌아와 다시 쌓인다. 서명이 끝난 시각은 처음 것이다
        Instant concludedAt = firstTimeOf(histories, ContractStatus.CONCLUDED);
        ContractStatusHistory end = endOf(contract, histories);
        Long enderId = end == null ? null : end.getActorId();
        // 서명이 끝난 뒤의 취소는 "연결이나 협상이 끝난" 것이 아니다
        boolean endedBeforeSigned = end != null && concludedAt == null;

        // 연결이 끝난 뒤로는 협상 기록이 있다. 서명과 송금 화면도 합의한 조건을 latestOffer에서 읽는다
        NegotiationCalculator negotiation = link.getConnectedAt() == null
                ? null : negotiationQueryService.read(contract, link.getConnectedAt());
        boolean negotiating = status == ContractStatus.NEGOTIATING;
        ChangeHistory changes = status == ContractStatus.REPAYING ? changeRequestService.history(contract) : null;

        ContractDetailResponse response = ContractDetailResponse.builder()
                .contractId(contract.getId())
                .contractNo(contract.getContractNo())
                .method(link.getMethod())
                .status(status)
                .endReason(endReasonFor(userId, contract.getEndReason(), enderId))
                .myRole(myRole)
                .myAction(myAction(contract, userId.equals(link.getRequesterId()), negotiation, changes, userId))
                .version(contract.getVersion())
                .turnRole(negotiation != null && (negotiating || status == ContractStatus.ENDED)
                        ? turnRole(contract, negotiation) : null)
                .turnExpiresAt(negotiating ? negotiation.turnExpiresAt() : null)
                .latestOffer(negotiation == null
                        ? null : negotiationQueryService.latestOfferFor(contract, negotiation, userId))
                .counterRemaining(negotiation == null ? null : negotiation.counterRemaining())
                .firstWithPeer(isFirstWithPeer(contract))
                .concludedAt(concludedAt)
                .disburseDueAt(plus(concludedAt, DISBURSE_TTL))
                // 초대는 수락하면 바로 협상이라 PEER_JOINED를 거치지 않는다
                .joinedAt(link.getMethod() == ConnectMethod.INVITE
                        ? link.getConnectedAt() : firstTimeOf(histories, ContractStatus.PEER_JOINED))
                .expiresAt(status.isConnecting() ? expiresAt(link) : null)
                .connectedAt(link.getConnectedAt())
                .endedAt(endedBeforeSigned ? end.getCreatedAt() : null)
                .endedByRole(endedBeforeSigned && enderId != null ? enderRole(contract, link, enderId) : null)
                .closedAt(closedAt(contract, end))
                .offersPurgeAt(status == ContractStatus.ENDED ? end.getCreatedAt().plus(OFFERS_KEEP) : null)
                .pendingChange(changes == null ? null
                        : changes.open().map(open -> changes.toResponse(open, contract)).orElse(null))
                .changeLimits(changes == null ? null : changes.limits(userId))
                .build();
        // 상대가 수락하지 않은 초대는 끝난 뒤에도 상대가 초대 행에만 있다. 앱의 「다시 초대하기」가 이 아이디를 쓴다
        Long peerId = myRole == PartyRole.LENDER ? contract.getBorrowerId() : contract.getLenderId();
        boolean invitee = peerId == null && link.getMethod() == ConnectMethod.INVITE;
        if (invitee) {
            peerId = inviteRepository.findFirstByLinkIdOrderByIdDesc(link.getId()).orElseThrow().getReceiverId();
        }
        return new Detail(response, peerId, invitee);
    }

    /**
     * 상대 정보를 뺀 계약 상세. 상대 정보는 트랜잭션이 끝난 뒤 ContractDetailService가 채운다.
     *
     * @param peerId  상대가 아직 없으면 null
     * @param invitee 상대가 수락하지 않은 초대 대상인지. 초대가 끝난 뒤에도 true다
     */
    public record Detail(ContractDetailResponse response, Long peerId, boolean invitee) {
    }

    /** INT-CTR-02. 당사자가 아닌 것은 오류가 아니라 정상 응답이다. 막을지는 부르는 서비스가 정한다 */
    @Transactional(readOnly = true)
    public ContractPartyResponse getParty(Long contractId, Long userId) {
        Contract contract = contractRepository.findById(contractId)
                .orElseThrow(() -> new BusinessException(ContractErrorCode.CONTRACT_NOT_FOUND));
        PartyRole role = contract.roleOf(userId);
        if (role == null) {
            return new ContractPartyResponse(false, null, null, false, null);
        }
        ContractStatus status = contract.getStatus();
        boolean disbursed = status == ContractStatus.REPAYING || status == ContractStatus.COMPLETED;
        String docHash = status == ContractStatus.SIGNING
                ? versionRepository.findByContractIdAndVersion(contractId, ContractVersion.INITIAL_VERSION)
                        .orElseThrow().getDocHash()
                : null;
        return new ContractPartyResponse(true, role, status, disbursed, docHash);
    }

    /** INT-CTR-01. 홈 목록(API-CTR-01 scope=ACTIVE)과 같은 상태 범위를 개수 제한 없이 준다 */
    @Transactional(readOnly = true)
    public ActiveContractsResponse getActiveContracts(Long userId) {
        List<ActiveContractsResponse.Item> contracts = contractRepository
                .findActive(userId, ACTIVE_STATUSES, null, null, Limit.unlimited()).stream()
                .map(c -> new ActiveContractsResponse.Item(c.getId(), c.getContractNo(), c.getStatus()))
                .toList();
        return new ActiveContractsResponse(contracts.size(), contracts);
    }

    /** 안전 확인에서 멈춘 것은 멈춘 본인에게만 알린다. 상대에게는 흔한 종료와 구분되지 않게 QUIT으로 준다 */
    private static EndReason endReasonFor(Long userId, EndReason reason, Long enderId) {
        return reason == EndReason.SAFETY_STOP && !userId.equals(enderId) ? EndReason.QUIT : reason;
    }

    /**
     * 지금 할 일. 연결은 QR을 찍은 사람이 먼저 확인하고, 그다음 띄운 사람이 확인한다.
     * TODO(3.3.4 서명, 송금): 아직 판단할 데이터가 없는 단계는 null이다
     *
     * @param negotiation 협상 중일 때만 쓴다
     * @param changes     상환 중일 때만 쓴다
     */
    private static MyAction myAction(
            Contract contract, boolean requester, NegotiationCalculator negotiation, ChangeHistory changes,
            Long userId) {
        return switch (contract.getStatus()) {
            case WAITING_PEER, PEER_JOINED -> requester ? MyAction.WAIT_PEER : MyAction.CONFIRM_PEER;
            case PEER_CONFIRMED -> requester ? MyAction.CONFIRM_PEER : MyAction.WAIT_PEER;
            // 명세에 값이 없어 정한 것: 보내는 중에는 두 사람 모두 결과를 기다린다
            case DISBURSING -> MyAction.WAIT_MONEY;
            case COMPLETED, CANCELLED, ENDED -> MyAction.NONE;
            case NEGOTIATING -> negotiation.myActionOf(userId);
            case REPAYING -> changes.myActionOf(userId, contract.roleOf(userId));
            case SIGNING, CONCLUDED -> null;
        };
    }

    /** 합의한 뒤에 끝났으면 차례가 없다 */
    private static PartyRole turnRole(Contract contract, NegotiationCalculator negotiation) {
        Long userId = negotiation.turnUserId();
        return userId == null ? null : contract.roleOf(userId);
    }

    private boolean isFirstWithPeer(Contract contract) {
        if (contract.getLenderId() == null || contract.getBorrowerId() == null) {
            return false; // 상대가 아직 없다
        }
        return !contractRepository.existsOtherDisbursedContract(
                contract.getId(), contract.getLenderId(), contract.getBorrowerId());
    }

    private static Instant closedAt(Contract contract, ContractStatusHistory end) {
        return switch (contract.getStatus()) {
            case COMPLETED -> contract.getCompletedAt();
            case CANCELLED -> contract.getCancelledAt();
            case ENDED -> end.getCreatedAt();
            default -> null;
        };
    }

    /** 초대는 저장된 만료 시각, QR은 처음 연 때부터 3분이다 */
    private Instant expiresAt(PeerLink link) {
        return link.getMethod() == ConnectMethod.INVITE
                ? inviteRepository.findFirstByLinkIdOrderByIdDesc(link.getId()).map(Invite::getExpiresAt).orElseThrow()
                : link.qrExpiresAt();
    }

    /** 취소되거나 종료된 계약이면 그렇게 바뀐 행, 아니면 null */
    private static ContractStatusHistory endOf(Contract contract, List<ContractStatusHistory> histories) {
        ContractStatus status = contract.getStatus();
        if (status != ContractStatus.CANCELLED && status != ContractStatus.ENDED) {
            return null;
        }
        return histories.stream().filter(history -> history.getStatus() == status).findFirst()
                .orElseThrow(() -> new IllegalStateException("끝난 계약에 상태 이력이 없다: contractId=" + contract.getId()));
    }

    private static Instant firstTimeOf(List<ContractStatusHistory> histories, ContractStatus status) {
        return histories.stream()
                .filter(history -> history.getStatus() == status)
                .findFirst()
                .map(ContractStatusHistory::getCreatedAt)
                .orElse(null);
    }

    private static Instant plus(Instant time, Duration duration) {
        return time == null ? null : time.plus(duration);
    }

    /** 목록 커서. 마지막 카드의 정렬 시각(밀리초)과 계약 번호를 "시각_번호"로 잇는다 */
    private record Cursor(Instant time, Long id) {

        static String format(Instant time, Long id) {
            return time.toEpochMilli() + "_" + id;
        }

        /** 첫 쪽이면 두 값이 모두 null이다 */
        static Cursor parse(String cursor) {
            if (cursor == null) {
                return new Cursor(null, null);
            }
            try {
                String[] parts = cursor.split("_", 2);
                return new Cursor(Instant.ofEpochMilli(Long.parseLong(parts[0])), Long.valueOf(parts[1]));
            } catch (NumberFormatException | ArrayIndexOutOfBoundsException e) {
                throw new BusinessException(CommonErrorCode.VALIDATION_FAILED);
            }
        }
    }
}
