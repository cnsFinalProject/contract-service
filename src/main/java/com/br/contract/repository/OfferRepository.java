package com.br.contract.repository;

import com.br.contract.entity.Offer;
import com.br.contract.entity.OfferStatus;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

public interface OfferRepository extends JpaRepository<Offer, Long> {

    /**
     * 한 계약의 제안을 보낸 순서대로 읽는다. 거둔 제안도 들어 있다.
     * 제안을 바꾸는 트랜잭션은 계약 행을 첫 조회로 잠근 뒤에 부른다. 잠그기 전에 다른 조회를 하면 옛 목록이 나온다(REPEATABLE READ).
     */
    List<Offer> findByContractIdOrderBySequence(Long contractId);

    /** 계약 여러 개의 제안을 한 번에 읽는다 */
    List<Offer> findByContractIdInOrderBySequence(Collection<Long> contractIds);

    /**
     * 답을 기다리는 제안의 상태를 바꾼다. 0행이면 이미 답했거나 거둔 제안이다(P4).
     * 계약 행을 잠근 뒤에 부른다. 다른 계약의 제안은 바뀌지 않는다. 수정일시는 DB가 채우고, 그 값이 답한 시각이 된다.
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Offer o
            set o.status = :to, o.updatedBy = :actor
            where o.id = :offerId and o.contractId = :contractId and o.status = PROPOSED
            """)
    int answer(Long offerId, Long contractId, OfferStatus to, String actor);
}
