package com.br.contract.repository;

import com.br.contract.entity.ContractVersion;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ContractVersionRepository extends JpaRepository<ContractVersion, Long> {

    Optional<ContractVersion> findByContractIdAndVersion(Long contractId, int version);
}
