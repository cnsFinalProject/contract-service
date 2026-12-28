package com.br.contract.service;

import com.br.contract.util.Sha256;
import java.security.SecureRandom;
import java.util.Base64;

/** QR에 넣는 값. 원문은 앱에만 주고 DB와 로그에는 남기지 않는다. */
final class QrTokens {

    private static final SecureRandom RANDOM = new SecureRandom();

    private QrTokens() {
    }

    /** 무작위 32바이트를 URL에 쓸 수 있는 43자로 바꾼 값 */
    static String generate() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** DB에 저장하고 찾을 때 쓰는 SHA-256. 소문자 16진수 64자 */
    static String hash(String token) {
        return Sha256.hex(token);
    }
}
