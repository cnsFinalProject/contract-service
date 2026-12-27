package com.br.contract.util;

import java.util.Arrays;

/** 이름 일부 가리기. user-service의 PersonalInfoMasker.maskName과 같은 규칙이라, INT-USR-02의 nameMasked와 같은 모양이 나온다. */
public final class NameMask {

    private NameMask() {
    }

    /**
     * 한 글자는 「*」, 두 글자는 「김*」, 세 글자 이상 한글은 「홍*동」, 그 밖에는 첫 글자만 남긴다.
     *
     * @return 이름이 없으면 null
     */
    public static String mask(String name) {
        if (name == null) {
            return null;
        }
        int[] letters = name.codePoints()
                .filter(cp -> !Character.isWhitespace(cp) && !Character.isSpaceChar(cp)).toArray();
        int length = letters.length;
        if (length == 0) {
            return null;
        }
        if (length == 1) {
            return "*";
        }
        String first = new String(letters, 0, 1);
        boolean hangul = Arrays.stream(letters).allMatch(cp -> cp >= 0xAC00 && cp <= 0xD7A3);
        if (length > 2 && hangul) {
            return first + "*".repeat(length - 2) + new String(letters, length - 1, 1);
        }
        return first + "*".repeat(length - 1);
    }
}
