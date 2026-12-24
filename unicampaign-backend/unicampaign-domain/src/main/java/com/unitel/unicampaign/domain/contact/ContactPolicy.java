package com.unitel.unicampaign.domain.contact;

import java.time.Instant;
import java.util.List;

/**
 * Ngưỡng chống làm phiền chung (LADS_CONTACT_POLICY, V36). {@code null} / danh sách rỗng = quy tắc đó tắt.
 *
 * @param freqCapDay        số tin tối đa mỗi thuê bao trong 1 ngày (giờ Lào), gộp mọi chiến dịch và workspace
 * @param freqCapWeek       như trên cho 1 tuần (thứ Hai – Chủ nhật)
 * @param blockedActStatus  mã ACT_STATUS coi là rời mạng / khoá 2 chiều
 * @param unitelPrefixes    đầu số Unitel dạng 856…; số không khớp đầu nào bị loại
 */
public record ContactPolicy(Integer freqCapDay, Integer freqCapWeek, List<String> blockedActStatus,
                            List<String> unitelPrefixes, Instant updatedAt, String updatedBy) {

    public static final ContactPolicy OFF = new ContactPolicy(null, null, List.of(), List.of(), null, null);

    public ContactPolicy {
        blockedActStatus = blockedActStatus == null ? List.of() : List.copyOf(blockedActStatus);
        unitelPrefixes = unitelPrefixes == null ? List.of() : List.copyOf(unitelPrefixes);
    }

    /** Số thuộc đầu số Unitel (danh sách trống = không kiểm). */
    public boolean unitel(String isdn) {
        return unitelPrefixes.isEmpty() || unitelPrefixes.stream().anyMatch(isdn::startsWith);
    }
}
