package com.br.contract.repository;

import com.br.contract.entity.PeerLink;
import com.br.contract.entity.PeerLinkStatus;
import java.time.Instant;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

/**
 * 연결 상태는 계약의 상태를 바꾼 뒤 같은 트랜잭션에서 바꾼다. 누가 먼저였는지는 계약의 UPDATE가 가린다.
 * 그래서 여기서 0행이면 계약과 연결이 어긋난 것이고, 예외를 던져 계약 변경까지 되돌려야 한다.
 * actor에는 Auditor.current()를 넘긴다.
 */
public interface PeerLinkRepository extends JpaRepository<PeerLink, Long> {

    /** 상대가 정해짐 */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update PeerLink l
            set l.status = PAIRED, l.peerId = :peerId, l.updatedBy = :actor
            where l.id = :linkId and l.status = OPEN
            """)
    int pair(Long linkId, Long peerId, String actor);

    /** 두 사람 확인이 끝남 */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update PeerLink l
            set l.status = CONFIRMED, l.connectedAt = :connectedAt, l.updatedBy = :actor
            where l.id = :linkId and l.status = PAIRED
            """)
    int confirm(Long linkId, Instant connectedAt, String actor);

    /** 초대 수락. 상대가 정해지면서 바로 확인이 끝난다 */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update PeerLink l
            set l.status = CONFIRMED, l.peerId = :peerId, l.connectedAt = :connectedAt, l.updatedBy = :actor
            where l.id = :linkId and l.status = OPEN and l.method = INVITE
            """)
    int confirmInvite(Long linkId, Long peerId, Instant connectedAt, String actor);

    /**
     * 협상 전에 연결이 끝남.
     *
     * @param to REJECTED, CANCELLED, EXPIRED 가운데 하나
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update PeerLink l
            set l.status = :to, l.updatedBy = :actor
            where l.id = :linkId and l.status in (OPEN, PAIRED)
            """)
    int close(Long linkId, PeerLinkStatus to, String actor);
}
