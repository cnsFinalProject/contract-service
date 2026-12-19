package com.br.contract.repository;

import com.br.contract.entity.Invite;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface InviteRepository extends JpaRepository<Invite, Long> {

    /** 한 연결의 가장 최근 초대. DB에 연결당 하나라는 제약이 없다 */
    Optional<Invite> findFirstByLinkIdOrderByIdDesc(Long linkId);
}
