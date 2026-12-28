package com.br.contract.repository;

import com.br.contract.entity.QrIssue;
import com.br.contract.entity.QrIssueStatus;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

/** QR을 바꾸는 트랜잭션은 계약 행을 먼저 잠근다. 그래야 갱신과 스캔이 겹쳐도 차례대로 처리된다. */
public interface QrIssueRepository extends JpaRepository<QrIssue, Long> {

    Optional<QrIssue> findByTokenHash(String tokenHash);

    /** 찍힌 QR은 연결마다 많아야 하나다 */
    Optional<QrIssue> findByLinkIdAndStatus(Long linkId, QrIssueStatus status);

    /**
     * 상대가 찍은 QR로 남긴다.
     *
     * @param actor Auditor.current()
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update QrIssue q
            set q.status = SCANNED, q.updatedBy = :actor
            where q.id = :qrId and q.status = ISSUED
            """)
    int markScanned(Long qrId, String actor);

    /**
     * 새 QR을 만들기 전에 그 연결의 옛 QR을 버린다. 이미 찍힌 QR은 그대로 둔다.
     *
     * @param actor Auditor.current()
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update QrIssue q
            set q.status = EXPIRED, q.updatedBy = :actor
            where q.linkId = :linkId and q.status = ISSUED
            """)
    int expireIssued(Long linkId, String actor);
}
