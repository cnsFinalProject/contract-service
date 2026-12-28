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
 * QR코드발급이력(tb_qrcd_issu_l). QR이 바뀔 때마다 한 행을 더하고 지우지 않는다.
 * QR 값의 원문은 저장하지 않는다. DB를 본 사람이 남의 연결에 들어갈 수 없게 해시만 둔다.
 */
@Entity
@Table(name = "tb_qrcd_issu_l")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class QrIssue extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "sn")
    private Long id;

    @Column(name = "ctpt_lnkg_sn")
    private Long linkId;

    /** QR을 띄운 회원 */
    @Column(name = "rqstr_sn")
    private Long requesterId;

    /** QR 값의 SHA-256. 소문자 16진수 64자 */
    @Column(name = "tkn_hash")
    private String tokenHash;

    @Enumerated(EnumType.STRING)
    @Column(name = "stts_cd")
    private QrIssueStatus status;

    /** 이 QR 값의 만료 시각(API tokenExpiresAt). 연결 자체의 만료(API expiresAt)와 다르다 */
    @Column(name = "expry_dt")
    private Instant expiresAt;

    public static QrIssue issue(Long linkId, Long requesterId, String tokenHash, Instant expiresAt) {
        QrIssue qr = new QrIssue();
        qr.linkId = linkId;
        qr.requesterId = requesterId;
        qr.tokenHash = tokenHash;
        qr.status = QrIssueStatus.ISSUED;
        qr.expiresAt = expiresAt;
        return qr;
    }
}
