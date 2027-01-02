package com.br.contract.dto;

import java.util.List;

/** API-CTR-31 */
public record ChangeAcceptResponse(ChangeResponse change, NewDocument newDocument) {

    /**
     * 두 사람이 서명할 새 차용증
     *
     * @param signOrder 서명하는 순서대로 적은 사용자 번호. 수락한 사람이 먼저다
     */
    public record NewDocument(String contractNo, int version, List<Long> signOrder) {
    }
}
