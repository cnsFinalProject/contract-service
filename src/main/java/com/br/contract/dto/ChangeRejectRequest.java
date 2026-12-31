package com.br.contract.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/** API-CTR-32. 이유와 한마디는 모두 선택이다. */
public record ChangeRejectRequest(
        @Pattern(regexp = "MORE_INSTALLMENTS|DATE|AMOUNT|OTHER") String reasonCode,
        @Size(max = 100) String message) {
}
