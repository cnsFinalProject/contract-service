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
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 계약기본(tb_ctrt_m). 계약 상태와 지금 조건의 기준이다. 컬럼의 뜻과 CHECK 제약은 V2__init.sql 머리말에 있다.
 * 3.3.1(조회)에 필요한 컬럼만 매핑했다. 송금, 이자율 컬럼은 그 기능을 만들 때 더한다.
 */
@Entity
@Table(name = "tb_ctrt_m")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Contract extends BaseTimeEntity {

    /** API contractId */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "sn")
    private Long id;

    /** 문서번호(API contractNo). 합의 전이면 null */
    @Column(name = "doc_no")
    private String contractNo;

    /** 이 계약이 나온 연결(tb_ctpt_lnkg_t.sn) */
    @Column(name = "ctpt_lnkg_sn")
    private Long linkId;

    /** 빌려주는 사람. 연결 대기 동안은 null일 수 있다 */
    @Column(name = "crdtr_sn")
    private Long lenderId;

    /** 빌리는 사람. 연결 대기 동안은 null일 수 있다 */
    @Column(name = "dbtr_sn")
    private Long borrowerId;

    @Enumerated(EnumType.STRING)
    @Column(name = "stts_cd")
    private ContractStatus status;

    /** 원금(원). 합의 전이면 null */
    @Column(name = "prn_amt")
    private Long amount;

    /** 갚을 기한. 합의 전이면 null */
    @Column(name = "dudt_ymd")
    private LocalDate dueDate;

    /** 합의 전이면 null */
    @Enumerated(EnumType.STRING)
    @Column(name = "rpmt_type_cd")
    private RepaymentType repaymentType;

    /** 회차 수. DB 기본값이 1이라 합의 전에도 1이 들어 있다 */
    @Column(name = "inst_cnt")
    private int installmentCount;

    /** ENDED, CANCELLED일 때만 있다 */
    @Enumerated(EnumType.STRING)
    @Column(name = "end_rsn_cd")
    private EndReason endReason;

    /** 완납 시각 */
    @Column(name = "cmptn_dt")
    private Instant completedAt;

    /** 취소 확정 시각. CANCELLED일 때만 있다 */
    @Column(name = "rtrcn_dt")
    private Instant cancelledAt;

    /** 지금 효력이 있는 차용증의 버전. 서명이 끝나기 전에는 0 */
    @Column(name = "now_ver_no")
    private int documentVersion;

    /** API ContractDetail.version. 상태를 바꾸는 UPDATE 문이 1씩 올린다. @Version은 쓰지 않는다 */
    @Column(name = "ver")
    private int version;

    /**
     * QR을 띄울 때 만드는 계약. 빌리는 사람은 QR을 찍을 때, 금액과 문서번호는 합의할 때 정해진다.
     */
    public static Contract openByQr(Long linkId, Long lenderId) {
        Contract contract = new Contract();
        contract.linkId = linkId;
        contract.lenderId = lenderId;
        contract.status = ContractStatus.WAITING_PEER;
        contract.installmentCount = 1;
        return contract;
    }

    /** 초대를 보낼 때 만드는 계약. 보낸 사람만 당사자이고, 받은 사람은 수락할 때 채운다 */
    public static Contract openByInvite(Long linkId, Long senderId, PartyRole senderRole) {
        Contract contract = new Contract();
        contract.linkId = linkId;
        if (senderRole == PartyRole.LENDER) {
            contract.lenderId = senderId;
        } else {
            contract.borrowerId = senderId;
        }
        contract.status = ContractStatus.WAITING_PEER;
        contract.installmentCount = 1;
        return contract;
    }

    /** 두 사람이 모두 서명한 차용증으로 바꾼다. 계약 행을 잠근 트랜잭션에서만 부른다 */
    public void useDocumentVersion(int version) {
        documentVersion = version;
    }

    /** 이 사람이 맡은 역할. 당사자가 아니면 null */
    public PartyRole roleOf(Long userId) {
        if (userId.equals(lenderId)) {
            return PartyRole.LENDER;
        }
        return userId.equals(borrowerId) ? PartyRole.BORROWER : null;
    }
}
