package com.br.contract.client;

import com.br.contract.dto.UserSummaryResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

/**
 * user-service 내부 API. 서비스 토큰과 오류 변환은 common의 FeignCommonConfig가, 시간 제한은 application.yaml이 맡는다.
 * 트랜잭션 안에서 부르지 않는다(공통 규칙 7장).
 */
@FeignClient(name = "user", url = "${br.user.base-url}")
public interface UserClient {

    /** INT-USR-01 당사자 정보 */
    @GetMapping("/internal/users/{userId}/summary")
    UserSummaryResponse getSummary(@PathVariable("userId") Long userId);
}
