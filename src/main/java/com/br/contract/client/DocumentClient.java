package com.br.contract.client;

import com.br.contract.dto.OriginalDocumentCreateRequest;
import com.br.contract.dto.OriginalDocumentResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

/**
 * document-service 내부 API. 서비스 토큰과 오류 변환은 common의 FeignCommonConfig가, 시간 제한은 application.yaml이 맡는다.
 * 트랜잭션 안에서 부르지 않는다(공통 규칙 7장).
 */
@FeignClient(name = "document", url = "${br.document.base-url}")
public interface DocumentClient {

    /** INT-DOC-01 차용증 원문 만들기. 같은 제안으로 다시 부르면 새로 만들지 않고 처음 지문을 준다 */
    @PostMapping("/internal/documents")
    OriginalDocumentResponse createOriginal(@RequestBody OriginalDocumentCreateRequest request);
}
