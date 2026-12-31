package com.br.contract.service;

import com.br.common.error.ErrorCode;
import org.springframework.http.HttpStatus;

/** contract 전용 오류 코드. 이름과 HTTP 상태는 API 명세 오류 코드 탭을 따른다 */
public enum ContractErrorCode implements ErrorCode {

    CONTRACT_NOT_FOUND(HttpStatus.NOT_FOUND, "약속을 찾을 수 없어요."),
    ROLE_NOT_ALLOWED(HttpStatus.FORBIDDEN, "지금 역할로는 할 수 없어요."),
    JOIN_EXPIRED(HttpStatus.CONFLICT, "쓸 수 없는 QR이에요. 새 QR로 다시 연결해 주세요."),
    VERSION_CONFLICT(HttpStatus.CONFLICT, "그사이 내용이 바뀌었어요. 다시 확인해 주세요."),
    INVITEE_NOT_FOUND(HttpStatus.NOT_FOUND, "아이디를 찾을 수 없어요."),
    SELF_INVITE(HttpStatus.CONFLICT, "내 아이디로는 초대할 수 없어요."),
    NOT_INVITEE(HttpStatus.FORBIDDEN, "초대받은 계정으로 로그인해 주세요."),
    INVITE_EXPIRED(HttpStatus.GONE, "시간이 지난 초대예요."),
    INVITE_WITHDRAWN(HttpStatus.GONE, "상대가 초대를 거뒀어요."),
    TERMS_INVALID(HttpStatus.UNPROCESSABLE_CONTENT, "조건을 다시 확인해 주세요."),
    COUNTER_LIMIT_EXCEEDED(HttpStatus.CONFLICT, "역제안 5번을 모두 썼어요. 받은 제안에 합의하거나 거절해 주세요."),
    WITHDRAW_LIMIT_EXCEEDED(HttpStatus.CONFLICT, "제안은 3번까지만 거둘 수 있어요."),
    OFFER_DATE_PASSED(HttpStatus.CONFLICT, "첫 회차 날짜가 이미 됐어요. 날짜를 새로 정해야 합의할 수 있어요."),
    CHANGE_ALREADY_OPEN(HttpStatus.CONFLICT, "이미 진행 중인 변경 요청이 있어요."),
    CHANGE_LIMIT_EXCEEDED(HttpStatus.CONFLICT, "이 약속은 더 바꿀 수 없어요."),
    REQUEST_LIMIT_EXCEEDED(HttpStatus.CONFLICT, "이번 변경에서 보낼 수 있는 요청을 모두 썼어요."),
    CHANGE_EXPIRED(HttpStatus.GONE, "답할 수 있는 시간이 지났어요."),
    SCHEDULE_INVALID(HttpStatus.UNPROCESSABLE_CONTENT, "바꿀 일정을 다시 확인해 주세요."),
    SAME_AS_REJECTED(HttpStatus.UNPROCESSABLE_CONTENT, "바로 전에 거절된 요청과 같은 회차표예요."),
    REPAYMENT_IN_PROGRESS(HttpStatus.CONFLICT, "결과를 확인하고 있는 갚기가 있어요.");

    private final HttpStatus status;
    private final String message;

    ContractErrorCode(HttpStatus status, String message) {
        this.status = status;
        this.message = message;
    }

    @Override
    public HttpStatus status() {
        return status;
    }

    @Override
    public String message() {
        return message;
    }
}
