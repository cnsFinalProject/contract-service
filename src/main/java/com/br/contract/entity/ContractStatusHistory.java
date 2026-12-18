package com.br.contract.entity;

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
import org.hibernate.annotations.CreationTimestamp;

/**
 * 계약상태이력(tb_ctrt_stts_hstry_l). 계약 상태가 바뀔 때마다 한 행을 추가하고 고치지 않는다.
 * 수정일시 컬럼이 없어 BaseTimeEntity를 상속하지 않는다. 3.3.1(조회)에 필요한 컬럼만 매핑했다.
 */
@Entity
@Table(name = "tb_ctrt_stts_hstry_l")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ContractStatusHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "sn")
    private Long id;

    @Column(name = "ctrt_sn")
    private Long contractId;

    /** 바뀐 뒤의 상태 */
    @Enumerated(EnumType.STRING)
    @Column(name = "aftr_stts_cd")
    private ContractStatus status;

    /** 상태를 바꾼 회원. 기한 만료처럼 시스템이 바꿨으면 null */
    @Column(name = "actr_sn")
    private Long actorId;

    /** 상태가 바뀐 시각 */
    @CreationTimestamp
    @Column(name = "crt_dt", updatable = false)
    private Instant createdAt;
}
