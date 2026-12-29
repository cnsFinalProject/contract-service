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
import java.util.List;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * 변경 요청 (tb_chg_dmnd_t). 도우미용 조회와 검사(INT-CTR-03 · 04)에서 읽기만 해 필요한 컬럼만 매핑했다.
 * 요청을 만들고 답하는 컬럼은 변경 API(API-CTR-29~)에서 더한다.
 */
@Entity
@Table(name = "tb_chg_dmnd_t")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ChangeRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "sn")
    private Long id;

    @Column(name = "ctrt_sn")
    private Long contractId;

    @Column(name = "rqstr_sn")
    private Long requesterId;

    /** 이 계약의 몇 번째 변경인지 */
    @Column(name = "chg_no")
    private int changeNo;

    /** 그 변경 안에서 몇 번째 요청인지 (1~3, 거둔 요청도 센다) */
    @Column(name = "cycl_no")
    private int requestNo;

    @Enumerated(EnumType.STRING)
    @Column(name = "chg_type_cd")
    private ChangeType type;

    @Column(name = "rsn_cn")
    private String message;

    @Enumerated(EnumType.STRING)
    @Column(name = "src_cd")
    private ChangeSource source;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "prp_cnd_cn")
    private List<ScheduleItem> schedule;

    @Enumerated(EnumType.STRING)
    @Column(name = "stts_cd")
    private ChangeStatus status;

    @Column(name = "expry_dt")
    private Instant expiresAt;

    /** 거절 이유 코드. MORE_INSTALLMENTS · DATE · AMOUNT · OTHER. 고르지 않았으면 null */
    @Column(name = "rfsl_rsn_cd")
    private String rejectReasonCode;

    @Column(name = "rfsl_msg_cn")
    private String rejectMessage;

    @Column(name = "sign_expry_dt")
    private Instant signDueAt;

    @Column(name = "crt_dt")
    private Instant createdAt;

    @Column(name = "prcs_dt")
    private Instant answeredAt;
}
