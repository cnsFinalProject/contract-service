package com.br.contract.entity;

import com.br.common.persistence.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 제안회차상세(tb_prp_inst_d). 제안할 때의 회차표다. 추가만 하고 고치지 않는다 */
@Entity
@Table(name = "tb_prp_inst_d")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OfferInstallment extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "sn")
    private Long id;

    @Column(name = "prp_sn")
    private Long offerId;

    /** 회차 순서. 1부터 */
    @Column(name = "inst_no")
    private int seq;

    @Column(name = "dudt_ymd")
    private LocalDate dueDate;

    /** 이 회차에 갚을 원금(원) */
    @Column(name = "prn_amt")
    private long amount;

    public static OfferInstallment of(Long offerId, int seq, LocalDate dueDate, long amount) {
        OfferInstallment installment = new OfferInstallment();
        installment.offerId = offerId;
        installment.seq = seq;
        installment.dueDate = dueDate;
        installment.amount = amount;
        return installment;
    }
}
