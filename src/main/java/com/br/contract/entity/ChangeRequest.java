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
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * 변경 요청 (tb_chg_dmnd_t). 상대가 24시간 안에 답하지 않으면 만료되고 원래 약속이 그대로 간다.
 * 상태를 바꾸는 메서드는 계약 행을 잠근 트랜잭션에서만 부른다.
 */
@Entity
@Table(name = "tb_chg_dmnd_t")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ChangeRequest extends BaseTimeEntity {

    private static final Duration ANSWER_WINDOW = Duration.ofHours(24);
    private static final Duration SIGN_WINDOW = Duration.ofHours(24);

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

    /** 도우미 요청안 번호. 직접 쓴 요청이면 null */
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "asst_drft_id")
    private String assistantDraftId;

    /** 여러 약속을 함께 보낸 묶음. 하나만 보냈으면 null */
    @Column(name = "chg_bndl_sn")
    private Long batchId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "prp_cnd_cn")
    private List<ScheduleItem> schedule;

    @Enumerated(EnumType.STRING)
    @Column(name = "stts_cd")
    private ChangeStatus status;

    @Column(name = "expry_dt")
    private Instant expiresAt;

    /** 만료된 이유. EXPIRED일 때만 있다 */
    @Enumerated(EnumType.STRING)
    @Column(name = "end_rsn_cd")
    private ChangeEndReason endReason;

    /** 거절 이유 코드. MORE_INSTALLMENTS · DATE · AMOUNT · OTHER. 고르지 않았으면 null */
    @Column(name = "rfsl_rsn_cd")
    private String rejectReasonCode;

    @Column(name = "rfsl_msg_cn")
    private String rejectMessage;

    /** 수락해서 만든 새 차용증의 버전. 수락하기 전에는 null */
    @Column(name = "rslt_ver_sn")
    private Long resultVersionId;

    @Column(name = "sign_expry_dt")
    private Instant signDueAt;

    @Column(name = "prcs_dt")
    private Instant answeredAt;

    @Column(name = "chg_dt")
    private Instant appliedAt;

    public static ChangeRequest propose(Long contractId, Long requesterId, int changeNo, int requestNo,
            ChangeType type, List<ScheduleItem> schedule, String message, String assistantDraftId, Long batchId,
            Instant now) {
        ChangeRequest request = new ChangeRequest();
        request.contractId = contractId;
        request.requesterId = requesterId;
        request.changeNo = changeNo;
        request.requestNo = requestNo;
        request.type = type;
        request.schedule = List.copyOf(schedule);
        request.message = message;
        request.source = assistantDraftId == null ? ChangeSource.MANUAL : ChangeSource.AI;
        request.assistantDraftId = assistantDraftId;
        request.batchId = batchId;
        request.status = ChangeStatus.PENDING;
        request.expiresAt = now.plus(ANSWER_WINDOW);
        return request;
    }

    /** 답을 기다리는 중이고 답 기한도 남았는지 */
    public boolean isAnswerable(Instant now) {
        return status == ChangeStatus.PENDING && now.isBefore(expiresAt);
    }

    /** 기한이 지나 끝내야 하는 이유. 답하거나 서명할 시간이 남았거나 이미 끝난 요청이면 null */
    public ChangeEndReason overdue(Instant now) {
        return switch (status) {
            case PENDING -> now.isBefore(expiresAt) ? null : ChangeEndReason.ANSWER_EXPIRED;
            case ACCEPTED -> now.isBefore(signDueAt) ? null : ChangeEndReason.SIGN_EXPIRED;
            default -> null;
        };
    }

    /** 외래 키가 새 차용증을 요구하므로 버전을 저장한 뒤에 부른다 */
    public void accept(Long versionId, Instant now) {
        close(ChangeStatus.ACCEPTED, now);
        resultVersionId = versionId;
        extendSignDue(now);
    }

    /** 묶음의 서명 기한은 마지막 수락부터 센다 */
    public void extendSignDue(Instant lastAcceptedAt) {
        signDueAt = lastAcceptedAt.plus(SIGN_WINDOW);
    }

    /** 아직 효력이 없는 수락을 되돌린다. 새 차용증은 이것을 저장한 뒤에 지운다 */
    public void cancelAccept() {
        if (status != ChangeStatus.ACCEPTED) {
            throw new IllegalStateException("수락한 요청이 아니다 status=" + status);
        }
        status = ChangeStatus.PENDING;
        resultVersionId = null;
        signDueAt = null;
        answeredAt = null;
    }

    /** 두 사람이 모두 서명해 새 일정이 효력을 얻음 */
    public void apply(Instant now) {
        if (status != ChangeStatus.ACCEPTED) {
            throw new IllegalStateException("수락한 요청이 아니다 status=" + status);
        }
        status = ChangeStatus.APPLIED;
        appliedAt = now;
    }

    public void withdraw(Instant now) {
        close(ChangeStatus.WITHDRAWN, now);
    }

    public void reject(String reasonCode, String message, Instant now) {
        close(ChangeStatus.REJECTED, now);
        rejectReasonCode = reasonCode;
        rejectMessage = message;
    }

    public void expire(ChangeEndReason reason, Instant now) {
        close(ChangeStatus.EXPIRED, now);
        endReason = reason;
    }

    private void close(ChangeStatus closed, Instant now) {
        if (status != ChangeStatus.PENDING) {
            throw new IllegalStateException("답을 기다리는 요청이 아니다 status=" + status);
        }
        status = closed;
        answeredAt = now;
    }
}
