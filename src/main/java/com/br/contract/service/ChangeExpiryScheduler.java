package com.br.contract.service;

import com.br.contract.entity.ChangeRequest;
import com.br.contract.entity.ChangeStatus;
import com.br.contract.repository.ChangeRequestRepository;
import java.time.Instant;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 답 기한(보낸 뒤 24시간)이 지난 변경 요청을 끝낸다. */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChangeExpiryScheduler {

    private final ChangeRequestRepository changeRequestRepository;
    private final ChangeService changeService;

    @Scheduled(cron = "${br.change.expiry-cron}")
    @SchedulerLock(name = "change-expiry", lockAtMostFor = "PT10M")
    public void expireOverdue() {
        for (ChangeRequest change : changeRequestRepository
                .findByStatusAndExpiresAtLessThanEqualOrderById(ChangeStatus.PENDING, Instant.now())) {
            try {
                changeService.expire(change);
            } catch (RuntimeException e) {
                // 하나가 실패해도 나머지는 끝낸다. 실패한 요청은 다음 실행이 다시 집는다
                log.error("변경 요청 만료 실패 changeId={}", change.getId(), e);
            }
        }
    }
}
