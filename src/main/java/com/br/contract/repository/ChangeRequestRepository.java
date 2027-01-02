package com.br.contract.repository;

import com.br.contract.entity.ChangeRequest;
import com.br.contract.entity.ChangeStatus;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ChangeRequestRepository extends JpaRepository<ChangeRequest, Long> {

    /** 계약들의 변경 요청 전부. 계약마다 먼저 보낸 것부터 나온다. */
    List<ChangeRequest> findByContractIdInOrderByChangeNoAscRequestNoAsc(Collection<Long> contractIds);

    /** 묶음 안의 요청 전부 */
    List<ChangeRequest> findByBatchIdOrderByContractId(Long batchId);

    /** 묶음들에서 그 상태인 요청 */
    List<ChangeRequest> findByBatchIdInAndStatus(Collection<Long> batchIds, ChangeStatus status);

    /** 답 기한이 지난 요청 */
    List<ChangeRequest> findByStatusAndExpiresAtLessThanEqualOrderById(ChangeStatus status, Instant now);

    /** 서명 기한이 지난 요청 */
    List<ChangeRequest> findByStatusAndSignDueAtLessThanEqualOrderById(ChangeStatus status, Instant now);
}
