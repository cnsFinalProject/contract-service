package com.br.contract.service;

import com.br.common.error.BusinessException;
import com.br.common.error.CommonErrorCode;
import com.br.common.event.EventPublisher;
import com.br.common.persistence.Auditor;
import com.br.contract.dto.CancelConnectResponse;
import com.br.contract.dto.ConnectedResponse;
import com.br.contract.dto.DeclineInviteResponse;
import com.br.contract.dto.JoinResponse;
import com.br.contract.dto.PeerConfirmResponse;
import com.br.contract.dto.QrTokenResponse;
import com.br.contract.dto.RejectConnectResponse;
import com.br.contract.entity.ConnectMethod;
import com.br.contract.entity.Contract;
import com.br.contract.entity.ContractStatus;
import com.br.contract.entity.ContractStatusHistory;
import com.br.contract.entity.EndReason;
import com.br.contract.entity.FaceToFaceRecord;
import com.br.contract.entity.Invite;
import com.br.contract.entity.InviteStatus;
import com.br.contract.entity.PartyRole;
import com.br.contract.entity.PeerAnswer;
import com.br.contract.entity.PeerConfirmation;
import com.br.contract.entity.PeerLink;
import com.br.contract.entity.PeerLinkStatus;
import com.br.contract.entity.QrIssue;
import com.br.contract.entity.QrIssueStatus;
import com.br.contract.event.SignalEvent;
import com.br.contract.event.SignalType;
import com.br.contract.repository.ContractRepository;
import com.br.contract.repository.ContractStatusHistoryRepository;
import com.br.contract.repository.FaceToFaceRecordRepository;
import com.br.contract.repository.InviteRepository;
import com.br.contract.repository.PeerConfirmationRepository;
import com.br.contract.repository.PeerLinkRepository;
import com.br.contract.repository.QrIssueRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 연결 단계의 저장. 메서드 하나가 한 트랜잭션이고, 다른 서비스를 부르는 일은 ConnectService가 한다. */
@Slf4j
@Service
@RequiredArgsConstructor
public class ConnectTransaction {

    private static final Duration QR_TTL = Duration.ofSeconds(30);
    private static final Duration INVITE_TTL = Duration.ofMinutes(3);

    private final ContractRepository contractRepository;
    private final PeerLinkRepository peerLinkRepository;
    private final QrIssueRepository qrIssueRepository;
    private final InviteRepository inviteRepository;
    private final PeerConfirmationRepository confirmationRepository;
    private final FaceToFaceRecordRepository faceToFaceRecordRepository;
    private final ContractStatusHistoryRepository historyRepository;
    private final EventPublisher eventPublisher;

    /** API-CTR-04. 연결, 계약, 첫 이력, 첫 QR을 함께 만든다 */
    @Transactional
    public JoinResponse openByQr(Long lenderId) {
        PeerLink link = peerLinkRepository.save(PeerLink.openByQr(lenderId));
        Contract contract = contractRepository.save(Contract.openByQr(link.getId(), lenderId));
        historyRepository.save(ContractStatusHistory.byUser(
                contract.getId(), null, ContractStatus.WAITING_PEER, lenderId));
        QrTokenResponse qr = issueQr(link, now());

        log.info("계약 상태 변경 contractId={} from=null to={}", contract.getId(), contract.getStatus());
        return new JoinResponse(
                contract.getId(), contract.getStatus(), qr.token(), qr.tokenExpiresAt(), qr.expiresAt());
    }

    /**
     * API-CTR-04의 초대. 연결, 계약, 첫 이력, 초대를 함께 만든다. 받은 사람은 초대 행에만 적는다.
     * 수락하지도 않은 사람이 당사자가 되면 그 사람의 홈에 계약이 뜨고 탈퇴가 막힌다.
     */
    @Transactional
    public JoinResponse sendInvite(Long senderId, PartyRole senderRole, Long receiverId, String senderNameMasked) {
        PeerLink link = peerLinkRepository.save(PeerLink.openByInvite(senderId, senderRole));
        Contract contract = contractRepository.save(Contract.openByInvite(link.getId(), senderId, senderRole));
        historyRepository.save(ContractStatusHistory.byUser(
                contract.getId(), null, ContractStatus.WAITING_PEER, senderId));
        Instant expiresAt = now().plus(INVITE_TTL);
        inviteRepository.save(Invite.send(link.getId(), senderId, receiverId, expiresAt));
        eventPublisher.publish("signal", contract.getId().toString(),
                SignalEvent.invited(contract, receiverId, senderNameMasked));

        log.info("계약 상태 변경 contractId={} from=null to={}", contract.getId(), contract.getStatus());
        return new JoinResponse(contract.getId(), contract.getStatus(), null, null, expiresAt);
    }

    /** API-CTR-12의 앞부분. 볼 수 없는 초대면 user를 부르기 전에 거절한다 */
    @Transactional(readOnly = true)
    public Long findInviteSender(Long contractId, Long userId) {
        Contract contract = contractRepository.findById(contractId)
                .orElseThrow(() -> new BusinessException(ContractErrorCode.CONTRACT_NOT_FOUND));
        return findOpenInvite(contract, userId).getSenderId();
    }

    /** @param receiverRole 받은 사람이 맡을 역할 */
    public record OpenedInvite(PartyRole receiverRole, Instant expiresAt) {
    }

    /** API-CTR-12. 처음 열 때만 연 시각을 남긴다. 계약의 version은 올리지 않는다. 올리면 보낸 사람의 거두기가 막힌다 */
    @Transactional
    public OpenedInvite openInvite(Long contractId, Long userId) {
        // 계약 행을 먼저 잠그고 다시 판단한다. user를 부르는 동안 보낸 사람이 거뒀을 수 있다
        Contract contract = contractRepository.findByIdForUpdate(contractId)
                .orElseThrow(() -> new BusinessException(ContractErrorCode.CONTRACT_NOT_FOUND));
        Invite invite = findOpenInvite(contract, userId);
        if (invite.getStatus() == InviteStatus.SENT) {
            requireOneRow(inviteRepository.open(invite.getId(), now(), Auditor.current()), contractId);
        }
        PeerLink link = peerLinkRepository.findById(contract.getLinkId()).orElseThrow();
        return new OpenedInvite(link.getRequesterRole().opposite(), invite.getExpiresAt());
    }

    /** API-CTR-13. 받은 사람이 당사자가 되고 바로 협상이 시작된다. 중간 상태가 없다 */
    @Transactional
    public ConnectedResponse acceptInvite(Long contractId, Long userId, String deviceId, String ipAddress) {
        Contract contract = contractRepository.findByIdForUpdate(contractId)
                .orElseThrow(() -> new BusinessException(ContractErrorCode.CONTRACT_NOT_FOUND));
        Invite invite = findOpenInvite(contract, userId);
        if (invite.getStatus() != InviteStatus.OPENED) {
            // 초대를 열어 보낸 사람을 확인한 뒤에만 수락할 수 있다
            throw new BusinessException(CommonErrorCode.INVALID_STATE, Map.of("status", contract.getStatus()));
        }
        Long linkId = contract.getLinkId();
        String actor = Auditor.current();
        Instant now = now();
        requireOneRow(contractRepository.acceptInvite(contractId, userId, actor), contractId);
        requireOneRow(peerLinkRepository.confirmInvite(linkId, userId, now, actor), contractId);
        requireOneRow(inviteRepository.accept(invite.getId(), now, actor), contractId);
        confirmationRepository.save(
                PeerConfirmation.ofInvite(linkId, userId, PeerAnswer.YES, now, deviceId, ipAddress));
        historyRepository.save(ContractStatusHistory.byUser(
                contractId, ContractStatus.WAITING_PEER, ContractStatus.NEGOTIATING, userId));
        publishSignal(SignalType.CONNECT_CONFIRMED, contractId, invite.getSenderId(), userId);
        log.info("계약 상태 변경 contractId={} from={} to={}",
                contractId, ContractStatus.WAITING_PEER, ContractStatus.NEGOTIATING);
        return new ConnectedResponse(ContractStatus.NEGOTIATING, PartyRole.BORROWER);
    }

    /** API-CTR-14. 받은 사람은 끝까지 당사자가 되지 않는다. 열지 않은 초대도 거절할 수 있다 */
    @Transactional
    public DeclineInviteResponse declineInvite(Long contractId, Long userId, String deviceId, String ipAddress) {
        Contract contract = contractRepository.findByIdForUpdate(contractId)
                .orElseThrow(() -> new BusinessException(ContractErrorCode.CONTRACT_NOT_FOUND));
        Invite invite = findOpenInvite(contract, userId);
        Long linkId = contract.getLinkId();
        String actor = Auditor.current();
        Instant now = now();
        requireOneRow(contractRepository.cancel(contractId, ContractStatus.WAITING_PEER, contract.getVersion(),
                EndReason.INVITE_DECLINED, now, actor), contractId);
        requireOneRow(peerLinkRepository.close(linkId, PeerLinkStatus.REJECTED, actor), contractId);
        requireOneRow(inviteRepository.close(invite.getId(), InviteStatus.DECLINED, now, actor), contractId);
        confirmationRepository.save(
                PeerConfirmation.ofInvite(linkId, userId, PeerAnswer.NO, now, deviceId, ipAddress));
        historyRepository.save(ContractStatusHistory.byUser(
                contractId, ContractStatus.WAITING_PEER, ContractStatus.CANCELLED, userId));
        publishSignal(SignalType.CONNECT_REJECTED, contractId, invite.getSenderId());
        log.info("계약 상태 변경 contractId={} from={} to={}",
                contractId, ContractStatus.WAITING_PEER, ContractStatus.CANCELLED);
        return new DeclineInviteResponse(ContractStatus.CANCELLED);
    }

    /** API-CTR-05. 상태가 그대로라 계약의 version은 올리지 않는다. 올리면 띄운 사람의 취소가 30초마다 막힌다 */
    @Transactional
    public QrTokenResponse refreshQr(Long contractId, Long userId) {
        // 계약 행을 먼저 잠근다. 상대가 찍는 중이면 끝날 때까지 기다렸다가 바뀐 상태를 읽는다
        Contract contract = contractRepository.findByIdForUpdate(contractId)
                .orElseThrow(() -> new BusinessException(ContractErrorCode.CONTRACT_NOT_FOUND));
        if (contract.roleOf(userId) == null) {
            throw new BusinessException(CommonErrorCode.NOT_PARTY);
        }
        PeerLink link = peerLinkRepository.findById(contract.getLinkId()).orElseThrow();
        if (contract.getStatus() != ContractStatus.WAITING_PEER || link.getMethod() != ConnectMethod.QR) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE, Map.of("status", contract.getStatus()));
        }
        Instant now = now();
        if (!now.isBefore(link.qrExpiresAt())) {
            throw new BusinessException(ContractErrorCode.JOIN_EXPIRED);
        }
        qrIssueRepository.expireIssued(link.getId(), Auditor.current());
        return issueQr(link, now);
    }

    /** API-CTR-06의 앞부분. 찍을 수 없는 QR이면 user를 부르기 전에 거절한다 */
    @Transactional(readOnly = true)
    public Contract findContractToScan(String token, Long userId) {
        QrIssue qr = findQr(token);
        Contract contract = contractRepository.findByLinkId(qr.getLinkId()).orElseThrow();
        checkScan(qr, contract, userId);
        return contract;
    }

    /**
     * API-CTR-06. 같은 사람이 응답을 못 받아 다시 찍었으면 아무것도 바꾸지 않는다.
     *
     * @return 연결된 시각. 다시 찍었으면 처음 값
     */
    @Transactional
    public Instant scan(Long contractId, String token, Long userId) {
        // 계약 행을 먼저 잠그고 다시 판단한다. user를 부르는 동안 남이 찍거나, QR이 바뀌거나, 취소됐을 수 있다
        Contract contract = contractRepository.findByIdForUpdate(contractId).orElseThrow();
        QrIssue qr = findQr(token);
        if (checkScan(qr, contract, userId) == Scan.FIRST) {
            joinPeer(contract, qr, userId);
        }
        return joinedAt(contractId);
    }

    /** API-CTR-07. 찍은 사람이 「맞아요」를 누른다 */
    @Transactional
    public PeerConfirmResponse confirm(Long contractId, Long userId, String deviceId) {
        Contract contract = findMyTurn(contractId, userId, ContractStatus.PEER_JOINED);
        Instant now = now();
        changeStatus(contract, ContractStatus.PEER_CONFIRMED, userId);
        confirmationRepository.save(
                PeerConfirmation.of(contract.getLinkId(), userId, PeerAnswer.YES, now, deviceId));
        publishSignal(SignalType.CONNECT_PEER_CONFIRMED, contractId, peerOf(contract, userId));
        return new PeerConfirmResponse(ContractStatus.PEER_CONFIRMED, now);
    }

    /** API-CTR-08. 띄운 사람이 「맞아요」를 누르면 연결이 끝나고 협상이 시작된다. 대면 기록도 이때 한 번 남긴다 */
    @Transactional
    public ConnectedResponse approve(Long contractId, Long userId, String deviceId) {
        Contract contract = findMyTurn(contractId, userId, ContractStatus.PEER_CONFIRMED);
        Long linkId = contract.getLinkId();
        Long borrowerId = contract.getBorrowerId();
        QrIssue scannedQr = qrIssueRepository.findByLinkIdAndStatus(linkId, QrIssueStatus.SCANNED).orElseThrow();
        // 이 요청에는 빌려주는 사람의 기기만 온다. 빌리는 사람의 기기는 「맞아요」를 누를 때 받아 두었다
        String borrowerDeviceId = confirmationRepository.findByLinkIdAndUserId(linkId, borrowerId).orElseThrow()
                .getDeviceId();
        Instant now = now();

        changeStatus(contract, ContractStatus.NEGOTIATING, userId);
        requireOneRow(peerLinkRepository.confirm(linkId, now, Auditor.current()), contractId);
        confirmationRepository.save(PeerConfirmation.of(linkId, userId, PeerAnswer.YES, now, deviceId));
        faceToFaceRecordRepository.save(FaceToFaceRecord.of(
                contract, scannedQr, joinedAt(contractId), deviceId, borrowerDeviceId, now));
        publishSignal(SignalType.CONNECT_CONFIRMED, contractId, contract.getLenderId(), borrowerId);
        return new ConnectedResponse(ContractStatus.NEGOTIATING, PartyRole.BORROWER);
    }

    /** API-CTR-09. 자기 차례에 「아니에요」를 누른다 */
    @Transactional
    public RejectConnectResponse reject(Long contractId, Long userId, String deviceId) {
        Contract contract = findMyTurn(
                contractId, userId, ContractStatus.PEER_JOINED, ContractStatus.PEER_CONFIRMED);
        ContractStatus from = contract.getStatus();
        String actor = Auditor.current();
        Instant now = now();
        requireOneRow(contractRepository.cancel(
                contractId, from, contract.getVersion(), EndReason.CONNECT_REJECTED, now, actor), contractId);
        requireOneRow(peerLinkRepository.close(contract.getLinkId(), PeerLinkStatus.REJECTED, actor), contractId);
        confirmationRepository.save(
                PeerConfirmation.of(contract.getLinkId(), userId, PeerAnswer.NO, now, deviceId));
        historyRepository.save(ContractStatusHistory.byUser(contractId, from, ContractStatus.CANCELLED, userId));
        publishSignal(SignalType.CONNECT_REJECTED, contractId, peerOf(contract, userId));
        log.info("계약 상태 변경 contractId={} from={} to={}", contractId, from, ContractStatus.CANCELLED);
        return new RejectConnectResponse(ContractStatus.CANCELLED, EndReason.CONNECT_REJECTED);
    }

    /**
     * API-CTR-10. 연결 단계면 두 사람 모두 끊을 수 있고, 3분이 지나도 받는다. 막으면 그 계약을 끝낼 방법이 없다.
     * 초대는 보낸 사람만 당사자라 보낸 사람만 거둘 수 있고, 받은 사람이 열어 본 뒤에도 수락하기 전이면 된다.
     *
     * @param version 앱이 마지막으로 읽은 값. 그사이 상대가 찍었으면 다르고, 확인하지 않은 상대와의 연결을 끊지 않는다
     */
    @Transactional
    public CancelConnectResponse cancel(Long contractId, Long userId, int version) {
        Contract contract = contractRepository.findByIdForUpdate(contractId)
                .orElseThrow(() -> new BusinessException(ContractErrorCode.CONTRACT_NOT_FOUND));
        if (contract.roleOf(userId) == null) {
            throw new BusinessException(CommonErrorCode.NOT_PARTY);
        }
        ContractStatus from = contract.getStatus();
        PeerLink link = peerLinkRepository.findById(contract.getLinkId()).orElseThrow();
        if (!from.isConnecting()) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE, Map.of("status", from));
        }
        if (contract.getVersion() != version) {
            throw new BusinessException(ContractErrorCode.VERSION_CONFLICT);
        }
        boolean invited = link.getMethod() == ConnectMethod.INVITE;
        EndReason endReason = invited ? EndReason.INVITE_WITHDRAWN : EndReason.CONNECT_CANCELLED;
        String actor = Auditor.current();
        Instant now = now();
        requireOneRow(contractRepository.cancel(contractId, from, version, endReason, now, actor), contractId);
        requireOneRow(peerLinkRepository.close(link.getId(), PeerLinkStatus.CANCELLED, actor), contractId);
        historyRepository.save(ContractStatusHistory.byUser(contractId, from, ContractStatus.CANCELLED, userId));
        if (invited) {
            withdrawInvite(contractId, link.getId(), now, actor);
        } else {
            qrIssueRepository.expireIssued(link.getId(), actor);
            Long peerId = peerOf(contract, userId);
            if (peerId != null) {
                publishSignal(SignalType.CONNECT_CANCELLED, contractId, peerId);
            }
        }
        log.info("계약 상태 변경 contractId={} from={} to={}", contractId, from, ContractStatus.CANCELLED);
        return new CancelConnectResponse(ContractStatus.CANCELLED, endReason);
    }

    /** 초대 행을 거둔 것으로 끝내고 받은 사람의 화면을 바꾼다. 받은 사람은 계약에 없어 초대에서 읽는다 */
    private void withdrawInvite(Long contractId, Long linkId, Instant now, String actor) {
        Invite invite = inviteRepository.findFirstByLinkIdOrderByIdDesc(linkId).orElseThrow();
        requireOneRow(inviteRepository.close(invite.getId(), InviteStatus.WITHDRAWN, now, actor), contractId);
        Contract cancelled = contractRepository.findById(contractId).orElseThrow();
        eventPublisher.publish("signal", contractId.toString(),
                SignalEvent.withdrawn(cancelled, invite.getReceiverId()));
    }

    /**
     * 이 사람이 받았고 아직 답할 수 있는 초대를 찾는다. 구조 문서 7장의 판단 순서다.
     * 받은 사람이 아니면 초대가 어떤 상태인지도 알려 주지 않는다. 보낸 사람 본인이어도 같다.
     *
     * @return 상태가 SENT이거나 OPENED인 초대
     */
    private Invite findOpenInvite(Contract contract, Long userId) {
        Invite invite = inviteRepository.findFirstByLinkIdOrderByIdDesc(contract.getLinkId()).orElse(null);
        if (invite == null || !userId.equals(invite.getReceiverId())) {
            throw new BusinessException(ContractErrorCode.NOT_INVITEE);
        }
        InviteStatus status = invite.getStatus();
        if (status == InviteStatus.WITHDRAWN) {
            throw new BusinessException(ContractErrorCode.INVITE_WITHDRAWN);
        }
        boolean waiting = status == InviteStatus.SENT || status == InviteStatus.OPENED;
        // 만료 작업(3.3.8)이 돌기 전에도 3분이 지났으면 만료로 답한다
        if (status == InviteStatus.EXPIRED || (waiting && !now().isBefore(invite.getExpiresAt()))) {
            throw new BusinessException(ContractErrorCode.INVITE_EXPIRED);
        }
        if (!waiting) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE, Map.of("status", contract.getStatus()));
        }
        return invite;
    }

    private void joinPeer(Contract contract, QrIssue qr, Long userId) {
        Long contractId = contract.getId();
        String actor = Auditor.current();
        requireOneRow(contractRepository.join(contractId, userId, actor), contractId);
        requireOneRow(qrIssueRepository.markScanned(qr.getId(), actor), contractId);
        requireOneRow(peerLinkRepository.pair(contract.getLinkId(), userId, actor), contractId);
        historyRepository.save(ContractStatusHistory.byUser(
                contractId, ContractStatus.WAITING_PEER, ContractStatus.PEER_JOINED, userId));
        publishSignal(SignalType.CONNECT_JOINED, contractId, contract.getLenderId());
        log.info("계약 상태 변경 contractId={} from={} to={}",
                contractId, ContractStatus.WAITING_PEER, ContractStatus.PEER_JOINED);
    }

    /**
     * 계약 행을 잠그고, 지금이 이 사람의 차례인지 본다. 찍은 사람이 먼저 답하고 그다음 띄운 사람이 답한다.
     * 내 차례가 아니거나 연 지 3분이 지났으면 INVALID_STATE다.
     */
    private Contract findMyTurn(Long contractId, Long userId, ContractStatus... allowed) {
        Contract contract = contractRepository.findByIdForUpdate(contractId)
                .orElseThrow(() -> new BusinessException(ContractErrorCode.CONTRACT_NOT_FOUND));
        if (contract.roleOf(userId) == null) {
            throw new BusinessException(CommonErrorCode.NOT_PARTY);
        }
        PeerLink link = peerLinkRepository.findById(contract.getLinkId()).orElseThrow();
        ContractStatus status = contract.getStatus();
        Long turnUserId = status == ContractStatus.PEER_JOINED ? link.getPeerId() : link.getRequesterId();
        if (!List.of(allowed).contains(status) || !userId.equals(turnUserId)
                || !now().isBefore(link.qrExpiresAt())) {
            throw new BusinessException(CommonErrorCode.INVALID_STATE, Map.of("status", status));
        }
        return contract;
    }

    private void changeStatus(Contract contract, ContractStatus to, Long userId) {
        Long contractId = contract.getId();
        ContractStatus from = contract.getStatus();
        requireOneRow(contractRepository.changeStatus(contractId, from, to, Auditor.current()), contractId);
        historyRepository.save(ContractStatusHistory.byUser(contractId, from, to, userId));
        log.info("계약 상태 변경 contractId={} from={} to={}", contractId, from, to);
    }

    private static Long peerOf(Contract contract, Long userId) {
        return userId.equals(contract.getLenderId()) ? contract.getBorrowerId() : contract.getLenderId();
    }

    /** 상대가 QR을 찍어 연결된 시각 */
    private Instant joinedAt(Long contractId) {
        return historyRepository.findByContractIdOrderById(contractId).stream()
                .filter(h -> h.getStatus() == ContractStatus.PEER_JOINED).findFirst().orElseThrow()
                .getCreatedAt().truncatedTo(ChronoUnit.MILLIS);
    }

    /** 상태를 바꾼 뒤에 부른다. UPDATE 문이 바꾼 version과 당사자를 다시 읽어 싣는다 */
    private void publishSignal(SignalType type, Long contractId, Long... targetUserIds) {
        Contract contract = contractRepository.findById(contractId).orElseThrow();
        eventPublisher.publish("signal", contractId.toString(),
                SignalEvent.screenOnly(type, contract, targetUserIds));
    }

    private QrIssue findQr(String token) {
        return qrIssueRepository.findByTokenHash(QrTokens.hash(token))
                .orElseThrow(() -> new BusinessException(ContractErrorCode.JOIN_EXPIRED));
    }

    private enum Scan { FIRST, RETRY }

    /** 구조 문서 3장의 판단 순서. QR의 만료 시각은 연결의 3분을 넘지 않으므로 QR의 시각만 본다 */
    private static Scan checkScan(QrIssue qr, Contract contract, Long userId) {
        if (qr.getRequesterId().equals(userId)) {
            throw new BusinessException(ContractErrorCode.SELF_SCAN);
        }
        if (qr.getStatus() == QrIssueStatus.SCANNED) {
            if (contract.getStatus() == ContractStatus.PEER_JOINED && userId.equals(contract.getBorrowerId())) {
                return Scan.RETRY;
            }
            throw new BusinessException(ContractErrorCode.JOIN_ALREADY_USED);
        }
        if (qr.getStatus() != QrIssueStatus.ISSUED || !now().isBefore(qr.getExpiresAt())
                || contract.getStatus() != ContractStatus.WAITING_PEER) {
            throw new BusinessException(ContractErrorCode.JOIN_EXPIRED);
        }
        return Scan.FIRST;
    }

    /** 계약 행을 잠그고 상태를 본 뒤라 0행이면 경합이 아니라 데이터가 어긋난 것이다. 모두 되돌린다 */
    private static void requireOneRow(int updatedRows, Long contractId) {
        if (updatedRows != 1) {
            throw new IllegalStateException("계약과 연결, QR의 상태가 어긋남 contractId=" + contractId);
        }
    }

    /** QR 값은 30초 동안 쓰고, 연결의 만료 시각을 넘지 않는다 */
    private QrTokenResponse issueQr(PeerLink link, Instant now) {
        String token = QrTokens.generate();
        Instant connectExpiresAt = link.qrExpiresAt();
        Instant tokenExpiresAt = now.plus(QR_TTL);
        if (tokenExpiresAt.isAfter(connectExpiresAt)) {
            tokenExpiresAt = connectExpiresAt;
        }
        qrIssueRepository.save(QrIssue.issue(
                link.getId(), link.getRequesterId(), QrTokens.hash(token), tokenExpiresAt));
        return new QrTokenResponse(token, tokenExpiresAt, connectExpiresAt);
    }

    /** DB가 밀리초까지만 저장하므로 응답에도 같은 값이 나가게 자른다 */
    private static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MILLIS);
    }
}
