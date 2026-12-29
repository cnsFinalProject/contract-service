package com.br.contract.event;

import java.time.Instant;

/** 협상 종료(EVT-05, 토픽 contract-ended). document가 받아 서명 전 원문을 30일 뒤에 지운다 */
public record ContractEndedEvent(Long contractId, Instant endedAt) {
}
