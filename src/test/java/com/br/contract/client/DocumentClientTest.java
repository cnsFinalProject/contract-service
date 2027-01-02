package com.br.contract.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.br.common.client.FeignCommonConfig;
import com.br.common.error.BusinessException;
import com.br.common.error.CommonErrorCode;
import com.br.contract.dto.OriginalDocumentCreateRequest;
import com.br.contract.dto.OriginalDocumentCreateRequest.Installment;
import com.br.contract.dto.OriginalDocumentCreateRequest.Parties;
import com.br.contract.dto.OriginalDocumentCreateRequest.Party;
import com.br.contract.dto.OriginalDocumentCreateRequest.Terms;
import com.sun.net.httpserver.HttpServer;
import feign.RetryableException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.skyscreamer.jsonassert.JSONAssert;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.http.converter.autoconfigure.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.openfeign.FeignAutoConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

// 오류 변환과 시간 제한은 Feign 설정이 하는 일이라 Mockito 대역으로는 볼 수 없다. 실제 HTTP를 받는 가짜 document 서버를 띄운다
@SpringBootTest(classes = FeignCommonConfig.class, webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "SERVICE_TOKEN=test-service-token")
@ImportAutoConfiguration({FeignAutoConfiguration.class, JacksonAutoConfiguration.class,
        HttpMessageConvertersAutoConfiguration.class})
class DocumentClientTest {

    private static final String CREATED = """
            {"documentId":3,"contractNo":"L-20261229-0010","version":1,"docHash":"%s"}""".formatted("a".repeat(64));

    private static final LocalDate DUE = LocalDate.of(2027, 1, 31);
    private static final OriginalDocumentCreateRequest REQUEST = new OriginalDocumentCreateRequest(
            10L, "L-20261229-0010", 1, "ORIGINAL", 5L, null, null,
            new Parties(new Party(1L, "가짜하나", LocalDate.of(1999, 3, 5), "010-0000-0001"),
                    new Party(2L, "가짜둘", LocalDate.of(1998, 1, 2), "010-0000-0002")),
            new Terms(100, List.of(new Installment("1", DUE, 100))));

    private static final AtomicInteger calls = new AtomicInteger();
    private static volatile int status;
    private static volatile long delayMillis;
    private static volatile String path;
    private static volatile String token;
    private static volatile String body;
    private static final HttpServer server = startServer();

    private final DocumentClient documentClient;

    DocumentClientTest(@Autowired DocumentClient documentClient) {
        this.documentClient = documentClient;
    }

    @DynamicPropertySource
    static void documentBaseUrl(DynamicPropertyRegistry registry) {
        registry.add("br.document.base-url", () -> "http://127.0.0.1:" + server.getAddress().getPort());
    }

    @BeforeEach
    void setUp() {
        calls.set(0);
        status = 200;
        delayMillis = 0;
    }

    @AfterAll
    static void stopServer() {
        server.stop(0);
    }

    @Test
    void 명세의_필드로_보내고_지문을_받는다() throws Exception {
        assertThat(documentClient.createOriginal(REQUEST).docHash()).isEqualTo("a".repeat(64));

        assertThat(path).isEqualTo("/internal/documents");
        assertThat(token).isEqualTo("test-service-token");
        JSONAssert.assertEquals("""
                {"contractId":10,"contractNo":"L-20261229-0010","version":1,"kind":"ORIGINAL","offerId":5,
                 "parties":{"lender":{"userId":1,"name":"가짜하나","birthDate":"1999-03-05","phone":"010-0000-0001"},
                            "borrower":{"userId":2,"name":"가짜둘","birthDate":"1998-01-02","phone":"010-0000-0002"}},
                 "terms":{"amount":100,"installments":[{"label":"1","dueDate":"2027-01-31","amount":100}]}}
                """, body, true);
    }

    @Test
    void document가_5xx면_503_UPSTREAM_UNAVAILABLE이다() {
        status = 500;

        assertThatThrownBy(() -> documentClient.createOriginal(REQUEST))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CommonErrorCode.UPSTREAM_UNAVAILABLE));
        assertThat(calls).hasValue(1);
    }

    @Test
    @Timeout(15)
    void 원문을_만드는_동안_5초까지_기다리고_넘으면_끊는다() {
        delayMillis = 3_000;
        assertThat(documentClient.createOriginal(REQUEST).docHash()).hasSize(64);

        delayMillis = 6_000;
        assertThatThrownBy(() -> documentClient.createOriginal(REQUEST)).isInstanceOf(RetryableException.class);
        assertThat(calls).hasValue(2);
    }

    private static HttpServer startServer() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", exchange -> {
                calls.incrementAndGet();
                path = exchange.getRequestURI().getPath();
                token = exchange.getRequestHeaders().getFirst("X-Service-Token");
                body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                sleep(delayMillis);
                byte[] response = CREATED.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, response.length);
                exchange.getResponseBody().write(response);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
