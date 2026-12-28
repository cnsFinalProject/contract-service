package com.br.contract.repository;

import com.br.contract.entity.PeerConfirmation;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PeerConfirmationRepository extends JpaRepository<PeerConfirmation, Long> {

    Optional<PeerConfirmation> findByLinkIdAndUserId(Long linkId, Long userId);
}
