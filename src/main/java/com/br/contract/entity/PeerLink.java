package com.br.contract.entity;

import com.br.common.persistence.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 상대방연결거래(tb_ctpt_lnkg_t). 두 사람의 연결 기록이고 계약 하나에 하나씩 있다.
 * 3.3.1(조회)에 필요한 컬럼만 매핑했다. 상대와 연결 상태 컬럼은 연결 기능(3.3.2)에서 더한다.
 */
@Entity
@Table(name = "tb_ctpt_lnkg_t")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PeerLink extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "sn")
    private Long id;

    /** 연결을 시작한 사람(QR을 띄우거나 초대를 보낸 사람) */
    @Column(name = "rqstr_sn")
    private Long requesterId;

    @Enumerated(EnumType.STRING)
    @Column(name = "mth_cd")
    private ConnectMethod method;

    /** 두 사람 확인이 끝난 시각(API connectedAt). 그 전에는 null */
    @Column(name = "cfmtn_dt")
    private Instant connectedAt;
}
