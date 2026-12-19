package com.br.contract.dto;

import java.util.List;

/**
 * 계약 목록(API-CTR-01)
 *
 * @param nextCursor 마지막 쪽이면 null
 * @param totalCount 쪽과 상관없이 조건에 맞는 전체 건수
 */
public record ContractListResponse(List<ContractCardResponse> items, String nextCursor, long totalCount) {
}
