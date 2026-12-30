package com.br.contract.repository;

import com.br.contract.entity.Contract;
import com.br.contract.entity.ContractStatus;
import com.br.contract.entity.EndReason;
import com.br.contract.entity.RepaymentType;
import jakarta.persistence.LockModeType;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface ContractRepository extends JpaRepository<Contract, Long> {

    /** 빌린 계약 가운데 그 상태인 것. 만든 차례로 나온다. */
    List<Contract> findByBorrowerIdAndStatusOrderById(Long borrowerId, ContractStatus status);

    /**
     * 두 사람 사이에 실제로 돈이 오간 다른 계약이 있는지 본다(API firstWithPeer의 반대). 누가 빌려줬는지는 따지지 않는다.
     */
    @Query("""
            select count(c) > 0 from Contract c
            where c.id <> :contractId
              and c.status in (REPAYING, COMPLETED)
              and ((c.lenderId = :userId and c.borrowerId = :peerId)
                or (c.lenderId = :peerId and c.borrowerId = :userId))
            """)
    boolean existsOtherDisbursedContract(Long contractId, Long userId, Long peerId);

    /** 홈 목록. 최근에 바뀐 순이다. 첫 쪽이면 커서 값 두 개가 null이다 */
    @Query("""
            select c from Contract c
            where (c.lenderId = :userId or c.borrowerId = :userId)
              and c.status in :statuses
              and (:cursorTime is null
                or c.updatedAt < :cursorTime
                or (c.updatedAt = :cursorTime and c.id < :cursorId))
            order by c.updatedAt desc, c.id desc
            """)
    List<Contract> findActive(Long userId, Collection<ContractStatus> statuses,
                              Instant cursorTime, Long cursorId, Limit limit);

    @Query("""
            select count(c) from Contract c
            where (c.lenderId = :userId or c.borrowerId = :userId)
              and c.status in :statuses
            """)
    long countActive(Long userId, Collection<ContractStatus> statuses);

    /**
     * 끝난 계약 목록. 최근에 끝난 순이다. ENDED의 끝난 시각은 계약 테이블에 없어 상태 이력에서 읽는다.
     * 연결 단계에서 끊긴 것은 계약이 만들어지지 않은 것이라 뺀다.
     *
     * @param from 이 시각부터. null이면 처음부터
     * @param to   이 시각 전까지. null이면 끝까지
     */
    @Query("""
            select new com.br.contract.repository.ClosedContract(
                c, h.actorId, coalesce(c.completedAt, c.cancelledAt, h.createdAt))
            from Contract c
            left join ContractStatusHistory h on h.contractId = c.id and h.status = ENDED
            where (c.lenderId = :userId or c.borrowerId = :userId)
              and c.status in :statuses
              and (c.status <> CANCELLED or c.endReason in (CANCEL_AGREED, UNSENT_24H))
              and (:from is null or coalesce(c.completedAt, c.cancelledAt, h.createdAt) >= :from)
              and (:to is null or coalesce(c.completedAt, c.cancelledAt, h.createdAt) < :to)
              and (:cursorTime is null
                or coalesce(c.completedAt, c.cancelledAt, h.createdAt) < :cursorTime
                or (coalesce(c.completedAt, c.cancelledAt, h.createdAt) = :cursorTime and c.id < :cursorId))
            order by coalesce(c.completedAt, c.cancelledAt, h.createdAt) desc, c.id desc
            """)
    List<ClosedContract> findClosed(Long userId, Collection<ContractStatus> statuses, Instant from, Instant to,
                                    Instant cursorTime, Long cursorId, Limit limit);

    @Query("""
            select count(c)
            from Contract c
            left join ContractStatusHistory h on h.contractId = c.id and h.status = ENDED
            where (c.lenderId = :userId or c.borrowerId = :userId)
              and c.status in :statuses
              and (c.status <> CANCELLED or c.endReason in (CANCEL_AGREED, UNSENT_24H))
              and (:from is null or coalesce(c.completedAt, c.cancelledAt, h.createdAt) >= :from)
              and (:to is null or coalesce(c.completedAt, c.cancelledAt, h.createdAt) < :to)
            """)
    long countClosed(Long userId, Collection<ContractStatus> statuses, Instant from, Instant to);

    /** 연결 하나에 계약이 하나다 */
    Optional<Contract> findByLinkId(Long linkId);

    // 상태 변경. 지금 상태가 예상과 같을 때만 1행이 바뀌고, 0행이면 다른 요청이 먼저 바꾼 것이다(P4).
    // 상태를 바꾸는 트랜잭션은 이 UPDATE를 가장 먼저 쓴다. 이력처럼 계약을 참조하는 행을 먼저 쓰면 동시 요청끼리 교착이 난다.
    // UPDATE 쿼리는 수정자를 채워 주지 않으므로 actor에 Auditor.current()를 넘긴다. 수정일시는 DB가 채운다.

    /** QR 스캔. 상대를 기다리는 계약에 빌리는 사람을 넣는다 */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Contract c
            set c.status = PEER_JOINED, c.borrowerId = :borrowerId,
                c.version = c.version + 1, c.updatedBy = :actor
            where c.id = :contractId and c.status = WAITING_PEER
            """)
    int join(Long contractId, Long borrowerId, String actor);

    /** 초대 수락. 비어 있던 쪽에 받은 사람을 넣고 바로 협상으로 간다 */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Contract c
            set c.status = NEGOTIATING,
                c.lenderId = coalesce(c.lenderId, :receiverId), c.borrowerId = coalesce(c.borrowerId, :receiverId),
                c.version = c.version + 1, c.updatedBy = :actor
            where c.id = :contractId and c.status = WAITING_PEER
            """)
    int acceptInvite(Long contractId, Long receiverId, String actor);

    /** 상태 말고 함께 바꿀 컬럼이 없는 전이(상대 확인, 연결 승인) */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Contract c
            set c.status = :to, c.version = c.version + 1, c.updatedBy = :actor
            where c.id = :contractId and c.status = :from
            """)
    int changeStatus(Long contractId, ContractStatus from, ContractStatus to, String actor);

    /** 협상 중에 제안을 보내거나 거둠. 상태는 그대로이고 앱이 차례를 대조하는 version만 올린다 */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Contract c
            set c.version = c.version + 1, c.updatedBy = :actor
            where c.id = :contractId and c.status = NEGOTIATING
            """)
    int increaseVersion(Long contractId, String actor);

    /** 조건에 합의함. 문서번호와 조건이 하나라도 비면 CHECK 제약에 걸리므로 상태와 한 번에 채운다 */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Contract c
            set c.status = SIGNING, c.contractNo = :contractNo, c.amount = :amount, c.dueDate = :dueDate,
                c.repaymentType = :repaymentType, c.installmentCount = :installmentCount,
                c.version = c.version + 1, c.updatedBy = :actor
            where c.id = :contractId and c.status = NEGOTIATING
            """)
    int agree(Long contractId, String contractNo, long amount, LocalDate dueDate,
              RepaymentType repaymentType, int installmentCount, String actor);

    /** 서명을 마치기 전에 협상이 끝남. 끝난 시각은 상태 이력에 남는다 */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Contract c
            set c.status = ENDED, c.endReason = :endReason, c.version = c.version + 1, c.updatedBy = :actor
            where c.id = :contractId and c.status = :from
            """)
    int end(Long contractId, ContractStatus from, EndReason endReason, String actor);

    /**
     * 연결 거절과 취소.
     *
     * @param from    먼저 읽은 상태 하나. 이력의 이전 상태와 같은 값이어야 해서 여러 상태를 받지 않는다
     * @param version 취소는 앱이 보낸 값, 거절은 먼저 읽은 값
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Contract c
            set c.status = CANCELLED, c.endReason = :endReason, c.cancelledAt = :cancelledAt,
                c.version = c.version + 1, c.updatedBy = :actor
            where c.id = :contractId and c.status = :from and c.version = :version
            """)
    int cancel(Long contractId, ContractStatus from, int version, EndReason endReason, Instant cancelledAt,
               String actor);

    /**
     * 계약 행을 잠그고 지금 값을 읽는다. 상태 변경이 0행일 때 쓴다. 잠금 없이 읽으면 이 트랜잭션이 처음 읽은 옛 값이 나온다(REPEATABLE READ).
     * 같은 트랜잭션에서 먼저 읽은 계약이 1차 캐시에 남아 있으면 안 된다. 위의 UPDATE 바로 뒤나 트랜잭션의 첫 조회로만 부른다.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Contract c where c.id = :contractId")
    Optional<Contract> findByIdForUpdate(Long contractId);
}
