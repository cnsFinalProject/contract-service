package com.br.contract.repository;

import com.br.contract.entity.ChangeRequest;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ChangeRequestRepository extends JpaRepository<ChangeRequest, Long> {

    /** 계약들의 변경 요청 전부. 계약마다 먼저 보낸 것부터 나온다. */
    List<ChangeRequest> findByContractIdInOrderByChangeNoAscRequestNoAsc(Collection<Long> contractIds);
}
