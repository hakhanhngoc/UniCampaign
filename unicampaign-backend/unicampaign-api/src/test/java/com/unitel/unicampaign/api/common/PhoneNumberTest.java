package com.unitel.unicampaign.api.common;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

/** SRS BR-13.3: SĐT liên hệ gồm 8–15 chữ số, chỉ chữ số, + ở đầu, khoảng trắng, - ( ) . */
class PhoneNumberTest {

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "02055551234", "+856 20 5555 1234", "(021) 123-456", "021.123.4567", " 02055551234 ",
            "12345678", "123456789012345"})
    @DisplayName("Hợp lệ: trống, hoặc đúng ký tự cho phép và 8–15 chữ số")
    void valid(String phone) {
        assertThat(PhoneNumber.Validator.isValidPhone(phone)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"1234567", "1234567890123456", "020 5555 abc1", "+856+2055551234", "0205555#1234",
            "-- -- -- --", "856 20 5555 1234 +"})
    @DisplayName("Không hợp lệ: ít hơn 8 / quá 15 chữ số, có chữ cái, ký tự lạ, + không ở đầu")
    void invalid(String phone) {
        assertThat(PhoneNumber.Validator.isValidPhone(phone)).isFalse();
    }
}
