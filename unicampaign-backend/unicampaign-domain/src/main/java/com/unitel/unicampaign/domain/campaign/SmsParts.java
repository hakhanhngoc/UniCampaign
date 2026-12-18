package com.unitel.unicampaign.domain.campaign;

/**
 * Số bản tin SMS ghép theo SRS BR-06.4: ≤ 160 ký tự = 1 tin, dài hơn thì mỗi 153 ký tự một tin; tối đa 459 ký tự
 * (3 tin). Đếm theo nội dung người nhận đọc ({@link MessageParams#displayText}: mã link tính bằng văn bản hiển thị —
 * quyết định 18/12/2026) và theo đơn vị UTF-16 như {@code String.length} của JS, để khớp bộ đếm của wizard
 * ({@code ActionsStep.tsx}). Chưa tách GSM-7 / UCS-2 (70 / 67 ký tự cho tin có dấu) — chờ PO (mâu thuẫn M5).
 */
public final class SmsParts {

    public static final int SINGLE = 160;
    public static final int MULTI = 153;
    public static final int MAX_LENGTH = 459;

    private SmsParts() {
    }

    public static int count(String displayText) {
        int len = displayText == null ? 0 : displayText.length();
        return len <= SINGLE ? 1 : (len + MULTI - 1) / MULTI;
    }
}
