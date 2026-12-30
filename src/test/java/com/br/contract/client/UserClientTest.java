package com.br.contract.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.br.common.client.FeignCommonConfig;
import com.br.common.error.BusinessException;
import com.br.common.error.CommonErrorCode;
import com.br.contract.dto.UserSummaryResponse;
import com.sun.net.httpserver.HttpServer;
import feign.RetryableException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.http.converter.autoconfigure.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.openfeign.FeignAutoConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

// 오류 변환과 시간 제한은 Feign 설정이 하는 일이라 Mockito 대역으로는 볼 수 없다. 실제 HTTP를 받는 가짜 user 서버를 띄운다
@SpringBootTest(classes = FeignCommonConfig.class, webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "SERVICE_TOKEN=test-service-token")
@ImportAutoConfiguration({FeignAutoConfiguration.class, JacksonAutoConfiguration.class,
        HttpMessageConvertersAutoConfiguration.class})
class UserClientTest {

    /** 명세 INT-USR-01과 INT-USR-08의 응답 필드 전부. contract가 받지 않는 필드도 넣는다 */
    private static final String SUMMARY = """
            {"name":"가짜이름","birthDate":"1999-03-15","phoneMasked":"010-****-5678","loginId":"fake01",
             "status":"ACTIVE","phone":"01000005678","primaryAccountSet":true,"pinSet":true}""";

    private static final AtomicInteger calls = new AtomicInteger();
    private static volatile int status;
    private static volatile long delayMillis;
    private static volatile String path;
    private static volatile String token;
    private static final HttpServer server = startServer();

    private final UserClient userClient;

    UserClientTest(@Autowired UserClient userClient) {
        this.userClient = userClient;
    }

    @DynamicPropertySource
    static void userBaseUrl(DynamicPropertyRegistry registry) {
        registry.add("br.user.base-url", () -> "http://127.0.0.1:" + server.getAddress().getPort());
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
    void 서비스_토큰을_실어_부르고_상대_정보를_받는다() {
        UserSummaryResponse response = userClient.getSummary(7L);

        assertThat(response).isEqualTo(
                new UserSummaryResponse("가짜이름", LocalDate.of(1999, 3, 15), "010-****-5678", "fake01"));
        assertThat(path).isEqualTo("/internal/users/7/summary");
        assertThat(token).isEqualTo("test-service-token");
    }

    @Test
    void 전화번호는_따로_받는다() {
        assertThat(userClient.getPhone(7L).phone()).isEqualTo("01000005678");
        assertThat(path).isEqualTo("/internal/users/7/phone");
    }

    @Test
    void user가_5xx면_503_UPSTREAM_UNAVAILABLE이고_다시_부르지_않는다() {
        status = 500;

        assertThatThrownBy(() -> userClient.getSummary(7L))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CommonErrorCode.UPSTREAM_UNAVAILABLE));
        assertThat(CommonErrorCode.UPSTREAM_UNAVAILABLE.status().value()).isEqualTo(503);
        assertThat(calls).hasValue(1);
    }

    @Test
    @Timeout(10)
    void 응답이_2초를_넘으면_끊고_다시_부르지_않는다() {
        delayMillis = 3_000;

        // common의 GlobalExceptionHandler가 503 UPSTREAM_UNAVAILABLE로 바꾸는 예외다
        assertThatThrownBy(() -> userClient.getSummary(7L)).isInstanceOf(RetryableException.class);
        assertThat(calls).hasValue(1);
    }

    private static HttpServer startServer() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", exchange -> {
                calls.incrementAndGet();
                path = exchange.getRequestURI().getPath();
                token = exchange.getRequestHeaders().getFirst("X-Service-Token");
                sleep(delayMillis);
                byte[] body = SUMMARY.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, body.length);
                exchange.getResponseBody().write(body);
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
