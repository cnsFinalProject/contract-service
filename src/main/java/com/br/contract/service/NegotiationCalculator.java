package com.br.contract.service;

import com.br.contract.dto.MyAction;
import com.br.contract.dto.OfferTermsResponse;
import com.br.contract.entity.Offer;
import com.br.contract.entity.OfferStatus;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * 협상의 지금 모습을 계산한다. 누구 차례인지, 언제까지 답해야 하는지, 몇 번 남았는지가 모두 제안 목록에서 나온다.
 * 저장하지 않으므로 제안과 어긋날 일이 없다. 조회와 저장이 같은 계산을 쓴다.
 */
class NegotiationCalculator {

    /** 역제안은 두 사람을 합쳐 5번까지다 */
    private static final int COUNTER_MAX = 5;

    /** 거두기는 한 사람당 3번까지다 */
    private static final int WITHDRAW_MAX = 3;

    private static final Duration ANSWER_TTL = Duration.ofHours(24);

    private final Long lenderId;
    private final Long borrowerId;
    private final Instant startedAt;
    private final List<Offer> offers;

    /**
     * @param startedAt 협상이 시작된 시각. 답 기한을 쓰지 않으면 null이어도 된다
     * @param offers    이 계약의 모든 제안. 보낸 순서
     */
    NegotiationCalculator(Long lenderId, Long borrowerId, Instant startedAt, List<Offer> offers) {
        this.lenderId = lenderId;
        this.borrowerId = borrowerId;
        this.startedAt = startedAt;
        this.offers = offers;
    }

    /** 마지막 제안. 거둔 것도 마지막일 수 있다. 첫 제안 전이면 null */
    Offer latest() {
        return offers.isEmpty() ? null : offers.getLast();
    }

    /** 거두지 않은 마지막 제안. 없으면 null */
    Offer latestKept() {
        return offers.stream().filter(NegotiationCalculator::isKept).reduce((first, second) -> second).orElse(null);
    }

    /** 이 사람에게 보여 줄 제안. 상대가 거둔 제안은 뺀다 */
    List<Offer> visibleTo(Long userId) {
        return offers.stream().filter(offer -> isKept(offer) || offer.getProposerId().equals(userId)).toList();
    }

    /**
     * 지금 움직일 사람. 첫 제안은 빌리는 사람이 하고, 제안을 거두면 거둔 사람이 다시 쓴다. 끝난 협상이면 마지막에 답하지 않은 사람이다.
     * 합의했으면 null이다. TODO(3.3.4): 「다시 협상」을 누른 사람의 차례가 된다
     */
    Long turnUserId() {
        Offer latest = latest();
        if (latest == null) {
            return borrowerId;
        }
        return switch (latest.getStatus()) {
            case WITHDRAWN -> latest.getProposerId();
            case PROPOSED, COUNTERED, REJECTED, EXPIRED -> peerOf(latest.getProposerId());
            case ACCEPTED -> null;
        };
    }

    /** 답 기한(API turnExpiresAt). 차례가 넘어온 때부터 24시간이다 */
    Instant turnExpiresAt() {
        Offer latest = latest();
        if (latest == null) {
            return deadlineFrom(startedAt);
        }
        return switch (latest.getStatus()) {
            case PROPOSED -> deadlineFrom(latest.getCreatedAt());
            case WITHDRAWN -> deadlineFrom(latest.getUpdatedAt());
            case ACCEPTED, COUNTERED, REJECTED, EXPIRED -> null;
        };
    }

    /** 협상 중인 계약에서 이 사람이 할 일 */
    MyAction myActionOf(Long userId) {
        if (!userId.equals(turnUserId())) {
            return MyAction.WAIT_OFFER;
        }
        Offer latest = latest();
        return latest != null && latest.getStatus() == OfferStatus.PROPOSED
                ? MyAction.RESPOND_OFFER : MyAction.PROPOSE;
    }

    /** 남은 역제안 수(API counterRemaining). 거둔 제안은 세지 않는다. 거두지 않은 제안 가운데 첫 번째만 역제안이 아니다 */
    int counterRemaining() {
        long counters = Math.max(0, offers.stream().filter(NegotiationCalculator::isKept).count() - 1);
        return (int) Math.max(0, COUNTER_MAX - counters);
    }

    /** 이 사람에게 남은 거두기 수. 상대가 거둔 것은 세지 않는다 */
    int withdrawRemaining(Long userId) {
        long withdrawn = offers.stream()
                .filter(offer -> !isKept(offer) && offer.getProposerId().equals(userId))
                .count();
        return (int) Math.max(0, WITHDRAW_MAX - withdrawn);
    }

    /** 다음 제안의 저장 순서. 거둔 제안도 번호를 쓴다 */
    int nextSequence() {
        return offers.isEmpty() ? 1 : latest().getSequence() + 1;
    }

    /** 화면의 차수(API round). 거둔 제안까지 세면 상대가 번호가 건너뛴 것을 보고 거둔 사실을 안다 */
    int roundOf(Offer offer) {
        return (int) offers.stream()
                .filter(other -> isKept(other) && other.getSequence() < offer.getSequence())
                .count() + 1;
    }

    /** 이 제안이 고친 원래 제안. 거둔 제안은 건너뛴다. 첫 제안이면 null */
    Offer previousOf(Offer offer) {
        return offers.stream()
                .filter(other -> isKept(other) && other.getSequence() < offer.getSequence())
                .reduce((first, second) -> second)
                .orElse(null);
    }

    /**
     * 앞 제안에서 바뀐 칸(API changedFields). 회차 번호는 0부터다. 회차 수가 달라졌으면 짝을 지을 수 없어 installments 하나만 준다.
     *
     * @param previous 앞 제안의 조건. 첫 제안이면 null
     */
    static List<String> changedFields(OfferTermsResponse previous, OfferTermsResponse next) {
        List<String> fields = new ArrayList<>();
        if (previous == null) {
            return fields;
        }
        if (previous.amount() != next.amount()) {
            fields.add("amount");
        }
        if (!previous.dueDate().equals(next.dueDate())) {
            fields.add("dueDate");
        }
        if (previous.installments().size() != next.installments().size()) {
            fields.add("installments");
            return fields;
        }
        for (int i = 0; i < next.installments().size(); i++) {
            OfferTermsResponse.Installment before = previous.installments().get(i);
            OfferTermsResponse.Installment after = next.installments().get(i);
            if (before.amount() != after.amount()) {
                fields.add("installments[" + i + "].amount");
            }
            if (!before.dueDate().equals(after.dueDate())) {
                fields.add("installments[" + i + "].dueDate");
            }
        }
        return fields;
    }

    private Long peerOf(Long userId) {
        return userId.equals(lenderId) ? borrowerId : lenderId;
    }

    private static boolean isKept(Offer offer) {
        return offer.getStatus() != OfferStatus.WITHDRAWN;
    }

    /** DB가 밀리초까지만 저장하므로, 방금 저장한 제안과 다시 읽은 제안의 기한이 같도록 자른다 */
    private static Instant deadlineFrom(Instant time) {
        return time.truncatedTo(ChronoUnit.MILLIS).plus(ANSWER_TTL);
    }
}
