package com.br.contract.repository;

import com.br.contract.entity.ContractVersion;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ContractVersionRepository extends JpaRepository<ContractVersion, Long> {

    Optional<ContractVersion> findByContractIdAndVersion(Long contractId, int version);

    Optional<ContractVersion> findTopByContractIdOrderByVersionDesc(Long contractId);

    List<ContractVersion> findByContractIdInAndVersion(Collection<Long> contractIds, int version);
}
