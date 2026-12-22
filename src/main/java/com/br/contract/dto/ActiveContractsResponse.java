package com.br.contract.dto;

import com.br.contract.entity.ContractStatus;
import java.util.List;

/**
 * INT-CTR-01 탈퇴를 막는 끝나지 않은 계약. 상태 범위는 API-CTR-01 scope=ACTIVE와 같고 완납은 넣지 않는다.
 *
 * @param count     contracts의 개수
 * @param contracts 최근에 바뀐 순
 */
public record ActiveContractsResponse(
        int count,
        List<Item> contracts
) {

    /** @param contractNo 합의 전이면 null */
    public record Item(
            Long contractId,
            String contractNo,
            ContractStatus status
    ) {
    }
}
