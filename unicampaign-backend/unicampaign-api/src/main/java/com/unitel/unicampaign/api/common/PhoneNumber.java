package com.unitel.unicampaign.api.common;

import jakarta.validation.Constraint;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import jakarta.validation.Payload;

import java.lang.annotation.Documented;
import java.lang.annotation.Retention;
import java.lang.annotation.Target;
import java.util.regex.Pattern;

import static java.lang.annotation.ElementType.ANNOTATION_TYPE;
import static java.lang.annotation.ElementType.FIELD;
import static java.lang.annotation.ElementType.METHOD;
import static java.lang.annotation.ElementType.PARAMETER;
import static java.lang.annotation.ElementType.TYPE_USE;
import static java.lang.annotation.RetentionPolicy.RUNTIME;

/**
 * Số điện thoại liên hệ (SRS BR-13.3, áp cả SĐT người dùng ở UC-19): sau khi bỏ khoảng trắng đầu / cuối,
 * khớp {@code ^[+]?[0-9\s\-().]{8,32}$} và gồm 8–15 chữ số. Null / trống là hợp lệ vì trường tuỳ chọn.
 * FE kiểm giống hệt trong {@code src/lib/validation.ts}.
 */
@Documented
@Constraint(validatedBy = PhoneNumber.Validator.class)
@Target({METHOD, FIELD, ANNOTATION_TYPE, PARAMETER, TYPE_USE})
@Retention(RUNTIME)
public @interface PhoneNumber {

    String message() default "{error.validation.phone}";

    Class<?>[] groups() default {};

    Class<? extends Payload>[] payload() default {};

    class Validator implements ConstraintValidator<PhoneNumber, String> {

        private static final Pattern FORMAT = Pattern.compile("^[+]?[0-9\\s\\-().]{8,32}$");

        @Override
        public boolean isValid(String value, ConstraintValidatorContext context) {
            return isValidPhone(value);
        }

        public static boolean isValidPhone(String value) {
            if (value == null || value.isBlank()) {
                return true;
            }
            String s = value.strip();
            if (!FORMAT.matcher(s).matches()) {
                return false;
            }
            long digits = s.chars().filter(c -> c >= '0' && c <= '9').count();
            return digits >= 8 && digits <= 15;
        }
    }
}
