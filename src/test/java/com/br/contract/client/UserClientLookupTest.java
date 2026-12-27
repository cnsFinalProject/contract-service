package com.br.contract.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.br.common.client.FeignCommonConfig;
import com.br.common.client.InternalApiException;
import com.br.common.error.BusinessException;
import com.br.common.error.CommonErrorCode;
import com.br.contract.dto.UserLookupResponse;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.http.converter.autoconfigure.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.cloud.openfeign.FeignAutoConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

// INT-USR-02. user가 주는 세 가지 답(찾음, 탈퇴, 없음)을 가짜 user 서버로 받아 본다
@SpringBootTest(classes = FeignCommonConfig.class, webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "SERVICE_TOKEN=test-service-token")
@ImportAutoConfiguration({FeignAutoConfiguration.class, JacksonAutoConfiguration.class,
        HttpMessageConvertersAutoConfiguration.class})
class UserClientLookupTest {

    private static volatile int status;
    private static volatile String body;
    private static volatile String path;
    private static volatile String token;
    private static final HttpServer server = startServer();

    private final UserClient userClient;

    UserClientLookupTest(@Autowired UserClient userClient) {
        this.userClient = userClient;
    }

    @DynamicPropertySource
    static void userBaseUrl(DynamicPropertyRegistry registry) {
        registry.add("br.user.base-url", () -> "http://127.0.0.1:" + server.getAddress().getPort());
    }

    @AfterAll
    static void stopServer() {
        server.stop(0);
    }

    @Test
    void 아이디로_찾은_회원은_초대할_수_있다() {
        respond(200, """
                {"userId":7,"nameMasked":"가짜*","phoneLast4":"5678","status":"ACTIVE"}""");

        UserLookupResponse found = userClient.findByLoginId("fake01");

        assertThat(found).isEqualTo(new UserLookupResponse(7L, "가짜*", "5678", "ACTIVE"));
        assertThat(found.invitable()).isTrue();
        assertThat(path).isEqualTo("/internal/users/by-login-id/fake01");
        assertThat(token).isEqualTo("test-service-token");
    }

    @Test
    void 가입_중인_회원은_초대할_수_없다() {
        respond(200, """
                {"userId":7,"nameMasked":"가짜*","phoneLast4":"5678","status":"PENDING"}""");

        assertThat(userClient.findByLoginId("fake01").invitable()).isFalse();
    }

    @Test
    void 탈퇴한_회원은_200으로_오지만_초대할_수_없다() {
        respond(200, """
                {"userId":7,"nameMasked":null,"phoneLast4":null,"status":"WITHDRAWN"}""");

        UserLookupResponse found = userClient.findByLoginId("fake01");

        assertThat(found.nameMasked()).isNull();
        assertThat(found.invitable()).isFalse();
    }

    @Test
    void 없는_아이디는_NOT_FOUND로_와서_부르는_쪽이_INVITEE_NOT_FOUND로_바꿀_수_있다() {
        respond(404, """
                {"code":"NOT_FOUND","message":"찾을 수 없어요.","traceId":"t"}""");

        assertThatThrownBy(() -> userClient.findByLoginId("nobody"))
                .isInstanceOfSatisfying(InternalApiException.class, e -> {
                    assertThat(e.is("NOT_FOUND")).isTrue();
                    assertThat(e.getErrorCode().status().value()).isEqualTo(404);
                });
    }

    @Test
    void user가_5xx면_503_UPSTREAM_UNAVAILABLE이다() {
        respond(500, "{}");

        assertThatThrownBy(() -> userClient.findByLoginId("fake01"))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(CommonErrorCode.UPSTREAM_UNAVAILABLE));
    }

    private static void respond(int newStatus, String newBody) {
        status = newStatus;
        body = newBody;
    }

    private static HttpServer startServer() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", exchange -> {
                path = exchange.getRequestURI().getPath();
                token = exchange.getRequestHeaders().getFirst("X-Service-Token");
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/json");
                exchange.sendResponseHeaders(status, bytes.length);
                exchange.getResponseBody().write(bytes);
                exchange.close();
            });
            server.start();
            return server;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
