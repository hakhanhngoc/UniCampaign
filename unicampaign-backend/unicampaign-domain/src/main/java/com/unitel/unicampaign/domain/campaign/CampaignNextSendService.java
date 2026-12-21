package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignStatus;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignType;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.Channel;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.GroupMode;
import com.unitel.unicampaign.domain.campaign.CampaignJson.ActionGroup;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignAction;
import com.unitel.unicampaign.domain.campaign.CampaignSendStore.Audience;
import com.unitel.unicampaign.domain.segment.Segment;
import com.unitel.unicampaign.domain.segment.SegmentEnums.SegmentType;
import com.unitel.unicampaign.domain.segment.SegmentService;
import com.unitel.unicampaign.domain.subscriber.SubscriberSnapshotStore;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * "Lần gửi tiếp theo" của một chiến dịch (yêu cầu 21/12/2026, mục 6): bao nhiêu khách hàng sẽ nhận tin ở đợt gửi kế
 * tiếp, và lúc nào. Tính đúng như bộ máy gửi tin ({@link CampaignDispatcher}) đang làm, để con số khớp với thực tế:
 * <ul>
 *   <li>Đã lập danh sách gửi: đọc các tin còn chờ — đợt tiếp theo = các tin có hạn trong {@value #BATCH_WINDOW_MINUTES}
 *       phút kể từ hạn sớm nhất.</li>
 *   <li>Chưa lập (chưa tới giờ chạy, đang chờ duyệt…): chia thành viên tệp vào các nhóm như lúc lập (Thử nghiệm:
 *       {@code testLimit} số đầu; nhóm đối chứng không nhận), lấy bước SMS sớm nhất.</li>
 * </ul>
 * Cả hai đều trừ số thuộc tệp của chiến dịch loại trừ đang chạy và — ở chế độ WHITELIST — số ngoài whitelist bắn thử.
 * Với tệp lọc theo thuộc tính, kèm số thuê bao thoả điều kiện trên ngày dữ liệu mới nhất: tệp không tự dựng lại, nên
 * con số này cho thấy tệp đã cũ tới đâu.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class CampaignNextSendService {

    /** Các tin có hạn cách nhau dưới khoảng này coi là cùng một đợt gửi. */
    static final int BATCH_WINDOW_MINUTES = 1;
    static final Set<CampaignStatus> ENDED = EnumSet.of(CampaignStatus.COMPLETED, CampaignStatus.CANCELLED,
            CampaignStatus.REJECTED);
    static final Set<CampaignStatus> AWAITING_APPROVAL = EnumSet.of(CampaignStatus.DRAFT, CampaignStatus.PENDING_APPROVAL);

    public enum State {
        /** Có đợt gửi tiếp theo (xem {@code planned}). */
        UPCOMING,
        /** Đã gửi hết danh sách (chiến dịch gửi một lần). */
        SENT_ALL,
        /** Chiến dịch đã kết thúc / bị huỷ / bị từ chối. */
        ENDED,
        /** Bộ máy gửi tin chưa hỗ trợ chiến dịch theo sự kiện. */
        EVENT_UNSUPPORTED,
        /** Chưa chọn tệp khách hàng. */
        NO_SEGMENT,
        /** Không có hành động SMS ở nhóm nhận tin (bộ máy hiện chỉ gửi SMS). */
        NO_SMS,
        /** Bộ máy gửi tin đang tắt ({@code UNICAMPAIGN_DISPATCH_MODE=OFF}). */
        DISPATCH_OFF
    }

    /**
     * @param planned          true = đọc từ danh sách gửi đã lập; false = ước tính từ tệp
     * @param at               lúc dự kiến gửi; null = chưa biết (chạy ngay khi được duyệt)
     * @param paused           chiến dịch đang tạm dừng: đợt này chờ tiếp tục
     * @param awaitingApproval chiến dịch chưa được duyệt
     * @param customers        số khách hàng dự kiến nhận tin ở đợt này
     * @param messages         số tin SMS dự kiến gửi ở đợt này
     * @param candidates       số khách hàng của đợt trước khi trừ loại trừ / whitelist
     * @param excluded         số thuộc tệp của chiến dịch loại trừ đang chạy (bỏ qua)
     * @param notWhitelisted   số ngoài whitelist bắn thử (bỏ qua ở chế độ WHITELIST; 0 ở chế độ ALL)
     * @param segmentMembers   số thuê bao trong tệp (đã áp giới hạn chạy thử)
     * @param controlOrUnassigned số thuê bao của tệp không nhận tin ở bất kỳ đợt nào (nhóm đối chứng / ngoài phân bổ)
     * @param remainingMessages tổng tin còn chờ gửi (mọi đợt) khi đã lập danh sách
     * @param segmentSnapshotDay ngày dữ liệu dựng tệp (tệp lọc theo thuộc tính)
     * @param latestSnapshotDay  ngày dữ liệu thuê bao mới nhất
     * @param latestDayCount     số thuê bao thoả điều kiện tệp trên ngày dữ liệu mới nhất (chỉ tệp lọc theo thuộc
     *                           tính, khi có ngày mới hơn ngày dựng tệp)
     */
    public record NextSend(State state, String dispatchMode, boolean planned, Instant at, boolean paused,
                           boolean awaitingApproval, long customers, long messages, long candidates, long excluded,
                           long notWhitelisted, long segmentMembers, long controlOrUnassigned, long remainingMessages,
                           LocalDate segmentSnapshotDay, LocalDate latestSnapshotDay, Long latestDayCount) {

        static NextSend of(State state, String mode) {
            return new NextSend(state, mode, false, null, false, false, 0, 0, 0, 0, 0, 0, 0, 0, null, null, null);
        }
    }

    private final CampaignService campaigns;
    private final CampaignSendStore sends;
    private final CampaignDispatcher dispatcher;
    private final SubscriberSnapshotStore snapshots;
    private final SegmentService segments;

    @Transactional(readOnly = true)
    public NextSend nextSend(long workspaceId, long campaignId, Instant now) {
        Campaign c = campaigns.get(workspaceId, campaignId);
        CampaignDispatcher.Mode mode = dispatcher.mode();
        String m = mode.name();
        if (ENDED.contains(c.getStatus())) {
            return NextSend.of(State.ENDED, m);
        }
        if (mode == CampaignDispatcher.Mode.OFF) {
            return NextSend.of(State.DISPATCH_OFF, m);
        }
        if (c.getType() == CampaignType.EVENT) {
            return NextSend.of(State.EVENT_UNSUPPORTED, m);
        }
        if (c.getSegment() == null) {
            return NextSend.of(State.NO_SEGMENT, m);
        }
        boolean whitelistOnly = mode == CampaignDispatcher.Mode.WHITELIST;
        boolean paused = c.getStatus() == CampaignStatus.PAUSED;
        List<Long> excludes = c.getExcludeCampaignIds();

        if (sends.isPlanned(c.getId())) {
            Instant next = sends.nextDue(c.getId());
            if (next == null) {
                return NextSend.of(State.SENT_ALL, m);
            }
            Instant until = next.plus(Duration.ofMinutes(BATCH_WINDOW_MINUTES));
            Audience a = sends.pendingAudience(c.getId(), until, excludes);
            long messages = sends.pendingBefore(c.getId(), until);
            long customers = whitelistOnly ? a.eligibleWhitelist() : a.eligibleAll();
            // tin trong đợt của những thuê bao bị bỏ qua cũng không gửi: ước theo tỉ lệ thuê bao
            long sendable = a.customers() == 0 ? 0 : Math.round((double) messages * customers / a.customers());
            return new NextSend(State.UPCOMING, m, true, next.isBefore(now) ? now : next, paused, false, customers,
                    sendable, a.customers(), a.excluded(), whitelistOnly ? a.customers() - a.whitelisted() : 0, 0, 0,
                    sends.counts(c.getId()).pending(), null, null, null);
        }
        return estimate(c, now, whitelistOnly, paused, excludes, m);
    }

    /** Chưa lập danh sách gửi: chia tệp vào nhóm như {@link CampaignDispatcher#planOne}, lấy bước SMS sớm nhất. */
    private NextSend estimate(Campaign c, Instant now, boolean whitelistOnly, boolean paused, List<Long> excludes,
                              String mode) {
        List<ActionGroup> groups = c.getActionGroups() == null ? List.of() : c.getActionGroups();
        int[] bounds = new int[groups.size()];
        // từng nhóm nhận tin: độ trễ (phút) của mỗi hành động SMS
        List<List<Long>> smsOffsets = new ArrayList<>();
        int lo = 0;
        long earliest = Long.MAX_VALUE;
        for (int gi = 0; gi < groups.size(); gi++) {
            ActionGroup g = groups.get(gi);
            int hi = Math.min(100, lo + Math.max(0, g.allocationPercent()));
            bounds[gi] = hi;
            List<Long> offsets = new ArrayList<>();
            if (!g.isControl() && g.actions() != null && hi > lo) {
                boolean sequential = g.mode() != GroupMode.PARALLEL;
                long offset = 0;
                for (CampaignAction a : g.actions()) {
                    if (a == null) {
                        continue;
                    }
                    long at = sequential ? offset + Math.max(0, a.delayMinutes()) : Math.max(0, a.delayMinutes());
                    if (sequential) {
                        offset = at;
                    }
                    if (CampaignService.channelOf(a.type()) == Channel.SMS) {
                        offsets.add(at);
                        earliest = Math.min(earliest, at);
                    }
                }
            }
            smsOffsets.add(offsets);
            lo = hi;
        }
        Segment seg = c.getSegment();
        LocalDate latest = snapshots.latestDay().orElse(null);
        Long latestCount = null;
        if (seg.getType() == SegmentType.QUERY && latest != null && seg.getConditions() != null
                && !seg.getConditions().isEmpty() && (seg.getSnapshotDay() == null || latest.isAfter(seg.getSnapshotDay()))) {
            try {
                latestCount = segments.estimate(seg.getConditions()).count();
            } catch (RuntimeException e) {
                log.warn("[NEXT-SEND] không đếm được tệp #{} trên ngày {}: {}", seg.getId(), latest, e.toString());
            }
        }
        if (earliest == Long.MAX_VALUE) {
            NextSend none = NextSend.of(State.NO_SMS, mode);
            return new NextSend(none.state(), mode, false, null, paused, AWAITING_APPROVAL.contains(c.getStatus()), 0, 0,
                    0, 0, 0, 0, 0, 0, seg.getSnapshotDay(), latest, latestCount);
        }

        Long limit = c.getMode() == CampaignMode.TEST && c.getTestLimit() != null ? Long.valueOf(c.getTestLimit()) : null;
        final long first = earliest;
        Audience[] split = sends.segmentSplit(c.getId(), seg.getId(), limit, bounds, excludes);
        Audience batch = Audience.ZERO;
        Audience receiving = Audience.ZERO;
        long messages = 0;
        long members = 0;
        for (int gi = 0; gi < split.length; gi++) {
            members += split[gi].customers();
            List<Long> offsets = smsOffsets.get(gi);
            if (offsets.isEmpty()) {
                continue;
            }
            receiving = receiving.plus(split[gi]);
            long inBatch = offsets.stream().filter(o -> o == first).count();
            if (inBatch > 0) {
                batch = batch.plus(split[gi]);
                long perAction = whitelistOnly ? split[gi].eligibleWhitelist() : split[gi].eligibleAll();
                messages += perAction * inBatch;
            }
        }
        long total = limit == null ? seg.getTotalUsers() : Math.min(seg.getTotalUsers(), limit);
        total = Math.max(total, members);
        long customers = whitelistOnly ? batch.eligibleWhitelist() : batch.eligibleAll();
        boolean awaiting = AWAITING_APPROVAL.contains(c.getStatus());
        Instant base;
        if (c.getStatus() == CampaignStatus.RUNNING || c.getStatus() == CampaignStatus.PAUSED) {
            base = now;
        } else if (c.getStartAt() != null && c.getStartAt().isAfter(now)) {
            base = c.getStartAt();
        } else {
            base = awaiting ? null : now;
        }
        Instant at = base == null ? null : base.plus(Duration.ofMinutes(earliest));
        if (at != null) {
            Instant quiet = CampaignDispatcher.silentUntil(at, c.getSchedule() == null ? null : c.getSchedule().silentHours());
            if (quiet != null) {
                at = quiet;
            }
        }
        return new NextSend(State.UPCOMING, mode, false, at, paused, awaiting, customers, messages, batch.customers(),
                batch.excluded(), whitelistOnly ? batch.customers() - batch.whitelisted() : 0, total,
                Math.max(0, total - receiving.customers()), 0, seg.getSnapshotDay(), latest, latestCount);
    }
}
