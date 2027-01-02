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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** 도우미 요청안으로 여러 약속에 함께 보낸 변경 요청 묶음 (tb_chg_bndl_t). 모두 바뀌거나 모두 원래대로다. */
@Entity
@Table(name = "tb_chg_bndl_t")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ChangeBatch extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "sn")
    private Long id;

    @Column(name = "rqstr_sn")
    private Long requesterId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "asst_drft_id")
    private String assistantDraftId;

    @Enumerated(EnumType.STRING)
    @Column(name = "stts_cd")
    private ChangeBatchStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "end_rsn_cd")
    private ChangeBatchEndReason endReason;

    @Column(name = "end_dt")
    private Instant endedAt;

    public static ChangeBatch open(Long requesterId, String assistantDraftId) {
        ChangeBatch batch = new ChangeBatch();
        batch.requesterId = requesterId;
        batch.assistantDraftId = assistantDraftId;
        batch.status = ChangeBatchStatus.OPEN;
        return batch;
    }

    /** 모두 서명해 함께 바뀜 */
    public void confirm(Instant now) {
        status = ChangeBatchStatus.CONFIRMED;
        endedAt = now;
    }

    public void cancel(ChangeBatchEndReason reason, Instant now) {
        status = ChangeBatchStatus.CANCELLED;
        endReason = reason;
        endedAt = now;
    }
}
