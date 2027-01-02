package com.br.contract.service;

import com.br.contract.dto.BorrowedContractsResponse.Limits;
import com.br.contract.dto.ChangeResponse;
import com.br.contract.dto.MyAction;
import com.br.contract.entity.ChangeRequest;
import com.br.contract.entity.ChangeStatus;
import com.br.contract.entity.ChangeType;
import com.br.contract.entity.Contract;
import com.br.contract.entity.PartyRole;
import com.br.contract.entity.ScheduleItem;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** 계약 하나에 오간 변경 요청 전부. 먼저 보낸 것부터 담는다. 횟수 · 다시 제안 기한 · 바꾸기 전 회차표를 여기서 셈한다. */
class ChangeHistory {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private static final int CHANGES_MAX = 3;
    private static final int REQUESTS_MAX = 3;
    private static final int SPLITS_MAX = 3;

    private final List<ChangeRequest> requests;
    private final List<ScheduleItem> initialSchedule;
    private final Set<Long> waitingBatchIds;
    // 번호를 계산하는 사이 자정이 지나도 같은 날로 본다
    private final LocalDate today = LocalDate.now(KST);

    /** @param waitingBatchIds 아직 답하지 않은 사람이 있는 묶음 */
    ChangeHistory(List<ChangeRequest> requests, List<ScheduleItem> initialSchedule, Set<Long> waitingBatchIds) {
        this.requests = new ArrayList<>(requests);
        this.initialSchedule = initialSchedule;
        this.waitingBatchIds = waitingBatchIds;
    }

    List<ChangeRequest> requests() {
        return requests;
    }

    void add(ChangeRequest saved) {
        requests.add(saved);
    }

    boolean hasOpen() {
        return open().isPresent();
    }

    /** 답이나 서명을 기다리는 요청. 한 계약에 하나뿐이다 */
    Optional<ChangeRequest> open() {
        return requests.stream().filter(ChangeHistory::isOpen).findFirst();
    }

    /**
     * 상환 중인 계약에서 지금 할 일. 새 차용증은 수락한 사람이 먼저 서명한다(API-CTR-22).
     * TODO(3.3.7 상환): 빌린 사람의 REPAY는 갚는 날이 된 회차를 아는 trade에 물어야 한다. 그것을 가려야 하는 때는 null이다
     */
    MyAction myActionOf(Long userId, PartyRole role) {
        ChangeRequest open = open().orElse(null);
        if (open != null && !open.getRequesterId().equals(userId)) {
            return open.getStatus() == ChangeStatus.PENDING ? MyAction.RESPOND_CHANGE : MyAction.SIGN_CHANGE;
        }
        if (role == PartyRole.LENDER) {
            return open == null ? MyAction.WAIT_REPAYMENT : MyAction.WAIT_CHANGE;
        }
        // 갚는 날이 된 회차가 있으면 갚기가 먼저다
        return open == null || before(open).stream().anyMatch(item -> !item.dueDate().isAfter(today))
                ? null : MyAction.WAIT_CHANGE;
    }

    static boolean isOpen(ChangeRequest request) {
        return request.getStatus() == ChangeStatus.PENDING || request.getStatus() == ChangeStatus.ACCEPTED;
    }

    /** label이 origin을 바로 나눈 조각인지. 2-1-1은 2-1의 조각이고 2의 조각은 아니다. */
    static boolean isPartOf(String label, String origin) {
        return label.startsWith(origin + "-") && label.lastIndexOf('-') == origin.length();
    }

    Limits limits(Long senderId) {
        List<ChangeRequest> agreed = requests.stream()
                .filter(r -> r.getStatus() == ChangeStatus.ACCEPTED || r.getStatus() == ChangeStatus.APPLIED).toList();
        return new Limits(agreed.size(), CHANGES_MAX, requestsInCurrent(senderId), REQUESTS_MAX,
                (int) agreed.stream().filter(r -> r.getType() == ChangeType.SPLIT).count(), SPLITS_MAX);
    }

    int nextChangeNo(Long senderId) {
        if (requests.isEmpty()) {
            return 1;
        }
        int last = requests.getLast().getChangeNo();
        return requestsInCurrent(senderId) > 0 ? last : last + 1;
    }

    int nextRequestNo(Long senderId) {
        return requestsInCurrent(senderId) + 1;
    }

    /** 요청했던 사람이 같은 변경으로 다시 보낼 수 있는 마지막 날(API-CTR-33). 다시 보낼 수 없으면 null */
    LocalDate reproposeUntil(ChangeRequest request) {
        return request == requests.getLast() && canContinue(request) ? reproposeDeadline(request) : null;
    }

    /** 같은 변경에 든 첫 요청의 번호 */
    Long groupId(ChangeRequest request) {
        return requests.stream().filter(r -> r.getChangeNo() == request.getChangeNo()).findFirst().orElseThrow()
                .getId();
    }

    /** 바꾸기 전 회차표. 그 요청이 담은 회차만 남긴다. 그때 이미 갚은 회차는 요청에 없다. */
    List<ScheduleItem> before(ChangeRequest request) {
        List<ScheduleItem> base = requests.subList(0, requests.indexOf(request)).stream()
                .filter(r -> r.getStatus() == ChangeStatus.APPLIED).reduce((a, b) -> b)
                .map(ChangeRequest::getSchedule).orElse(initialSchedule);
        return base.stream().filter(item -> request.getSchedule().stream()
                .anyMatch(after -> after.label().equals(item.label()) || isPartOf(after.label(), item.label())))
                .toList();
    }

    /** 묶음은 모두 수락해야 서명 기한이 정해진다. 그 전에 저장된 기한은 DB 제약 때문에 넣은 값이라 알리지 않는다 */
    Instant signDueAt(ChangeRequest change) {
        return change.getBatchId() != null && waitingBatchIds.contains(change.getBatchId()) ? null
                : change.getSignDueAt();
    }

    ChangeResponse toResponse(ChangeRequest change, Contract contract) {
        return new ChangeResponse(change.getId(), groupId(change), change.getRequestNo(), change.getType(),
                contract.roleOf(change.getRequesterId()), before(change), change.getSchedule(), change.getMessage(),
                change.getStatus(), change.getExpiresAt(), signDueAt(change), change.getEndReason(),
                change.getRejectReasonCode(), change.getRejectMessage(), change.getSource(), change.getCreatedAt(),
                change.getAnsweredAt(), change.getAppliedAt(), change.getBatchId());
    }

    /**
     * 거절 · 철회 뒤에는 요청했던 쪽이 다시 보낼 때만 그 변경이 이어진다(API-CTR-29). 상대가 보내면 새 변경이다.
     * 마지막 요청까지 거절 · 철회됐거나 다시 제안 기한이 지났으면 그 변경은 끝났고, 다음 요청은 새 변경의 첫 요청이다(F-CTR-26).
     */
    private int requestsInCurrent(Long senderId) {
        if (requests.isEmpty()) {
            return 0;
        }
        ChangeRequest last = requests.getLast();
        return switch (last.getStatus()) {
            case PENDING, ACCEPTED -> last.getRequestNo();
            case REJECTED, WITHDRAWN ->
                    last.getRequesterId().equals(senderId) && canContinue(last) ? last.getRequestNo() : 0;
            case APPLIED, EXPIRED -> 0;
        };
    }

    private boolean canContinue(ChangeRequest last) {
        if (last.getStatus() != ChangeStatus.REJECTED && last.getStatus() != ChangeStatus.WITHDRAWN
                || last.getRequestNo() >= REQUESTS_MAX) {
            return false;
        }
        LocalDate deadline = reproposeDeadline(last);
        return deadline == null || !today.isAfter(deadline);
    }

    /** 바꾸려던 회차 중 가장 이른 원래 갚는 날의 전날 */
    private LocalDate reproposeDeadline(ChangeRequest request) {
        return before(request).stream().filter(item -> !request.getSchedule().contains(item))
                .map(ScheduleItem::dueDate).min(LocalDate::compareTo).map(due -> due.minusDays(1)).orElse(null);
    }
}
