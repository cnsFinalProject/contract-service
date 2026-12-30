package com.br.contract.controller;

import com.br.common.error.ErrorCode;
import com.br.common.error.ErrorResponse;
import com.br.common.web.TraceIdFilter;
import com.br.contract.service.TermsInvalidException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 틀린 칸(fieldErrors)을 실어 common과 같은 모양으로 답한다.
 * common의 GlobalExceptionHandler가 BusinessException을 모두 받으므로 그보다 먼저 본다.
 */
@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TermsInvalidExceptionHandler {

    @ExceptionHandler(TermsInvalidException.class)
    public ResponseEntity<ErrorResponse> handle(TermsInvalidException e) {
        ErrorCode code = e.getErrorCode();
        return ResponseEntity.status(code.status()).body(new ErrorResponse(
                code.name(), e.getMessage(), e.getFieldErrors(), e.getDetails(), TraceIdFilter.current()));
    }
}
