package com.br.contract.service;

import com.br.common.error.ErrorCode;
import org.springframework.http.HttpStatus;

/** contract 전용 오류 코드. 이름과 HTTP 상태는 API 명세 오류 코드 탭을 따른다 */
public enum ContractErrorCode implements ErrorCode {

    CONTRACT_NOT_FOUND(HttpStatus.NOT_FOUND, "약속을 찾을 수 없어요.");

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
