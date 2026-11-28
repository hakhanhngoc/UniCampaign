package com.unitel.unicampaign.domain.segment;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Chuẩn hoá số thuê bao Lào về dạng quốc tế không dấu "+": {@code 856XXXXXXXX} (11–13 chữ số).
 * Nhận: +856 20 5555 1234, 00856…, 020 5555 1234 (bỏ số 0 đầu), 2055551234 / 305551234 (thiếu mã nước),
 * và số Excel dạng 8.56205555E12 / 8562055551234.0. Có chữ cái → không phải số điện thoại.
 */
public final class IsdnNormalizer {

    private static final Pattern SCIENTIFIC = Pattern.compile("^[0-9]+(\\.[0-9]+)?[eE]\\+?[0-9]+$");

    private IsdnNormalizer() {
    }

    public static Optional<String> normalize(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String s = raw.trim();
        if (s.isEmpty()) {
            return Optional.empty();
        }
        if (SCIENTIFIC.matcher(s).matches()) {
            try {
                s = new BigDecimal(s).toPlainString();
            } catch (NumberFormatException e) {
                return Optional.empty();
            }
        }
        if (s.endsWith(".0")) {
            s = s.substring(0, s.length() - 2);
        }
        StringBuilder digits = new StringBuilder(s.length());
        for (char ch : s.toCharArray()) {
            if (ch >= '0' && ch <= '9') {
                digits.append(ch);
            } else if (ch != '+' && ch != ' ' && ch != '-' && ch != '.' && ch != '(' && ch != ')') {
                return Optional.empty();
            }
        }
        String d = digits.toString();
        if (d.startsWith("00856")) {
            d = d.substring(2);
        }
        if (!d.startsWith("856")) {
            if (d.startsWith("0")) {
                d = "856" + d.substring(1);
            } else if ((d.startsWith("20") && d.length() == 10) || (d.startsWith("30") && d.length() == 9)) {
                d = "856" + d;
            } else {
                return Optional.empty();
            }
        }
        return d.length() >= 11 && d.length() <= 13 ? Optional.of(d) : Optional.empty();
    }

    /** Hiển thị che giữa: 85620xxxxx234 (giữ 5 số đầu, 3 số cuối). */
    public static String mask(String isdn) {
        if (isdn == null || isdn.length() <= 8) {
            return isdn;
        }
        return isdn.substring(0, 5) + "x".repeat(isdn.length() - 8) + isdn.substring(isdn.length() - 3);
    }
}
