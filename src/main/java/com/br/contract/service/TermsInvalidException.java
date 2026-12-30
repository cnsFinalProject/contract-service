package com.br.contract.service;

import com.br.common.error.BusinessException;
import com.br.common.error.ErrorResponse.FieldError;
import java.util.List;

/** 조건이 틀림(422 TERMS_INVALID). BusinessException에는 틀린 칸을 실을 자리가 없어 따로 둔다 */
public class TermsInvalidException extends BusinessException {

    private final List<FieldError> fieldErrors;

    public TermsInvalidException(List<FieldError> fieldErrors) {
        super(ContractErrorCode.TERMS_INVALID);
        this.fieldErrors = List.copyOf(fieldErrors);
    }

    public List<FieldError> getFieldErrors() {
        return fieldErrors;
    }
}
