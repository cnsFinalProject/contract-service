package com.br.contract.dto;

import com.br.contract.entity.ContractStatus;
import com.br.contract.entity.PartyRole;

/**
 * INT-CTR-02 당사자 확인 응답. 당사자가 아니면 role, status, docHash는 null, disbursed는 false로 고정한다.
 * 부르는 쪽이 isParty 확인을 빠뜨려도 남의 계약으로 할 수 있는 일이 열리지 않게 하려는 것이다.
 *
 * @param disbursed 송금이 끝났나. 상환 중(REPAYING)이나 완납(COMPLETED)일 때만 true다
 * @param docHash   서명할 원문의 지문. 서명 단계(SIGNING)일 때만 있다
 */
public record ContractPartyResponse(
        boolean isParty,
        PartyRole role,
        ContractStatus status,
        boolean disbursed,
        String docHash
) {
}
