package com.br.contract.repository;

import com.br.contract.entity.ChangeBatch;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ChangeBatchRepository extends JpaRepository<ChangeBatch, Long> {
}
