package com.br.contract.service;

import com.br.common.error.BusinessException;
import com.br.common.error.CommonErrorCode;
import com.br.common.error.ErrorResponse.FieldError;
import com.br.common.event.EventPublisher;
import com.br.common.persistence.Auditor;
import com.br.contract.dto.ContractEndResponse;
import com.br.contract.dto.MyAction;
import com.br.contract.dto.OfferAgreeRequest;
import com.br.contract.dto.OfferAgreeResponse;
import com.br.contract.dto.OfferProposeRequest;
import com.br.contract.dto.OfferProposeResponse;
import com.br.contract.dto.OfferTermsResponse;
import com.br.contract.dto.OfferWithdrawResponse;
import com.br.contract.entity.ConnectMethod;
import com.br.contract.entity.Contract;
import com.br.contract.entity.ContractStatus;
import com.br.contract.entity.ContractStatusHistory;
import com.br.contract.entity.ContractVersion;
import com.br.contract.entity.EndReason;
import com.br.contract.entity.Offer;
import com.br.contract.entity.OfferInstallment;
import com.br.contract.entity.OfferStatus;
import com.br.contract.entity.PeerLink;
import com.br.contract.event.ContractEndedEvent;
import com.br.contract.event.SignalEvent;
import com.br.contract.event.SignalType;
import com.br.contract.repository.ContractRepository;
import com.br.contract.repository.ContractStatusHistoryRepository;
import com.br.contract.repository.ContractVersionRepository;
import com.br.contract.repository.OfferInstallmentRepository;
import com.br.contract.repository.OfferRepository;
import com.br.contract.repository.PeerLinkRepository;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 협상의 저장. 메서드 하나가 한 트랜잭션이고, 다른 서비스를 부르는 일은 NegotiationService가 한다.
 * 계약 행을 잠그는 것이 트랜잭션의 첫 조회여야 한다. 다른 조회를 먼저 하면 잠근 뒤에도 옛 제안 목록이 나온다(REPEATABLE READ).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NegotiationTransaction {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    private final ContractRepository contractRepository;
    private final PeerLinkRepository peerLinkRepository;
    private final OfferRepository offerRepository;
    private final OfferInstallmentRepository installmentRepository;
    private final ContractVersionRepository versionRepository;
    private final ContractStatusHistoryRepository historyRepository;
    private final NegotiationQueryService negotiationQueryService;
    private final OfferTermsValidator termsValidator;
    private final EventPublisher eventPublisher;

    /**
     * API-CTR-15의 앞부분. 보낼 수 없는 제안이면 user를 부르기 전에 거절한다.
     *
     * @return 두 사람이 연결한 방법
     */
    @Transactional(readOnly = true)
    public ConnectMethod checkPropose(Long contractId, Long userId, OfferProposeRequest request) {
        Contract contract = contractRepository.findById(contractId)
                .orElseThrow(() -> new BusinessException(ContractErrorCode.CONTRACT_NOT_FOUND));
        PeerLink link = linkOf(contract);
        requireProposable(contract, link, userId, request);
        return link.getMethod();
    }

    /** API-CTR-15. 답을 기다리던 제안이 있으면 COUNTERED로 닫고 새 제안을 더한다 */
    @Transactional
    public OfferProposeResponse propose(
            Long contractId, Long userId, OfferProposeRequest request, String proposerNameMasked) {
        Contract contract = lock(contractId);
        PeerLink link = linkOf(contract);
        NegotiationCalculator negotiation = requireProposable(contract, link, userId, request);

        String actor = Auditor.current();
        requireOneRow(contractRepository.increaseVersion(contractId, actor), contractId);
        Offer previous = negotiation.latest();
        if (previous != null && previous.getStatus() == OfferStatus.PROPOSED) {
            answer(previous, OfferStatus.COUNTERED);
        }
        Offer offer = offerRepository.save(Offer.propose(contractId, negotiation.nextSequence(), userId,
                request.amount(), request.dueDate(), request.installments().size(), request.message()));
        installmentRepository.saveAll(request.installments().stream()
                .map(i -> OfferInstallment.of(offer.getId(), i.seq(), i.dueDate(), i.amount())).toList());

        Contract changed = contractRepository.findById(contractId).orElseThrow();
        eventPublisher.publish("signal", contractId.toString(), SignalEvent.offerSent(changed,
                peerOf(contract, userId), link.getMethod() == ConnectMethod.QR, proposerNameMasked));
        log.info("조건 제안 contractId={} offerId={}", contractId, offer.getId());

        NegotiationCalculator now = negotiationQueryService.read(changed, link.getConnectedAt());
        return new OfferProposeResponse(negotiationQueryService.toResponse(changed, now, offer),
                now.counterRemaining(), now.turnExpiresAt());
    }

    /**
     * API-CTR-16. 상대가 답하기 전인 내 마지막 제안만 거둔다. 거두면 차례가 다시 나에게 온다.
     * 거두기 전에 있던 상대의 제안은 COUNTERED 그대로라, 그 제안에 다시 답할 수는 없다.
     */
    @Transactional
    public OfferWithdrawResponse withdraw(Long contractId, Long offerId, Long userId, int version) {
        Contract contract = lock(contractId);
        requireNegotiating(contract, userId, version);
        PeerLink link = linkOf(contract);
        NegotiationCalculator negotiation = negotiationQueryService.read(contract, link.getConnectedAt());
        Offer latest = negotiation.latest();
        if (latest == null || !latest.getId().equals(offerId) || !latest.getProposerId().equals(userId)
                || latest.getStatus() != OfferStatus.PROPOSED || isExpired(negotiation)) {
            throw invalidState(contract);
        }
        if (negotiation.withdrawRemaining(userId) == 0) {
            throw new BusinessException(ContractErrorCode.WITHDRAW_LIMIT_EXCEEDED);
        }

        requireOneRow(contractRepository.increaseVersion(contractId, Auditor.current()), contractId);
        answer(latest, OfferStatus.WITHDRAWN);
        publishSignal(SignalType.OFFER_WITHDRAWN, contractId, peerOf(contract, userId));
        log.info("제안 철회 contractId={} offerId={}", contractId, offerId);

        NegotiationCalculator now = negotiationQueryService.read(contract, link.getConnectedAt());
        return new OfferWithdrawResponse(negotiationQueryService.toResponse(contract, now, now.latest()));
    }

    /**
     * API-CTR-18의 앞부분. 합의할 수 있는지 읽기만 해서 보고, 원문을 만들 때 쓸 값을 준다.
     * 답 기한은 여기서만 본다. 원문을 만드는 동안 24시간이 지나도 제때 누른 합의는 받는다.
     */
    @Transactional(readOnly = true)
    public Agreement checkAgree(Long contractId, Long userId, OfferAgreeRequest request) {
        Contract contract = contractRepository.findById(contractId)
                .orElseThrow(() -> new BusinessException(ContractErrorCode.CONTRACT_NOT_FOUND));
        requireNegotiating(contract, userId, request.version());
        NegotiationCalculator negotiation = readNegotiation(contract);
        Offer offer = requireOfferToRespond(contract, negotiation, userId, request.offerId());
        if (isExpired(negotiation)) {
            throw invalidState(contract);
        }
        OfferTermsResponse terms = negotiationQueryService.toResponse(contract, negotiation, offer).terms();
        requireFirstDueAhead(terms);
        return new Agreement(contract.getLenderId(), contract.getBorrowerId(), contractNoOf(contract), terms);
    }

    /**
     * 원문을 만들기 전에 읽은 합의 내용. 아직 아무것도 저장하지 않았다.
     *
     * @param contractNo 합의하면 저장할 문서번호
     */
    public record Agreement(Long lenderId, Long borrowerId, String contractNo, OfferTermsResponse terms) {
    }

    /**
     * API-CTR-18의 뒷부분. 원문을 만드는 동안 상대가 제안을 거두거나 협상을 끝냈을 수 있어 잠그고 다시 확인한다.
     *
     * @param docHash document가 만든 원문의 지문
     */
    @Transactional
    public OfferAgreeResponse agree(
            Long contractId, Long userId, OfferAgreeRequest request, Agreement agreement, String docHash) {
        Contract contract = lock(contractId);
        requireNegotiating(contract, userId, request.version());
        Offer offer = requireOfferToRespond(contract, readNegotiation(contract), userId, request.offerId());
        OfferTermsResponse terms = agreement.terms();
        requireFirstDueAhead(terms);

        // 버전 행의 외래 키가 수락된 제안을 요구해 제안을 먼저 바꾼다
        answer(offer, OfferStatus.ACCEPTED);
        requireOneRow(contractRepository.agree(contractId, agreement.contractNo(), terms.amount(), terms.dueDate(),
                offer.getRepaymentType(), offer.getInstallmentCount(), Auditor.current()), contractId);
        versionRepository.save(ContractVersion.initial(contractId, agreement.contractNo(), offer.getId(),
                new ContractVersion.Terms(terms.amount(), terms.dueDate(), terms.installments().stream()
                        .map(i -> new ContractVersion.Installment(i.seq(), i.dueDate(), i.amount())).toList()),
                docHash));
        historyRepository.save(ContractStatusHistory.byUser(
                contractId, ContractStatus.NEGOTIATING, ContractStatus.SIGNING, userId));
        publishSignal(SignalType.AGREED, contractId, peerOf(contract, userId));
        log.info("계약 상태 변경 contractId={} from={} to={}",
                contractId, ContractStatus.NEGOTIATING, ContractStatus.SIGNING);
        return new OfferAgreeResponse(ContractStatus.SIGNING, agreement.contractNo(), terms);
    }

    /**
     * 차용증 문서번호. 합의에 실패하고 다시 누르면 document가 처음 만든 원문을 찾을 수 있게, 저장하지 않고도 늘 같은 값이 나와야 한다.
     */
    private static String contractNoOf(Contract contract) {
        return "L-%s-%04d".formatted(
                contract.getCreatedAt().atZone(KST).toLocalDate().format(DateTimeFormatter.BASIC_ISO_DATE),
                contract.getId());
    }

    /**
     * API-CTR-19. 거절은 제안에 답할 차례일 때만 받고, 「모르는 사람이에요」와 「그만두기」는 두 사람 모두 서명을 마치기 전이면 언제든 받는다.
     *
     * @param version 거절일 때만 쓴다. 앱이 보지 못한 제안을 거절하지 않게 한다
     */
    @Transactional
    public ContractEndResponse end(Long contractId, Long userId, EndReason reason, Integer version) {
        Contract contract = lock(contractId);
        if (reason == EndReason.REJECTED) {
            requireNegotiating(contract, userId, version);
            NegotiationCalculator negotiation = readNegotiation(contract);
            if (negotiation.myActionOf(userId) != MyAction.RESPOND_OFFER || isExpired(negotiation)) {
                throw invalidState(contract);
            }
            answer(negotiation.latest(), OfferStatus.REJECTED);
        } else {
            requireParty(contract, userId);
            if (contract.getStatus() != ContractStatus.NEGOTIATING && contract.getStatus() != ContractStatus.SIGNING) {
                throw invalidState(contract);
            }
        }
        end(contract, reason, userId);
        return new ContractEndResponse(ContractStatus.ENDED, reason);
    }

    /** 이 사람이 답할 차례이고 앱이 본 그 제안인지 */
    private static Offer requireOfferToRespond(
            Contract contract, NegotiationCalculator negotiation, Long userId, Long offerId) {
        if (negotiation.myActionOf(userId) != MyAction.RESPOND_OFFER) {
            throw invalidState(contract);
        }
        if (!negotiation.latest().getId().equals(offerId)) {
            throw new BusinessException(ContractErrorCode.VERSION_CONFLICT);
        }
        return negotiation.latest();
    }

    /** 제안할 때는 맞던 날짜도 답을 기다리는 24시간 사이에 될 수 있다. 협상은 그대로라 날짜를 고쳐 다시 제안할 수 있다 */
    private static void requireFirstDueAhead(OfferTermsResponse terms) {
        if (!terms.installments().getFirst().dueDate().isAfter(LocalDate.now(KST))) {
            throw new BusinessException(ContractErrorCode.OFFER_DATE_PASSED);
        }
    }

    private NegotiationCalculator readNegotiation(Contract contract) {
        return negotiationQueryService.read(contract, linkOf(contract).getConnectedAt());
    }

    /** 당사자, 상태, version, 차례와 기한, 남은 횟수, 조건 순서로 본다. 이미 낡은 화면이면 조건이 틀렸다고 하지 않고 먼저 알린다 */
    private NegotiationCalculator requireProposable(
            Contract contract, PeerLink link, Long userId, OfferProposeRequest request) {
        requireNegotiating(contract, userId, request.version());
        NegotiationCalculator negotiation = negotiationQueryService.read(contract, link.getConnectedAt());
        if (negotiation.myActionOf(userId) == MyAction.WAIT_OFFER || isExpired(negotiation)) {
            throw invalidState(contract);
        }
        // 앱은 다 쓰면 「역제안」을 막는다. 협상은 그대로라 받은 제안에 합의하거나 거절할 수 있다
        if (negotiation.counterRemaining() == 0) {
            throw new BusinessException(ContractErrorCode.COUNTER_LIMIT_EXCEEDED);
        }
        List<FieldError> errors = termsValidator.validate(request, LocalDate.now(KST));
        if (!errors.isEmpty()) {
            throw new TermsInvalidException(errors);
        }
        return negotiation;
    }

    private static void requireNegotiating(Contract contract, Long userId, int version) {
        requireParty(contract, userId);
        if (contract.getStatus() != ContractStatus.NEGOTIATING) {
            throw invalidState(contract);
        }
        requireVersion(contract, version);
    }

    private static void requireParty(Contract contract, Long userId) {
        if (contract.roleOf(userId) == null) {
            throw new BusinessException(CommonErrorCode.NOT_PARTY);
        }
    }

    /** 앱이 본 뒤에 상대가 먼저 움직였으면 다르다 */
    private static void requireVersion(Contract contract, int version) {
        if (contract.getVersion() != version) {
            throw new BusinessException(ContractErrorCode.VERSION_CONFLICT);
        }
    }

    /** 만료 작업(3.3.8)이 아직 끝내지 않았어도 24시간이 지났으면 답할 수 없다 */
    private static boolean isExpired(NegotiationCalculator negotiation) {
        Instant expiresAt = negotiation.turnExpiresAt();
        return expiresAt != null && !Instant.now().isBefore(expiresAt);
    }

    private static BusinessException invalidState(Contract contract) {
        return new BusinessException(CommonErrorCode.INVALID_STATE, Map.of("status", contract.getStatus()));
    }

    private Contract lock(Long contractId) {
        return contractRepository.findByIdForUpdate(contractId)
                .orElseThrow(() -> new BusinessException(ContractErrorCode.CONTRACT_NOT_FOUND));
    }

    private PeerLink linkOf(Contract contract) {
        return peerLinkRepository.findById(contract.getLinkId()).orElseThrow();
    }

    /** 답을 기다리는 제안을 닫는다 */
    private void answer(Offer offer, OfferStatus to) {
        requireOneRow(offerRepository.answer(offer.getId(), offer.getContractId(), to, Auditor.current()),
                offer.getContractId());
    }

    /** 협상을 끝낸다. 합의한 원문이 있으면 document가 이벤트를 받아 30일 뒤에 지운다 */
    private void end(Contract contract, EndReason reason, Long userId) {
        Long contractId = contract.getId();
        ContractStatus from = contract.getStatus();
        requireOneRow(contractRepository.end(contractId, from, reason, Auditor.current()), contractId);
        ContractStatusHistory history = historyRepository.save(
                ContractStatusHistory.byUser(contractId, from, ContractStatus.ENDED, userId));
        publishSignal(SignalType.ENDED, contractId, peerOf(contract, userId));
        // 앱이 보여 주는 삭제 날짜(offersPurgeAt)와 document가 지우는 날짜가 같도록 이력에 저장된 시각을 싣는다
        eventPublisher.publish("contract-ended", contractId.toString(),
                new ContractEndedEvent(contractId, history.getCreatedAt().truncatedTo(ChronoUnit.MILLIS)));
        log.info("계약 상태 변경 contractId={} from={} to={}", contractId, from, ContractStatus.ENDED);
    }

    private static Long peerOf(Contract contract, Long userId) {
        return userId.equals(contract.getLenderId()) ? contract.getBorrowerId() : contract.getLenderId();
    }

    /** 계약을 바꾼 뒤에 부른다. UPDATE 문이 바꾼 version을 다시 읽어 싣는다 */
    private void publishSignal(SignalType type, Long contractId, Long targetUserId) {
        Contract contract = contractRepository.findById(contractId).orElseThrow();
        eventPublisher.publish("signal", contractId.toString(), SignalEvent.screenOnly(type, contract, targetUserId));
    }

    /** 계약 행을 잠그고 상태를 본 뒤라 0행이면 경합이 아니라 데이터가 어긋난 것이다. 모두 되돌린다 */
    private static void requireOneRow(int updatedRows, Long contractId) {
        if (updatedRows != 1) {
            throw new IllegalStateException("계약과 제안의 상태가 어긋남 contractId=" + contractId);
        }
    }
}
