package com.br.contract.repository;

import com.br.contract.entity.Contract;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ContractRepository extends JpaRepository<Contract, Long> {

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
}
