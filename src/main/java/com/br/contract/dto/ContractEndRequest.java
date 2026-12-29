package com.br.contract.dto;

import com.br.contract.entity.EndReason;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;

/**
 * 협상 종료(API-CTR-19) 요청.
 *
 * @param reason  REJECTED(제안 거절), PEER_DENIED(모르는 사람이에요), QUIT(그만두기)만 받는다
 * @param version 계약 상세(API-CTR-02)에서 받은 값. REJECTED일 때만 쓴다
 */
public record ContractEndRequest(
        @NotNull @Schema(allowableValues = {"REJECTED", "PEER_DENIED", "QUIT"}) EndReason reason,
        Integer version
) {

    /** 만료처럼 서버가 정하는 이유는 앱이 보낼 수 없다. 비어 있는 경우는 @NotNull이 알린다 */
    @AssertTrue(message = "REJECTED, PEER_DENIED, QUIT만 보낼 수 있다")
    @Schema(hidden = true)
    public boolean isReasonAllowed() {
        return reason == null || switch (reason) {
            case REJECTED, PEER_DENIED, QUIT -> true;
            default -> false;
        };
    }

    /** 거절은 앱이 본 제안에 대한 답이라 그사이 바뀌었는지 대조한다 */
    @AssertTrue(message = "제안을 거절할 때는 version이 필요하다")
    @Schema(hidden = true)
    public boolean isVersionPresent() {
        return reason != EndReason.REJECTED || version != null;
    }
}
