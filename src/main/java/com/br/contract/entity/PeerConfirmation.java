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

/** 상대방확인이력(tb_ctpt_idnty_l). 「맞아요」, 「아니에요」의 답이고 연결마다 한 사람에 한 행이다. 고치지 않는다. */
@Entity
@Table(name = "tb_ctpt_idnty_l")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PeerConfirmation extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "sn")
    private Long id;

    @Column(name = "ctpt_lnkg_sn")
    private Long linkId;

    @Column(name = "mbr_sn")
    private Long userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "rspns_cd")
    private PeerAnswer answer;

    @Column(name = "rspns_dt")
    private Instant answeredAt;

    /** 답한 기기. 빌리는 사람의 값은 승인할 때 대면 기록에 옮긴다 */
    @Column(name = "istr_id")
    private String deviceId;

    /** 답한 사람의 IP. 초대에 답할 때만 넣고 대면(QR)은 비운다. gateway가 넘기지 않았으면 null */
    @Column(name = "ip_addr")
    private String ipAddress;

    public static PeerConfirmation of(
            Long linkId, Long userId, PeerAnswer answer, Instant answeredAt, String deviceId) {
        PeerConfirmation confirmation = new PeerConfirmation();
        confirmation.linkId = linkId;
        confirmation.userId = userId;
        confirmation.answer = answer;
        confirmation.answeredAt = answeredAt;
        confirmation.deviceId = deviceId;
        return confirmation;
    }

    /** 초대에 답한 것. 만나지 않고 답해서 IP도 남긴다 */
    public static PeerConfirmation ofInvite(
            Long linkId, Long userId, PeerAnswer answer, Instant answeredAt, String deviceId, String ipAddress) {
        PeerConfirmation confirmation = of(linkId, userId, answer, answeredAt, deviceId);
        confirmation.ipAddress = ipAddress;
        return confirmation;
    }
}
