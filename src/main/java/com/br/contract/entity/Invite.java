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
 * 원격서명요청거래(tb_rmte_sign_dmnd_t). 아이디로 보낸 초대다.
 * 받은 사람은 수락하기 전까지 이 행에만 있고, 계약과 연결의 상대 컬럼은 수락할 때 채운다.
 * 상태는 엔티티 값을 바꾸지 않고 InviteRepository의 UPDATE 문으로만 바꾼다.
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

    @Column(name = "sndr_sn")
    private Long senderId;

    @Column(name = "rcvr_sn")
    private Long receiverId;

    @Enumerated(EnumType.STRING)
    @Column(name = "stts_cd")
    private InviteStatus status;

    /** 보낸 때부터 3분. 받은 사람이 열어도 늘어나지 않는다 */
    @Column(name = "expry_dt")
    private Instant expiresAt;

    /** 받은 사람이 처음 연 시각. 열기 전에는 null */
    @Column(name = "opn_dt")
    private Instant openedAt;

    /** 답이 나왔거나 만료된 시각. 그 전에는 null */
    @Column(name = "end_dt")
    private Instant endedAt;

    public static Invite send(Long linkId, Long senderId, Long receiverId, Instant expiresAt) {
        Invite invite = new Invite();
        invite.linkId = linkId;
        invite.senderId = senderId;
        invite.receiverId = receiverId;
        invite.status = InviteStatus.SENT;
        invite.expiresAt = expiresAt;
        return invite;
    }
}
