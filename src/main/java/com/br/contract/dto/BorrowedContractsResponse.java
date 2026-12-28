package com.br.contract.dto;

import com.br.contract.entity.ChangeSource;
import com.br.contract.entity.ChangeStatus;
import com.br.contract.entity.ChangeType;
import com.br.contract.entity.PartyRole;
import com.br.contract.entity.ScheduleItem;
import java.time.Instant;
import java.util.List;

/**
 * INT-CTR-03 응답. 빌린 사람이 갚는 중인 계약을 도우미에게 준다.
 *
 * @param items 갚는 중인 계약. 없으면 빈 목록이다
 */
public record BorrowedContractsResponse(List<Item> items) {

    /**
     * TODO(결정필요): user-service가 실명만 줘서 lenderName도 실명이다. ai에 가린 이름을 줄지 정한다.
     *
     * @param pendingChange 답이나 서명을 기다리는 변경 요청. 없으면 null
     * @param rejections    빌린 사람이 보낸 요청 가운데 거절된 것. 먼저 보낸 것부터
     */
    public record Item(long contractId, long lenderId, String lenderName, PendingChange pendingChange, Limits limits,
            List<Rejection> rejections) {
    }

    /**
     * ChangeRequest(API 공통 데이터) 가운데 저장된 칸만 준다. before · changeGroupId · batchId는 변경 API에서 더한다.
     */
    public record PendingChange(long changeId, int requestNo, ChangeType type, PartyRole requesterRole,
            List<ScheduleItem> after, String message, ChangeStatus status, Instant expiresAt, Instant signDueAt,
            ChangeSource source, Instant createdAt, Instant answeredAt) {
    }

    /** ChangeLimits(API 공통 데이터). requestsInCurrent는 빌린 사람이 다음 요청을 보낼 때 기준이다. */
    public record Limits(int changesUsed, int changesMax, int requestsInCurrent, int requestsMax, int splitsUsed,
            int splitsMax) {
    }

    /**
     * TODO(결정필요): 명세에 rejections[] 칸 이름이 없어 예전 API 레퍼런스의 이름을 썼다.
     *
     * @param reason 빌려준 사람이 쓴 문장. 안 썼으면 null
     */
    public record Rejection(long changeId, ChangeType kind, ChangeStatus answer, String reason, Instant answeredAt) {
    }
}
