package com.unitel.unicampaign.domain.common;

import java.util.Locale;

/** Helper chuẩn hoá chuỗi đầu vào (username, code, LIKE pattern). */
public final class Texts {

    /** Ký tự escape dùng trong mọi JPQL {@code LIKE ... ESCAPE '!'}. */
    public static final char LIKE_ESCAPE = '!';

    private Texts() {
    }

    public static String trimToNull(String s) {
        if (s == null) {
            return null;
        }
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    /** Username lưu chữ thường — login/VSA so khớp không phân biệt hoa thường. */
    public static String normalizeUsername(String s) {
        String t = trimToNull(s);
        return t == null ? null : t.toLowerCase(Locale.ROOT);
    }

    /** Mã workspace lưu chữ HOA. */
    public static String normalizeCode(String s) {
        String t = trimToNull(s);
        return t == null ? null : t.toUpperCase(Locale.ROOT);
    }

    /**
     * Khoá so trùng tên: bỏ khoảng trắng đầu / cuối, gộp khoảng trắng liên tiếp thành một, chữ thường
     * (SRS BR-13.2: "  Phòng   BSD " trùng "phòng bsd"). Null nếu rỗng.
     */
    public static String nameKey(String s) {
        String t = trimToNull(s);
        return t == null ? null : t.replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    /**
     * Chuỗi tìm kiếm → pattern {@code %q%} chữ thường đã escape {@code ! % _};
     * null nếu q rỗng (JPQL dùng {@code :q IS NULL OR ...}).
     */
    public static String likePattern(String q) {
        String t = trimToNull(q);
        if (t == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder("%");
        for (char c : t.toLowerCase(Locale.ROOT).toCharArray()) {
            if (c == LIKE_ESCAPE || c == '%' || c == '_') {
                sb.append(LIKE_ESCAPE);
            }
            sb.append(c);
        }
        return sb.append('%').toString();
    }

    /**
     * Khoá tìm / so trùng "không phân biệt hoa thường và dấu tiếng Việt" (đặc tả Nhóm chiến dịch BR-12, BR-21): chữ
     * thường, bỏ dấu (tách NFD rồi bỏ dấu kết hợp U+0300–U+036F), đ → d. Không trim (người gọi tự trim). Dấu của chữ Lào
     * (U+0EB0…) không thuộc khoảng đó nên giữ nguyên — bỏ đi sẽ làm hai tên Lào khác nhau trùng nhau. Khớp hàm
     * translate() của migration V23 với chữ Việt dựng sẵn.
     */
    public static String fold(String s) {
        if (s == null) {
            return null;
        }
        String d = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD);
        StringBuilder sb = new StringBuilder(d.length());
        for (int i = 0; i < d.length(); i++) {
            char c = d.charAt(i);
            if (c >= '\u0300' && c <= '\u036F') {
                continue;
            }
            sb.append(c == 'đ' || c == 'Đ' ? 'd' : c);
        }
        return java.text.Normalizer.normalize(sb, java.text.Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
    }

    /** Như {@link #likePattern} nhưng trên chuỗi đã {@link #fold}: so với cột *_FOLD / NAME_NORMALIZED. */
    public static String foldLikePattern(String q) {
        String t = trimToNull(q);
        return t == null ? null : likePattern(fold(t));
    }
}
