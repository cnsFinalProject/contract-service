package com.br.contract.client;

/**
 * INT-USR-01 응답에서 contract가 쓰는 칸. name은 실명이라 로그에 남기지 않는다.
 */
public record UserSummaryResponse(String name) {
}
