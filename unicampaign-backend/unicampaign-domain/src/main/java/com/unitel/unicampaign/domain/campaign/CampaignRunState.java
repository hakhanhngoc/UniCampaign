package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignStatus;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.ScheduleType;
import com.unitel.unicampaign.domain.campaign.CampaignJson.HistoryEntry;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Collection;
import java.util.EnumSet;
import java.util.Set;

/**
 * Dựng lại "chiến dịch có đang chạy tại thời điểm T" từ {@code HISTORY} (QA DEV-016 / DEV-022 mục B) — dùng chung cho
 * Dashboard Super Admin và dashboard workspace. Lấy mục lịch sử mới nhất có {@code at ≤ T} trong các action làm đổi
 * trạng thái:
 * <ul>
 *   <li>{@code START}, {@code RESUME} ⇒ RUNNING;</li>
 *   <li>{@code APPROVE} ⇒ RUNNING nếu lịch NOW / {@code startAt} null / {@code startAt ≤ at} (đúng logic
 *       {@link CampaignService#approve}), ngược lại SCHEDULED;</li>
 *   <li>{@code PAUSE}, {@code CANCEL}, {@code COMPLETE}, {@code REJECT}, {@code SUBMIT}, {@code CREATE} ⇒ không chạy;</li>
 *   <li>không có mục nào ⇒ không chạy.</li>
 * </ul>
 */
public final class CampaignRunState {

    /** Action làm đổi trạng thái (các action khác — nếu có — không ảnh hưởng). */
    static final Set<String> STATE_ACTIONS = Set.of("CREATE", "SUBMIT", "APPROVE", "REJECT", "START", "PAUSE",
            "RESUME", "CANCEL", "COMPLETE");

    /**
     * Chỉ chiến dịch đang ở các trạng thái này mới có thể từng RUNNING (không có đường quay lại DRAFT / chờ duyệt /
     * bị từ chối / lên lịch sau khi đã chạy) — lọc sẵn ở truy vấn cho nhẹ, kết quả không đổi.
     */
    public static final Set<CampaignStatus> MAY_HAVE_RUN = EnumSet.of(CampaignStatus.RUNNING, CampaignStatus.PAUSED,
            CampaignStatus.COMPLETED, CampaignStatus.CANCELLED);

    private CampaignRunState() {
    }

    public static boolean wasRunningAt(Campaign c, Instant t) {
        HistoryEntry last = lastStateEntry(c, t);
        if (last == null) {
            return false;
        }
        return switch (last.action()) {
            case "START", "RESUME" -> true;
            case "APPROVE" -> startsImmediately(c, parse(last.at()));
            default -> false;
        };
    }

    /**
     * Chiến dịch đã từng chạy (RUNNING ít nhất một lần): đang chạy / tạm dừng / hoàn thành, hoặc lịch sử có
     * {@code START} / {@code RESUME} / {@code PAUSE} / {@code COMPLETE}, hoặc {@code APPROVE} chạy ngay. Dùng cho quy tắc
     * "chỉ xoá chiến dịch chưa từng chạy" — chiến dịch huỷ khi còn chờ duyệt / mới lên lịch vẫn là chưa chạy.
     */
    public static boolean hasEverRun(Campaign c) {
        CampaignStatus s = c.getStatus();
        if (s == CampaignStatus.RUNNING || s == CampaignStatus.PAUSED || s == CampaignStatus.COMPLETED) {
            return true;
        }
        for (HistoryEntry h : c.getHistory()) {
            if (h == null || h.action() == null) {
                continue;
            }
            switch (h.action()) {
                case "START", "RESUME", "PAUSE", "COMPLETE" -> {
                    return true;
                }
                case "APPROVE" -> {
                    Instant at = parse(h.at());
                    if (at != null && startsImmediately(c, at)) {
                        return true;
                    }
                }
                default -> {
                }
            }
        }
        return false;
    }

    /** Chờ duyệt tại T: mục trạng thái mới nhất có {@code at ≤ T} là {@code SUBMIT} (dashboard chọn ngày trong quá khứ). */
    public static boolean wasPendingAt(Campaign c, Instant t) {
        HistoryEntry last = lastStateEntry(c, t);
        return last != null && "SUBMIT".equals(last.action());
    }

    public static long countPendingAt(Collection<Campaign> campaigns, Instant t) {
        return campaigns.stream().filter(c -> wasPendingAt(c, t)).count();
    }

    /** Mục lịch sử làm đổi trạng thái mới nhất có {@code at ≤ t}; cùng thời điểm thì mục ghi sau thắng. */
    private static HistoryEntry lastStateEntry(Campaign c, Instant t) {
        HistoryEntry last = null;
        Instant lastAt = null;
        for (HistoryEntry h : c.getHistory()) {
            if (h == null || !STATE_ACTIONS.contains(h.action())) {
                continue;
            }
            Instant at = parse(h.at());
            if (at == null || at.isAfter(t)) {
                continue;
            }
            if (lastAt == null || !at.isBefore(lastAt)) {
                last = h;
                lastAt = at;
            }
        }
        return last;
    }

    /**
     * Có lúc nào RUNNING trong {@code [from, to)}: đang chạy tại {@code from}, hoặc trong khoảng có {@code START} /
     * {@code RESUME} / {@code APPROVE} chạy ngay (xuất Excel dashboard — chiến dịch "phát sinh trong kỳ").
     */
    public static boolean ranDuring(Campaign c, Instant from, Instant to) {
        if (wasRunningAt(c, from)) {
            return true;
        }
        for (HistoryEntry h : c.getHistory()) {
            if (h == null || h.action() == null) {
                continue;
            }
            Instant at = parse(h.at());
            if (at == null || !at.isAfter(from) || !at.isBefore(to)) {
                continue;
            }
            switch (h.action()) {
                case "START", "RESUME" -> {
                    return true;
                }
                case "APPROVE" -> {
                    if (startsImmediately(c, at)) {
                        return true;
                    }
                }
                default -> {
                }
            }
        }
        return false;
    }

    public static long countRunningAt(Collection<Campaign> campaigns, Instant t) {
        return campaigns.stream().filter(c -> wasRunningAt(c, t)).count();
    }

    private static boolean startsImmediately(Campaign c, Instant approvedAt) {
        if (c.isInherited()) {
            return false;                       // chiến dịch kế thừa được duyệt thì vào Chờ lịch chạy, không chạy ngay
        }
        return c.getSchedule() == null || c.getSchedule().type() == ScheduleType.NOW
                || c.getStartAt() == null || !c.getStartAt().isAfter(approvedAt);
    }

    private static Instant parse(String at) {
        if (at == null) {
            return null;
        }
        try {
            return Instant.parse(at);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
