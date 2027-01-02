package com.br.contract.event;

import com.br.contract.entity.ScheduleItem;
import java.util.List;

/**
 * 변경 적용(EVT-06, 토픽 change-accepted). 두 사람이 새 차용증에 서명한 뒤 trade가 받아 회차를 바꾼다.
 *
 * @param version     새 차용증의 버전
 * @param contractNo  새 차용증의 문서번호
 * @param newSchedule 아직 안 갚은 회차 전부
 */
public record ChangeAcceptedEvent(Long contractId, Long changeId, int version, String contractNo,
        List<ScheduleItem> newSchedule) {
}
