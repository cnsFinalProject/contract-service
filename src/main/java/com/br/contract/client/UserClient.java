package com.br.contract.client;

import com.br.contract.dto.UserLookupResponse;
import com.br.contract.dto.UserPhoneResponse;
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

    /**
     * INT-USR-02 아이디로 회원 찾기. 없는 아이디면 InternalApiException(NOT_FOUND)이다.
     * 아이디가 주소에 들어가고 「/」는 인코딩되지 않으므로, 아이디 규칙(영문 소문자와 숫자 4~20자)에 맞는지 확인한 뒤에 부른다.
     */
    @GetMapping("/internal/users/by-login-id/{loginId}")
    UserLookupResponse findByLoginId(@PathVariable("loginId") String loginId);

    /** INT-USR-08 전체 전화번호. 차용증에 찍을 때만 부른다 */
    @GetMapping("/internal/users/{userId}/phone")
    UserPhoneResponse getPhone(@PathVariable("userId") Long userId);
}
