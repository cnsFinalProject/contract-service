package com.br.contract.dto;

/**
 * INT-DOC-01 응답 중 계약에 저장하는 필드만 받는다.
 *
 * @param docHash 원문 PDF의 SHA-256. 두 사람은 이 지문에 서명한다
 */
public record OriginalDocumentResponse(String docHash) {
}
