package com.br.contract.service;

import com.br.common.error.ErrorCode;
import org.springframework.http.HttpStatus;

/** contract 전용 오류 코드. 이름과 HTTP 상태는 API 명세 오류 코드 탭을 따른다 */
public enum ContractErrorCode implements ErrorCode {

    CONTRACT_NOT_FOUND(HttpStatus.NOT_FOUND, "약속을 찾을 수 없어요."),
    ROLE_NOT_ALLOWED(HttpStatus.FORBIDDEN, "지금 역할로는 할 수 없어요."),
    JOIN_EXPIRED(HttpStatus.CONFLICT, "시간이 지난 QR이에요. 새 QR로 다시 연결해 주세요."),
    JOIN_ALREADY_USED(HttpStatus.CONFLICT, "이미 사용한 QR이에요. 새 QR로 다시 연결해 주세요."),
    SELF_SCAN(HttpStatus.CONFLICT, "내가 띄운 QR은 찍을 수 없어요."),
    VERSION_CONFLICT(HttpStatus.CONFLICT, "그사이 내용이 바뀌었어요. 다시 확인해 주세요."),
    INVITEE_NOT_FOUND(HttpStatus.NOT_FOUND, "아이디를 찾을 수 없어요."),
    SELF_INVITE(HttpStatus.CONFLICT, "내 아이디로는 초대할 수 없어요."),
    NOT_INVITEE(HttpStatus.FORBIDDEN, "초대받은 계정으로 로그인해 주세요."),
    INVITE_EXPIRED(HttpStatus.GONE, "시간이 지난 초대예요."),
    INVITE_WITHDRAWN(HttpStatus.GONE, "상대가 초대를 거뒀어요.");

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
