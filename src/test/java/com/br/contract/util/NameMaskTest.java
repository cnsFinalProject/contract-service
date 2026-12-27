package com.br.contract.util;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

// user-service PersonalInfoMasker.maskName과 같은 결과여야 한다
class NameMaskTest {

    @ParameterizedTest
    @CsvSource(nullValues = "NULL", value = {
            "가, *", "가나, 가*", "가나다, 가*다", "가나다라, 가**라", "가 나 다, 가*다", "Fake Name, F*******", "가짜1, 가**",
            "NULL, NULL", "'  ', NULL"})
    void 이름을_가린다(String name, String masked) {
        assertThat(NameMask.mask(name)).isEqualTo(masked);
    }
}
