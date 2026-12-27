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
 * 상대방연결거래(tb_ctpt_lnkg_t). 두 사람의 연결 기록이고 계약 하나에 하나씩 있다. 끊기거나 거절된 연결도 남긴다.
 * 상태는 엔티티 값을 바꾸지 않고 PeerLinkRepository의 UPDATE 문으로만 바꾼다.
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

    /** 연결을 시작한 사람의 역할 */
    @Enumerated(EnumType.STRING)
    @Column(name = "rqstr_role_cd")
    private PartyRole requesterRole;

    /** 상대. 상대가 정해지기 전에는 null */
    @Column(name = "ctpt_sn")
    private Long peerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "mth_cd")
    private ConnectMethod method;

    @Enumerated(EnumType.STRING)
    @Column(name = "stts_cd")
    private PeerLinkStatus status;

    /** 두 사람 확인이 끝난 시각(API connectedAt). 그 전에는 null */
    @Column(name = "cfmtn_dt")
    private Instant connectedAt;
}
