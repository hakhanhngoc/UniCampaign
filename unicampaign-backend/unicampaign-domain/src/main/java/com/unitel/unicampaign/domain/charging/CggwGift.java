package com.unitel.unicampaign.domain.charging;

import com.unitel.unicampaign.domain.pricing.ActionType;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

/**
 * Hành động cộng tài nguyên của chiến dịch đi qua CGGW {@code processCharging} (đề xuất gửi BOIT tạo tài khoản kết nối
 * cho UniCampaign, 2026-12-28; BOIT đã tạo tài khoản và whitelist IP server, cộng thử thật thành công cùng ngày): mỗi
 * loại hành động một {@code BalTypeID} OCS, tên hành động theo đúng dịch vụ đã đăng ký. Cộng tiền U-Money ({@code TOP_UP}) đi
 * qua ví U-Money, không qua CGGW.
 * <ul>
 *   <li>bal_01: tài khoản chính ← Cộng tiền tài khoản chính</li>
 *   <li>bal_24: tài khoản khuyến mại ← Cộng tiền tài khoản khuyến mại</li>
 *   <li>bal_19: data khuyến mại ← Cộng data khuyến mại</li>
 *   <li>bal_12: SMS ← Cộng SMS</li>
 *   <li>bal_14: phút gọi ← Cộng phút gọi</li>
 * </ul>
 * Số lượng gửi nguyên giá trị người tạo chiến dịch nhập (Kip / MB / tin / phút), chờ BOIT xác nhận đơn vị OCS của từng
 * BalTypeID (user 2026-12-28).
 */
public final class CggwGift {

    /** Tên kênh ghi vào {@code LADS_CAMPAIGN_SEND.CHANNEL} cho lượt cộng qua CGGW (không phải một {@code Channel} nhắn tin). */
    public static final String SEND_CHANNEL = "CGGW";

    /** CGGW từ chối khi {@code charging} ngoài (0, 1.000.000) — mã 201 trong tài liệu VCGW. */
    public static final long MAX_AMOUNT = 999_999;

    private static final Map<ActionType, Integer> BAL_TYPE;

    static {
        Map<ActionType, Integer> m = new EnumMap<>(ActionType.class);
        m.put(ActionType.ADD_MONEY, 1);
        m.put(ActionType.ADD_PROMOTION, 24);
        m.put(ActionType.ADD_DATA, 19);
        m.put(ActionType.ADD_SMS, 12);
        m.put(ActionType.ADD_CALL_MINUTES, 14);
        BAL_TYPE = Collections.unmodifiableMap(m);
    }

    private CggwGift() {
    }

    /** Loại hành động cộng qua CGGW. */
    public static Set<ActionType> types() {
        return BAL_TYPE.keySet();
    }

    public static boolean isGift(ActionType type) {
        return type != null && BAL_TYPE.containsKey(type);
    }

    /** BalTypeID của loại hành động; null nếu không đi qua CGGW. */
    public static Integer balTypeId(ActionType type) {
        return type == null ? null : BAL_TYPE.get(type);
    }

    /** Ánh xạ đầy đủ (cho API / màn cấu hình). */
    public static Map<ActionType, Integer> mapping() {
        return BAL_TYPE;
    }

    /**
     * {@code contents} theo tài liệu VCGW: {@code ACTION;Channel;CATE_NAME;ITEM_NAME;ITEM_TYPE} — đủ 5 trường, thiếu
     * trường thì CGGW trả 201. ACTION = GIFT, Channel = WEB (hệ thống web UniCampaign), CATE_NAME = UNICAMPAIGN,
     * ITEM_NAME = mã chiến dịch, ITEM_TYPE = loại hành động. Bỏ dấu {@code ;} và ký tự điều khiển khỏi từng trường.
     */
    public static String contents(String campaignCode, ActionType type) {
        return "GIFT;WEB;UNICAMPAIGN;" + field(campaignCode) + ";" + (type == null ? "" : type.name());
    }

    private static String field(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder b = new StringBuilder(s.length());
        s.chars().filter(c -> c >= 0x20 && c != 0x7F && c != ';').forEach(c -> b.append((char) c));
        String out = b.toString().trim();
        return out.length() > 100 ? out.substring(0, 100) : out;
    }
}
