package com.br.contract.event;

/**
 * 도우미 요청안으로 보낸 변경 요청의 소식(EVT-07). ai가 요청안 상태를 맞춘다.
 * reasonCode · reason은 REJECTED일 때만 있고, 거절한 사람이 적지 않았으면 그때도 null이다.
 */
public record ChangeAnsweredEvent(Long contractId, Long changeId, String assistantDraftId, Answer answer,
        String reasonCode, String reason) {

    public enum Answer {
        SENT, WITHDRAWN, APPLIED, REJECTED, EXPIRED
    }
}
