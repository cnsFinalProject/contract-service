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
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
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

    private static final Duration QR_CONNECT_TTL = Duration.ofMinutes(3);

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

    /** QR은 빌려주는 사람만 띄운다 */
    public static PeerLink openByQr(Long lenderId) {
        PeerLink link = new PeerLink();
        link.requesterId = lenderId;
        link.requesterRole = PartyRole.LENDER;
        link.method = ConnectMethod.QR;
        link.status = PeerLinkStatus.OPEN;
        return link;
    }

    /** 초대는 어느 역할이든 보낼 수 있다. 상대는 수락할 때 채운다 */
    public static PeerLink openByInvite(Long senderId, PartyRole senderRole) {
        PeerLink link = new PeerLink();
        link.requesterId = senderId;
        link.requesterRole = senderRole;
        link.method = ConnectMethod.INVITE;
        link.status = PeerLinkStatus.OPEN;
        return link;
    }

    /**
     * QR 연결의 만료 시각(API expiresAt). 처음 연 때부터 3분이고 QR을 갱신하거나 찍어도 늘어나지 않는다.
     * DB가 밀리초까지만 저장하므로, 방금 만든 연결과 다시 읽은 연결의 값이 같도록 자른다.
     */
    public Instant qrExpiresAt() {
        return getCreatedAt().truncatedTo(ChronoUnit.MILLIS).plus(QR_CONNECT_TTL);
    }
}
