package com.br.contract.repository;

import com.br.contract.entity.OfferInstallment;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OfferInstallmentRepository extends JpaRepository<OfferInstallment, Long> {

    /** 제안 여러 개의 회차를 한 번에 읽는다 */
    List<OfferInstallment> findByOfferIdInOrderByOfferIdAscSeqAsc(Collection<Long> offerIds);
}
