package com.br.contract.entity;

import com.br.common.persistence.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 원격서명요청거래(tb_rmte_sign_dmnd_t). 아이디로 보낸 초대다.
 * 3.3.1(조회)에 필요한 컬럼만 매핑했다. 나머지 컬럼은 초대 기능(3.3.2)에서 더한다.
 */
@Entity
@Table(name = "tb_rmte_sign_dmnd_t")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Invite extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "sn")
    private Long id;

    @Column(name = "ctpt_lnkg_sn")
    private Long linkId;

    @Column(name = "expry_dt")
    private Instant expiresAt;
}
