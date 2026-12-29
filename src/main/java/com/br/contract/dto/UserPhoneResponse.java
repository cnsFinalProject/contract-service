package com.br.contract.dto;

/** INT-USR-08 응답. 가리지 않은 번호이고 하이픈이 없다. 로그에 남기지 않는다 */
public record UserPhoneResponse(String phone) {
}
