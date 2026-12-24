package com.unitel.unicampaign.domain.contact;

/** Loại trong danh sách không gửi (SRS BR-06.18 lớp 1, 2). */
public enum ContactBlockType {
    BLACKLIST("Blacklist"),
    VIP("VIP"),
    INTERNAL("Nội bộ"),
    ENTERPRISE("Doanh nghiệp"),
    OPT_OUT("Từ chối nhận (opt-out)");

    private final String label;

    ContactBlockType(String label) {
        this.label = label;
    }

    /** Nhãn tiếng Việt ghi vào lý do bỏ qua tin. */
    public String label() {
        return label;
    }
}
