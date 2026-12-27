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
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 계약상태이력(tb_ctrt_stts_hstry_l). 계약 상태가 바뀔 때마다 한 행을 추가하고 고치지 않는다. createdAt이 상태가 바뀐 시각이다.
 * 계약의 조건부 UPDATE가 1행을 바꾼 뒤에 저장한다. 먼저 저장하면 외래 키가 계약 행에 공유 잠금을 걸어 동시 요청끼리 교착이 난다.
 * 사유, 근거 이벤트, 송금 컬럼은 그 기능을 만들 때 더한다.
 */
@Entity
@Table(name = "tb_ctrt_stts_hstry_l")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ContractStatusHistory extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "sn")
    private Long id;

    @Column(name = "ctrt_sn")
    private Long contractId;

    /** 바뀌기 전의 상태. 계약을 만들 때의 첫 행이면 null */
    @Enumerated(EnumType.STRING)
    @Column(name = "bfr_stts_cd")
    private ContractStatus previousStatus;

    /** 바뀐 뒤의 상태 */
    @Enumerated(EnumType.STRING)
    @Column(name = "aftr_stts_cd")
    private ContractStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "actr_type_cd")
    private ActorType actorType;

    /** 상태를 바꾼 회원. 기한 만료처럼 시스템이 바꿨으면 null */
    @Column(name = "actr_sn")
    private Long actorId;

    /** 회원이 바꾼 기록 */
    public static ContractStatusHistory byUser(
            Long contractId, ContractStatus previousStatus, ContractStatus status, Long userId) {
        ContractStatusHistory history = new ContractStatusHistory();
        history.contractId = contractId;
        history.previousStatus = previousStatus;
        history.status = status;
        history.actorType = ActorType.USER;
        history.actorId = userId;
        return history;
    }
}
