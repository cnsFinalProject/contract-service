package com.br.contract.dto;

import com.br.contract.entity.ChangeStatus;
import java.time.LocalDate;
import java.util.List;

/** API-CTR-33. 변경 하나(최대 요청 3번)가 group 하나다. */
public record ChangeListResponse(List<Group> groups, BorrowedContractsResponse.Limits limits) {

    /** reproposeUntil은 요청했던 사람이 같은 변경으로 다시 보낼 수 있는 마지막 날이다. 다시 보낼 수 없으면 null */
    public record Group(Long changeGroupId, ChangeStatus status, LocalDate reproposeUntil,
            List<ChangeResponse> requests) {
    }
}
