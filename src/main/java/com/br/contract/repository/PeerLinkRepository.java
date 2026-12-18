package com.br.contract.repository;

import com.br.contract.entity.PeerLink;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PeerLinkRepository extends JpaRepository<PeerLink, Long> {
}
