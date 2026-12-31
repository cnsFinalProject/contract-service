package com.br.contract.dto;

/** API-CTR-29. limits는 이 요청을 보낸 뒤의 횟수다. */
public record ChangeProposeResponse(ChangeResponse change, BorrowedContractsResponse.Limits limits) {
}
