package com.br.contract.dto;

import java.util.List;

/**
 * INT-CTR-04 응답. 규칙에 걸려도 200이고 valid가 false다.
 */
public record ChangeValidateResponse(boolean valid, List<Error> errors) {

    /** @param code API-CTR-29의 오류 코드 */
    public record Error(String code, String message) {
    }
}
