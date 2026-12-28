package com.br.contract.repository;

import com.br.contract.entity.Invite;
import com.br.contract.entity.InviteStatus;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

/**
 * 초대를 바꾸는 트랜잭션은 계약 행을 먼저 잠그고(ContractRepository.findByIdForUpdate) 초대를 읽어 판단한 뒤에 아래 UPDATE를 부른다.
 * 그래서 0행이면 경합이 아니라 데이터가 어긋난 것이다. 초대 행부터 건드리면 거두기와 교착이 난다.
 * actor에는 Auditor.current()를 넘긴다.
 */
public interface InviteRepository extends JpaRepository<Invite, Long> {

    /** 한 연결의 가장 최근 초대. DB에 연결당 하나라는 제약이 없다 */
    Optional<Invite> findFirstByLinkIdOrderByIdDesc(Long linkId);

    /**
     * 받은 사람이 초대를 처음 열었다. 처음 연 시각을 지키려고 SENT일 때만 바꾼다.
     * 계약의 version은 올리지 않는다. 올리면 보낸 사람의 거두기가 VERSION_CONFLICT로 막힌다.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Invite i
            set i.status = OPENED, i.openedAt = :openedAt, i.updatedBy = :actor
            where i.id = :inviteId and i.status = SENT
            """)
    int open(Long inviteId, Instant openedAt, String actor);

    /** 받은 사람이 수락했다. 연 초대만 수락할 수 있다 */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Invite i
            set i.status = ACCEPTED, i.endedAt = :endedAt, i.updatedBy = :actor
            where i.id = :inviteId and i.status = OPENED
            """)
    int accept(Long inviteId, Instant endedAt, String actor);

    /**
     * 수락 없이 끝났다. 연 시각은 그대로 둔다.
     *
     * @param to DECLINED, WITHDRAWN, EXPIRED 가운데 하나
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Invite i
            set i.status = :to, i.endedAt = :endedAt, i.updatedBy = :actor
            where i.id = :inviteId and i.status in (SENT, OPENED)
            """)
    int close(Long inviteId, InviteStatus to, Instant endedAt, String actor);
}
