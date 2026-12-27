package com.br.contract.service;

import com.br.common.error.BusinessException;
import com.br.common.error.CommonErrorCode;
import com.br.common.persistence.Auditor;
import com.br.contract.dto.JoinResponse;
import com.br.contract.dto.QrTokenResponse;
import com.br.contract.entity.ConnectMethod;
import com.br.contract.entity.Contract;
import com.br.contract.entity.ContractStatus;
import com.br.contract.entity.ContractStatusHistory;
import com.br.contract.entity.PeerLink;
import com.br.contract.entity.QrIssue;
import com.br.contract.repository.ContractRepository;
import com.br.contract.repository.ContractStatusHistoryRepository;
import com.br.contract.repository.PeerLinkRepository;
import com.br.contract.repository.QrIssueRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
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

    private final ContractRepository contractRepository;
    private final PeerLinkRepository peerLinkRepository;
    private final QrIssueRepository qrIssueRepository;
    private final ContractStatusHistoryRepository historyRepository;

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
