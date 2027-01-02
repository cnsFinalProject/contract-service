package com.br.contract.entity;

import com.br.common.persistence.BaseTimeEntity;
import com.fasterxml.jackson.annotation.JsonFormat;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import java.util.List;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * 계약버전상세(tb_ctrt_ver_d). 차용증 문서의 버전이다. 추가만 하고 고치지 않는다.
 * 외래 키가 수락된 제안을 요구하므로 제안을 ACCEPTED로 바꾼 뒤에 저장한다.
 */
@Entity
@Table(name = "tb_ctrt_ver_d")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ContractVersion extends BaseTimeEntity {

    /** 협상에서 합의한 차용증의 버전 번호 */
    public static final int INITIAL_VERSION = 1;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "sn")
    private Long id;

    @Column(name = "ctrt_sn")
    private Long contractId;

    @Column(name = "ver_no")
    private int version;

    @Column(name = "ver_doc_no")
    private String contractNo;

    @Enumerated(EnumType.STRING)
    @Column(name = "chg_type_cd")
    private VersionChangeType changeType;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "cnd_cn")
    private Terms terms;

    /** document가 만든 원문 PDF의 SHA-256. 두 사람은 이 지문에 서명한다 */
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "doc_hash")
    private String docHash;

    /** 합의한 제안 */
    @Column(name = "bss_prp_sn")
    private Long offerId;

    /** 외래 키가 제안의 수락 표시와 맞춰 보는 값. INITIAL이면 1이다 */
    @Column(name = "bss_prp_acpt_flag")
    private Byte offerAccepted;

    /** 수락한 변경 요청. AMENDMENT에만 있다 */
    @Column(name = "bss_chg_sn")
    private Long changeId;

    /** 외래 키가 변경 요청이 살아 있는지와 맞춰 보는 값. AMENDMENT면 1이다 */
    @Column(name = "bss_chg_vld_flag")
    private Byte changeValid;

    /** 협상에서 처음 합의한 버전 */
    public static ContractVersion initial(
            Long contractId, String contractNo, Long offerId, Terms terms, String docHash) {
        ContractVersion version = new ContractVersion();
        version.contractId = contractId;
        version.version = INITIAL_VERSION;
        version.contractNo = contractNo;
        version.changeType = VersionChangeType.INITIAL;
        version.terms = terms;
        version.docHash = docHash;
        version.offerId = offerId;
        version.offerAccepted = (byte) 1;
        return version;
    }

    /** 변경 요청을 수락해 만든 새 차용증. 두 사람이 모두 서명하기 전에는 효력이 없다 */
    public static ContractVersion amendment(
            Long contractId, int versionNo, String contractNo, Long changeId, Terms terms, String docHash) {
        ContractVersion version = new ContractVersion();
        version.contractId = contractId;
        version.version = versionNo;
        version.contractNo = contractNo;
        version.changeType = VersionChangeType.AMENDMENT;
        version.terms = terms;
        version.docHash = docHash;
        version.changeId = changeId;
        version.changeValid = (byte) 1;
        return version;
    }

    /** cnd_cn에 JSON으로 들어가는 조건. 이미 저장된 행을 계속 읽어야 하므로 필드 이름을 바꾸거나 지우지 않는다 */
    public record Terms(
            long amount,
            // 날짜는 "2027-01-31" 글자로 남긴다. 적지 않으면 [2027, 1, 31]로 들어간다
            @JsonFormat(shape = JsonFormat.Shape.STRING) LocalDate dueDate,
            List<Installment> installments
    ) {
    }

    public record Installment(
            int seq, @JsonFormat(shape = JsonFormat.Shape.STRING) LocalDate dueDate, long amount) {
    }
}
