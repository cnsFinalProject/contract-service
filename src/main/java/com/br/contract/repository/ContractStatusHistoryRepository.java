package com.br.contract.repository;

import com.br.contract.entity.ContractStatusHistory;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ContractStatusHistoryRepository extends JpaRepository<ContractStatusHistory, Long> {

    /** 한 계약의 상태 변경을 일어난 순서대로 읽는다. 송금이 실패하면 CONCLUDED로 돌아오므로 같은 상태가 여러 번 나올 수 있다 */
    List<ContractStatusHistory> findByContractIdOrderById(Long contractId);
}
