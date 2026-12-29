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
import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 계약제안상세(tb_ctrt_prp_d). 제안할 때마다 한 행을 더하고 조건은 고치지 않는다. 상태만 한 번 바뀐다.
 * 답하거나 거둔 시각(API respondedAt)은 updatedAt이다. 추가 조건 컬럼은 2차 기능이라 매핑하지 않았다.
 */
@Entity
@Table(name = "tb_ctrt_prp_d")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Offer extends BaseTimeEntity {

    /** API offerId */
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "sn")
    private Long id;

    @Column(name = "ctrt_sn")
    private Long contractId;

    /** 계약 안에서 보낸 순서. 거둔 제안도 번호를 쓰므로 화면의 차수(API round)와 다르다 */
    @Column(name = "cycl_no")
    private int sequence;

    @Column(name = "prpsr_sn")
    private Long proposerId;

    /** 원금(원) */
    @Column(name = "prn_amt")
    private long amount;

    /** 연 이자율(%). 1차는 이자가 없어 늘 0이다 */
    @Column(name = "int_rt")
    private BigDecimal interestRate;

    /** 갚을 기한 */
    @Column(name = "dudt_ymd")
    private LocalDate dueDate;

    @Enumerated(EnumType.STRING)
    @Column(name = "rpmt_type_cd")
    private RepaymentType repaymentType;

    @Column(name = "inst_cnt")
    private int installmentCount;

    /** 상대에게 보내는 말. 안 썼으면 null */
    @Column(name = "msg_cn")
    private String message;

    @Enumerated(EnumType.STRING)
    @Column(name = "stts_cd")
    private OfferStatus status;

    public static Offer propose(Long contractId, int sequence, Long proposerId, long amount, LocalDate dueDate,
                                int installmentCount, String message) {
        Offer offer = new Offer();
        offer.contractId = contractId;
        offer.sequence = sequence;
        offer.proposerId = proposerId;
        offer.amount = amount;
        offer.interestRate = BigDecimal.ZERO;
        offer.dueDate = dueDate;
        offer.installmentCount = installmentCount;
        offer.repaymentType = RepaymentType.of(installmentCount);
        offer.message = message;
        offer.status = OfferStatus.PROPOSED;
        return offer;
    }
}
