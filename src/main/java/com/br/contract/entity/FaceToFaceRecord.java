package com.br.contract.entity;

import com.br.common.persistence.BaseTimeEntity;
import com.br.contract.util.Sha256;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 대면기록이력(tb_ftf_rcd_l). QR로 만난 두 사람이 모두 확인하면 한 번 만들고 고치지 않는다.
 * QR로 맺은 계약의 서명은 이 행의 번호가 없으면 저장되지 않는다.
 */
@Entity
@Table(name = "tb_ftf_rcd_l")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class FaceToFaceRecord extends BaseTimeEntity {

    private static final DateTimeFormatter UTC_MILLIS =
            DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss.SSS'Z'").withZone(ZoneOffset.UTC);

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "sn")
    private Long id;

    @Column(name = "ctpt_lnkg_sn")
    private Long linkId;

    @Column(name = "qrcd_issu_sn")
    private Long qrIssueId;

    @Column(name = "crdtr_sn")
    private Long lenderId;

    @Column(name = "dbtr_sn")
    private Long borrowerId;

    /** QR을 찍은 사람 */
    @Column(name = "scnr_sn")
    private Long scannerId;

    @Column(name = "crdtr_istr_id")
    private String lenderDeviceId;

    @Column(name = "dbtr_istr_id")
    private String borrowerDeviceId;

    @Column(name = "qrcd_issu_dt")
    private Instant qrIssuedAt;

    @Column(name = "scan_dt")
    private Instant scannedAt;

    /** 두 사람의 확인이 끝난 시각 */
    @Column(name = "cfmtn_dt")
    private Instant connectedAt;

    /** 위 값을 컬럼 순서대로 「|」로 이은 글의 SHA-256. 시각은 밀리초까지의 UTC다 */
    @Column(name = "rcd_hash")
    private String hash;

    /** QR은 빌려주는 사람이 띄우고 빌리는 사람이 찍는다. 시각은 DB에 저장된 값과 같게 밀리초까지여야 한다 */
    public static FaceToFaceRecord of(
            Contract contract, QrIssue scannedQr, Instant scannedAt,
            String lenderDeviceId, String borrowerDeviceId, Instant connectedAt) {
        FaceToFaceRecord record = new FaceToFaceRecord();
        record.linkId = contract.getLinkId();
        record.qrIssueId = scannedQr.getId();
        record.lenderId = contract.getLenderId();
        record.borrowerId = contract.getBorrowerId();
        record.scannerId = contract.getBorrowerId();
        record.lenderDeviceId = lenderDeviceId;
        record.borrowerDeviceId = borrowerDeviceId;
        record.qrIssuedAt = scannedQr.getCreatedAt();
        record.scannedAt = scannedAt;
        record.connectedAt = connectedAt;
        record.hash = record.calculateHash();
        return record;
    }

    private String calculateHash() {
        return Sha256.hex(Stream.of(
                        linkId, qrIssueId, lenderId, borrowerId, scannerId, lenderDeviceId, borrowerDeviceId,
                        UTC_MILLIS.format(qrIssuedAt), UTC_MILLIS.format(scannedAt), UTC_MILLIS.format(connectedAt))
                .map(Object::toString).collect(Collectors.joining("|")));
    }
}
