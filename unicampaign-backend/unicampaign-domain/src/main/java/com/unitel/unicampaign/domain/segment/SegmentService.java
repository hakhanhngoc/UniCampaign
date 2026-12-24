package com.unitel.unicampaign.domain.segment;

import java.time.LocalDate;
import com.unitel.unicampaign.domain.subscriber.SubscriberSnapshotService;
import com.unitel.unicampaign.domain.segment.SegmentSqlBuilder.SqlFilter;
import com.unitel.unicampaign.domain.audience.Audience;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignStatus;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.FieldViolation;
import com.unitel.unicampaign.domain.common.Texts;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.segment.SegmentEnums.SegmentSource;
import com.unitel.unicampaign.domain.segment.SegmentEnums.SegmentStatus;
import com.unitel.unicampaign.domain.segment.SegmentEnums.SegmentType;
import com.unitel.unicampaign.domain.segment.SegmentFileParser.ParseResult;
import com.unitel.unicampaign.domain.segment.SegmentMemberStore.MemberRow;
import com.unitel.unicampaign.domain.contact.ContactGuard;
import com.unitel.unicampaign.domain.contact.ContactPolicy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Tệp khách hàng.
 * <ul>
 *   <li>QUERY: lưu điều kiện → BUILDING → sau commit, {@link SegmentBuildListener} chụp danh sách thuê bao thoả điều
 *       kiện từ LADS_SUBSCRIBER_PROFILE → READY (hoặc FAILED). Bảng hồ sơ chưa có job đồng bộ OCS thì ra 0.</li>
 *   <li>FILE: đọc file tải lên, chuẩn hoá ISDN, nạp ngay → READY.</li>
 *   <li>Xoá: chỉ khi không chiến dịch nào dùng, kể cả đã kết thúc (SRS BR-10.1).</li>
 *   <li>Lưu trữ / Khôi phục (SRS BR-10.3, BR-12.3): READY → ARCHIVED khi không còn chiến dịch chưa kết thúc dùng tệp;
 *       ARCHIVED → READY. Tệp lưu trữ không chọn được khi tạo chiến dịch (wizard chỉ lấy READY).</li>
 *   <li>SUBTRACT — phép trừ tệp A − B (SRS UC-11, BR-11.4): A và các tệp B cùng workspace, đang READY, B khác A →
 *       BUILDING → sau commit chụp thuê bao của A không thuộc B nào vào tệp mới → READY (hoặc FAILED). Tệp mới độc lập:
 *       không đổi khi A / B đổi hay bị xoá sau đó.</li>
 *   <li>AUDIENCE — nguồn BCCS3 Audience API: lưu request (bảng, cột số thuê bao, điều kiện) → BUILDING → sau commit,
 *       {@link AudienceSegmentImporter} stream danh sách từ BCCS3 và nạp theo lô → READY (hoặc FAILED). Request đã được
 *       BCCS3 xác nhận hợp lệ (verify) trước khi gọi {@link #createAudience}.</li>
 *   <li>Tạo lại (SRS BR-12.2): tệp QUERY / SUBTRACT / AUDIENCE FAILED dựng lại tại chỗ (QUERY với điều kiện cũ hoặc
 *       điều kiện mới; SUBTRACT với cùng tệp A, B — phải còn và đang READY; AUDIENCE gọi lại BCCS3 với request đã lưu).</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class SegmentService {

    private final SegmentRepository repo;
    private final SegmentMemberStore members;
    private final SubscriberSnapshotService snapshots;
    private final ApplicationEventPublisher events;
    private final ContactGuard guard;

    /** Chiến dịch đã kết thúc — không cản lưu trữ tệp (SRS BR-10.3). */
    static final List<CampaignStatus> FINISHED = List.of(CampaignStatus.COMPLETED, CampaignStatus.CANCELLED);

    /** Độ dài tối đa của tên tệp, tính sau khi bỏ khoảng trắng đầu / cuối (SRS UC-11). Cột DB vẫn 255 cho dữ liệu cũ. */
    public static final int NAME_MAX = 120;

    /** Số tệp loại trừ (B) tối đa của một phép trừ tệp. */
    public static final int SUBTRACT_MAX_EXCLUDES = 20;

    /** Loại tệp được dựng nền sau khi tạo (BUILDING → READY / FAILED). */
    static final List<SegmentType> BUILT_TYPES = List.of(SegmentType.QUERY, SegmentType.SUBTRACT, SegmentType.AUDIENCE);

    public record BulkDeleteResult(int deleted, List<Failure> failed) {
    }

    public record Failure(long id, String reason) {
    }

    @Transactional(readOnly = true)
    public Page<Segment> search(long workspaceId, String query, SegmentType type, SegmentStatus status, Pageable pageable) {
        return repo.search(workspaceId, type, status, Texts.likePattern(query), pageable);
    }

    /** segmentId → số chiến dịch đang dùng (không có key = 0). */
    @Transactional(readOnly = true)
    public Map<Long, Long> campaignRefs(Collection<Long> ids) {
        Map<Long, Long> out = new HashMap<>();
        if (ids.isEmpty()) {
            return out;
        }
        for (Object[] row : repo.countCampaignRefs(ids)) {
            out.put((Long) row[0], (Long) row[1]);
        }
        return out;
    }

    /** segmentId → số chiến dịch chưa kết thúc đang dùng (không có key = 0). */
    @Transactional(readOnly = true)
    public Map<Long, Long> activeCampaignRefs(Collection<Long> ids) {
        Map<Long, Long> out = new HashMap<>();
        if (ids.isEmpty()) {
            return out;
        }
        for (Object[] row : repo.countActiveCampaignRefs(ids, FINISHED)) {
            out.put((Long) row[0], (Long) row[1]);
        }
        return out;
    }

    @Transactional(readOnly = true)
    public Segment get(long workspaceId, long id) {
        return repo.findByIdAndWorkspaceId(id, workspaceId).orElseThrow(() -> notFound(id));
    }

    @Transactional
    public Segment createQuery(long workspaceId, String name, String description, List<SegmentCondition> conditions,
                               String actor) {
        String n = requireUniqueName(workspaceId, name);
        SegmentSqlBuilder.build(conditions);                  // kiểm tra trước, lỗi → 400 kèm trường sai
        Segment s = newSegment(workspaceId, n, description, SegmentType.QUERY, SegmentSource.OCS, SegmentStatus.BUILDING, actor);
        s.setConditions(new ArrayList<>(conditions));
        Segment saved = repo.save(s);
        events.publishEvent(new SegmentBuildRequested(saved.getId()));
        log.info("[SEGMENT] {} tạo tệp QUERY #{} '{}' ({} điều kiện)", actor, saved.getId(), n, conditions.size());
        return saved;
    }

    @Transactional
    public Segment importFile(long workspaceId, String name, String description, String fileName, InputStream content,
                              String actor) throws IOException {
        String n = requireUniqueName(workspaceId, name);
        ParseResult r = SegmentFileParser.parse(content, fileName);
        if (r.isdns().isEmpty()) {
            throw UniCampaignException.withKey(ErrorCode.SEGMENT_FILE_INVALID, "error.SEGMENT_FILE_INVALID.noIsdn",
                    "File không có số thuê bao hợp lệ nào (đã đọc " + r.totalRows() + " dòng)", r.totalRows());
        }
        // BR-11.7 ý 3 (mục 16a): loại số ngoài đầu số Unitel trước khi nạp, số rời mạng / khoá 2 chiều sau khi nạp
        ContactPolicy policy = guard.policy();
        List<String> kept = ContactGuard.unitelOnly(r.isdns(), policy);
        if (kept.isEmpty()) {
            throw UniCampaignException.withKey(ErrorCode.SEGMENT_FILE_INVALID, "error.SEGMENT_FILE_INVALID.noUnitel",
                    "File không có số thuê bao Unitel nào (đã đọc " + r.totalRows() + " dòng)", r.totalRows());
        }
        Segment s = newSegment(workspaceId, n, description, SegmentType.FILE, SegmentSource.FILE, SegmentStatus.READY, actor);
        s.setFileName(Texts.trimToNull(fileName));
        s.setImportTotalRows(r.totalRows());
        s.setImportInvalidRows(r.invalidRows());
        s.setImportDuplicateRows(r.duplicateRows());
        Segment saved = repo.saveAndFlush(s);                 // có ID và dòng cha trước khi nạp thành viên (FK)
        members.insertAll(saved.getId(), kept);
        int filtered = r.isdns().size() - kept.size() + guard.removeBlockedMembers(saved.getId(), policy);
        saved.setTotalUsers(r.isdns().size() - filtered);
        saved.setImportFilteredRows(filtered);
        log.info("[SEGMENT] {} import tệp #{} '{}' từ {}: {} dòng, {} thuê bao hợp lệ, {} trùng, {} không hợp lệ, {} bị lọc",
                actor, saved.getId(), n, fileName, r.totalRows(), saved.getTotalUsers(), r.duplicateRows(), r.invalidRows(),
                filtered);
        return saved;
    }

    /**
     * Tệp "Từ kết quả chiến dịch" (CAMPAIGN_OUTCOME) do hệ thống tạo, READY ngay: {@code fill} nhận id tệp, nạp thành
     * viên (INSERT … SELECT trong cùng transaction) và trả số dòng đã nạp. Danh sách chốt lúc tạo, không dựng lại.
     */
    @Transactional
    public Segment createCampaignOutcome(long workspaceId, String name, String description,
                                         java.util.function.ToIntFunction<Long> fill, String actor) {
        String n = requireUniqueName(workspaceId, name);
        Segment s = newSegment(workspaceId, n, description, SegmentType.CAMPAIGN_OUTCOME, SegmentSource.CAMPAIGN,
                SegmentStatus.READY, actor);
        Segment saved = repo.saveAndFlush(s);                 // có ID và dòng cha trước khi nạp thành viên (FK)
        saved.setTotalUsers(fill.applyAsInt(saved.getId()));
        log.info("[SEGMENT] {} tạo tệp CAMPAIGN_OUTCOME #{} '{}': {} thuê bao", actor, saved.getId(), n, saved.getTotalUsers());
        return saved;
    }

    /** Tệp "Phép trừ tệp (A − B)": trả về BUILDING, thành viên dựng nền như tệp QUERY. */
    @Transactional
    public Segment createSubtract(long workspaceId, String name, String description, Long baseId, List<Long> excludeIds,
                                  String actor) {
        String n = requireUniqueName(workspaceId, name);
        SubtractSource src = resolveSubtract(workspaceId, baseId, excludeIds);
        Segment s = newSegment(workspaceId, n, description, SegmentType.SUBTRACT, SegmentSource.SEGMENT, SegmentStatus.BUILDING, actor);
        s.setSubtractSource(src);
        Segment saved = repo.save(s);
        events.publishEvent(new SegmentBuildRequested(saved.getId()));
        log.info("[SEGMENT] {} tạo tệp SUBTRACT #{} '{}' = #{} − {}", actor, saved.getId(), n, src.baseId(), src.excludeIds());
        return saved;
    }

    /**
     * Tệp nguồn BCCS3 Audience API: trả về BUILDING, {@link AudienceSegmentImporter} nạp nền sau commit. {@code request}
     * đã chuẩn hoá ({@code AudienceRequests.normalize}) và đã verify với BCCS3 ở tầng gọi (gọi mạng ngoài transaction).
     */
    @Transactional
    public Segment createAudience(long workspaceId, String name, String description, Audience.Request request,
                                  String actor) {
        String n = requireUniqueName(workspaceId, name);
        Segment s = newSegment(workspaceId, n, description, SegmentType.AUDIENCE, SegmentSource.BCCS3,
                SegmentStatus.BUILDING, actor);
        s.setAudienceRequest(request);
        Segment saved = repo.save(s);
        events.publishEvent(new SegmentBuildRequested(saved.getId()));
        log.info("[SEGMENT] {} tạo tệp AUDIENCE #{} '{}' từ BCCS3 bảng {} ({} điều kiện)", actor, saved.getId(), n,
                request.tableName(), request.filters().size());
        return saved;
    }

    /** Request BCCS3 của tệp AUDIENCE đang BUILDING; tệp khác loại / không còn BUILDING → rỗng (không nạp). */
    @Transactional(readOnly = true)
    public java.util.Optional<Segment> audienceToBuild(long segmentId) {
        return repo.findById(segmentId)
                .filter(s -> s.getType() == SegmentType.AUDIENCE && s.getStatus() == SegmentStatus.BUILDING);
    }

    /** Tiến độ nạp AUDIENCE: số thuê bao đã nạp tới lúc này (chỉ khi tệp còn BUILDING). */
    @Transactional
    public void audienceProgress(long segmentId, int loaded) {
        repo.findById(segmentId).filter(s -> s.getStatus() == SegmentStatus.BUILDING).ifPresent(s -> s.setTotalUsers(loaded));
    }

    /**
     * Nạp AUDIENCE xong → READY kèm thống kê như import file: {@code totalRows} dòng BCCS3 trả, {@code invalidRows} dòng
     * không có số thuê bao hợp lệ, trùng = phần còn lại ngoài số đã nạp.
     */
    @Transactional
    public void finishAudience(long segmentId, int totalRows, int invalidRows, int loaded) {
        repo.findById(segmentId).filter(s -> s.getStatus() == SegmentStatus.BUILDING).ifPresent(s -> {
            s.setTotalUsers(loaded);
            s.setImportTotalRows(totalRows);
            s.setImportInvalidRows(invalidRows);
            s.setImportDuplicateRows(Math.max(0, totalRows - invalidRows - loaded));
            s.setStatus(SegmentStatus.READY);
            s.setErrorMessage(null);
            s.setUpdatedAt(Instant.now());
            log.info("[SEGMENT] nạp xong tệp AUDIENCE #{}: {} dòng, {} thuê bao, {} không hợp lệ", segmentId, totalRows,
                    loaded, invalidRows);
        });
    }

    /** Số thuê bao còn lại của A − B (nút Ước tính) — kiểm A / B như khi tạo. */
    @Transactional(readOnly = true)
    public long estimateSubtract(long workspaceId, Long baseId, List<Long> excludeIds) {
        SubtractSource src = resolveSubtract(workspaceId, baseId, excludeIds);
        return members.countSubtract(src.baseId(), src.excludeIds());
    }

    /**
     * Tệp A và các tệp B của phép trừ: chọn đủ, B khác A, tối đa {@value #SUBTRACT_MAX_EXCLUDES} tệp B (trùng bỏ qua)
     * → 400; tệp không thuộc workspace → 404; tệp chưa READY → 409 SEGMENT_NOT_READY.
     */
    SubtractSource resolveSubtract(long workspaceId, Long baseId, List<Long> excludeIds) {
        List<Long> ids = excludeIds == null ? List.of() : excludeIds.stream().filter(Objects::nonNull).distinct().toList();
        List<FieldViolation> errors = new ArrayList<>();
        if (baseId == null) {
            errors.add(new FieldViolation("baseSegmentId", "error.validation.subtractBase", "Chưa chọn tệp gốc (A)"));
        }
        if (ids.isEmpty()) {
            errors.add(new FieldViolation("excludeSegmentIds", "error.validation.subtractExcludes",
                    "Chọn ít nhất một tệp loại trừ (B)"));
        } else if (ids.size() > SUBTRACT_MAX_EXCLUDES) {
            errors.add(new FieldViolation("excludeSegmentIds", "error.validation.subtractExcludesMax",
                    "Chọn tối đa " + SUBTRACT_MAX_EXCLUDES + " tệp loại trừ (B)", SUBTRACT_MAX_EXCLUDES));
        }
        if (baseId != null && ids.contains(baseId)) {
            errors.add(new FieldViolation("excludeSegmentIds", "error.validation.subtractSame",
                    "Tệp loại trừ (B) phải khác tệp gốc (A)"));
        }
        if (!errors.isEmpty()) {
            throw UniCampaignException.validation(errors);
        }
        Segment base = readySource(workspaceId, baseId);
        List<SubtractSource.Ref> refs = new ArrayList<>(ids.size());
        for (Long id : ids) {
            Segment b = readySource(workspaceId, id);
            refs.add(new SubtractSource.Ref(b.getId(), b.getName()));
        }
        return new SubtractSource(base.getId(), base.getName(), refs);
    }

    private Segment readySource(long workspaceId, long id) {
        Segment s = repo.findByIdAndWorkspaceId(id, workspaceId).orElseThrow(() -> notFound(id));
        if (!s.isReady()) {
            throw UniCampaignException.withKey(ErrorCode.SEGMENT_NOT_READY, "error.SEGMENT_NOT_READY.source",
                    "Tệp '" + s.getName() + "' chưa ở trạng thái Sẵn sàng", s.getName());
        }
        return s;
    }

    /** Ước tính trên ngày dữ liệu mới nhất; {@code snapshotDay} null = chưa nạp ngày nào (đếm 0). */
    public record Estimate(long count, LocalDate snapshotDay) {
    }

    @Transactional(readOnly = true)
    public Estimate estimate(List<SegmentCondition> conditions) {
        SqlFilter filter = SegmentSqlBuilder.build(conditions);
        LocalDate day = snapshots.latestDay().orElse(null);
        return new Estimate(members.countProfiles(filter, day), day);
    }

    /** Câu SQL của điều kiện lọc (giá trị điền sẵn) để người dùng xem — không chạm DB nên dùng được cả khi DB chết. */
    public String previewSql(List<SegmentCondition> conditions) {
        return SegmentSqlBuilder.preview(conditions);
    }

    @Transactional(readOnly = true)
    public Page<MemberRow> members(long workspaceId, long id, Pageable pageable) {
        Segment s = get(workspaceId, id);
        if (!s.isReady()) {
            throw new UniCampaignException(ErrorCode.SEGMENT_NOT_READY, "Tệp khách hàng chưa sẵn sàng");
        }
        long total = members.countMembers(id);
        return new PageImpl<>(members.page(id, (int) pageable.getOffset(), pageable.getPageSize()), pageable, total);
    }

    @Transactional
    public BulkDeleteResult bulkDelete(long workspaceId, List<Long> ids, String actor) {
        Map<Long, Long> refs = campaignRefs(ids);
        List<Failure> failed = new ArrayList<>();
        int deleted = 0;
        for (Long id : ids) {
            Segment s = repo.findByIdAndWorkspaceId(id, workspaceId).orElse(null);
            if (s == null) {
                failed.add(new Failure(id, "Không tồn tại"));
            } else if (refs.getOrDefault(id, 0L) > 0) {
                failed.add(new Failure(id, "Đang được chiến dịch sử dụng"));
            } else {
                repo.delete(s);                               // thành viên xoá theo ON DELETE CASCADE
                deleted++;
            }
        }
        log.info("[SEGMENT] {} xoá {} tệp, {} không xoá được", actor, deleted, failed.size());
        return new BulkDeleteResult(deleted, failed);
    }

    /** READY → ARCHIVED. Còn chiến dịch chưa kết thúc dùng tệp → 409 SEGMENT_IN_USE kèm mã chiến dịch. */
    @Transactional
    public Segment archive(long workspaceId, long id, String actor) {
        Segment s = get(workspaceId, id);
        if (s.getStatus() != SegmentStatus.READY) {
            throw UniCampaignException.withKey(ErrorCode.INVALID_TRANSITION, "error.INVALID_TRANSITION.segmentArchive",
                    "Chỉ lưu trữ được tệp ở trạng thái Sẵn sàng");
        }
        List<String> active = repo.findActiveCampaignCodes(id, FINISHED);
        if (!active.isEmpty()) {
            String codes = String.join(", ", active.size() > 5 ? active.subList(0, 5) : active)
                    + (active.size() > 5 ? "…" : "");
            throw new UniCampaignException(ErrorCode.SEGMENT_IN_USE,
                    "Tệp đang được dùng ở chiến dịch chưa kết thúc: " + codes, codes);
        }
        s.setStatus(SegmentStatus.ARCHIVED);
        s.setUpdatedAt(Instant.now());
        log.info("[SEGMENT] {} lưu trữ tệp #{} '{}'", actor, id, s.getName());
        return s;
    }

    /** ARCHIVED → READY. */
    @Transactional
    public Segment unarchive(long workspaceId, long id, String actor) {
        Segment s = get(workspaceId, id);
        if (s.getStatus() != SegmentStatus.ARCHIVED) {
            throw UniCampaignException.withKey(ErrorCode.INVALID_TRANSITION, "error.INVALID_TRANSITION.segmentUnarchive",
                    "Chỉ khôi phục được tệp đang lưu trữ");
        }
        s.setStatus(SegmentStatus.READY);
        s.setUpdatedAt(Instant.now());
        log.info("[SEGMENT] {} khôi phục tệp #{} '{}'", actor, id, s.getName());
        return s;
    }

    /**
     * Tạo lại tệp QUERY / SUBTRACT FAILED tại chỗ (SRS BR-12.2, UC-12 bước 4a): xoá lý do lỗi cũ, về BUILDING rồi dựng nền
     * như lúc tạo. QUERY: {@code conditions} null = giữ điều kiện đã lưu; có giá trị = thay điều kiện (kiểm tra như khi
     * tạo). SUBTRACT: bỏ qua {@code conditions}; tệp A, B phải còn và đang READY (kiểm như khi tạo).
     * Tệp FILE không bao giờ FAILED (import lỗi bị từ chối ngay, không tạo tệp — BR-11.7) nên không có "tải lại file".
     */
    @Transactional
    public Segment rebuild(long workspaceId, long id, List<SegmentCondition> conditions, String actor) {
        Segment s = get(workspaceId, id);
        if (s.getStatus() != SegmentStatus.FAILED || !BUILT_TYPES.contains(s.getType())) {
            throw UniCampaignException.withKey(ErrorCode.INVALID_TRANSITION, "error.INVALID_TRANSITION.segmentRebuild",
                    "Chỉ tạo lại được tệp lọc theo thuộc tính, phép trừ tệp hoặc tệp từ BCCS3 đang ở trạng thái Thất bại");
        }
        if (s.getType() == SegmentType.AUDIENCE) {
            conditions = null;                                // nạp lại với request BCCS3 đã lưu
        }
        if (s.getType() == SegmentType.SUBTRACT) {
            SubtractSource old = s.getSubtractSource();
            s.setSubtractSource(old == null ? resolveSubtract(workspaceId, null, null)
                    : resolveSubtract(workspaceId, old.baseId(), old.excludeIds()));
            conditions = null;
        }
        if (conditions != null) {
            SegmentSqlBuilder.build(conditions);              // lỗi → 400 kèm trường sai, tệp giữ nguyên FAILED
            s.setConditions(new ArrayList<>(conditions));
        }
        s.setStatus(SegmentStatus.BUILDING);
        s.setErrorMessage(null);
        s.setTotalUsers(0);
        if (s.getType() == SegmentType.AUDIENCE) {
            s.setImportTotalRows(null);
            s.setImportInvalidRows(null);
            s.setImportDuplicateRows(null);
        }
        s.setUpdatedAt(Instant.now());
        events.publishEvent(new SegmentBuildRequested(s.getId()));
        log.info("[SEGMENT] {} tạo lại tệp {} #{} '{}'{}", actor, s.getType(), id, s.getName(),
                conditions != null ? " với " + conditions.size() + " điều kiện mới" : "");
        return s;
    }

    /**
     * Dựng tệp QUERY / SUBTRACT (gọi sau commit, xem {@link SegmentBuildListener}). Lỗi ném ra → listener ghi FAILED.
     * Tệp AUDIENCE không dựng ở đây (gọi mạng, không được nằm trong transaction) — {@link AudienceSegmentImporter}.
     */
    @Transactional
    public void build(long segmentId) {
        Segment s = repo.findById(segmentId).orElse(null);
        if (s == null || s.getStatus() != SegmentStatus.BUILDING || !BUILT_TYPES.contains(s.getType())
                || s.getType() == SegmentType.AUDIENCE) {
            return;
        }
        int n;
        if (s.getType() == SegmentType.SUBTRACT) {
            n = buildSubtract(s);
        } else {
            LocalDate day = snapshots.latestDay().orElse(null);
            n = members.materialize(segmentId, SegmentSqlBuilder.build(s.getConditions()), day);
            s.setSnapshotDay(day);
        }
        s.setTotalUsers(n);
        s.setStatus(SegmentStatus.READY);
        s.setErrorMessage(null);
        s.setUpdatedAt(Instant.now());
        log.info("[SEGMENT] dựng xong tệp {} #{}: {} thuê bao", s.getType(), segmentId, n);
    }

    /**
     * A − B: tệp A, B phải còn trong workspace (thành viên của tệp đã xoá không còn, trừ đi sẽ ra kết quả sai). A, B đổi
     * trạng thái sau khi tạo (vd lưu trữ) vẫn dựng được — thành viên của chúng không đổi.
     */
    private int buildSubtract(Segment s) {
        SubtractSource src = s.getSubtractSource();
        if (src == null || src.excludeIds().isEmpty()) {
            throw new IllegalStateException("Thiếu tệp gốc (A) hoặc tệp loại trừ (B)");
        }
        List<Long> all = new ArrayList<>(src.excludeIds());
        all.add(src.baseId());
        long found = repo.findAllById(all).stream().filter(x -> x.getWorkspaceId().equals(s.getWorkspaceId())).count();
        if (found != all.size()) {
            throw new IllegalStateException("Tệp gốc (A) hoặc tệp loại trừ (B) đã bị xoá");
        }
        return members.materializeSubtract(s.getId(), src.baseId(), src.excludeIds());
    }

    /** Transaction riêng — transaction của build() đã rollback. */
    @Transactional
    public void markFailed(long segmentId, String reason) {
        repo.findById(segmentId).ifPresent(s -> {
            s.setStatus(SegmentStatus.FAILED);
            String r = reason == null ? "Lỗi không xác định" : reason;
            s.setErrorMessage(r.length() > 1000 ? r.substring(0, 1000) : r);
            s.setUpdatedAt(Instant.now());
            if (s.getType() == SegmentType.AUDIENCE) {
                s.setTotalUsers(0);                           // thành viên nạp dở đã bị xoá (AudienceSegmentImporter)
            }
        });
    }

    /** Tệp QUERY / SUBTRACT / AUDIENCE còn kẹt BUILDING (vd BE tắt giữa chừng) — dựng lại khi DB sẵn sàng. */
    @Transactional(readOnly = true)
    public List<Long> pendingBuilds() {
        return repo.findIdsByTypeInAndStatus(BUILT_TYPES, SegmentStatus.BUILDING);
    }

    private String requireUniqueName(long workspaceId, String name) {
        String n = name == null ? "" : name.trim();
        if (n.isEmpty() || n.length() > NAME_MAX) {
            throw UniCampaignException.withKey(ErrorCode.INVALID_PARAM, "error.INVALID_PARAM.segmentName",
                    "Tên tệp bắt buộc, tối đa " + NAME_MAX + " ký tự");
        }
        if (repo.existsName(workspaceId, n)) {
            throw new UniCampaignException(ErrorCode.SEGMENT_NAME_DUPLICATE,
                    "Tên tệp khách hàng '" + n + "' đã tồn tại trong workspace", n);
        }
        return n;
    }

    private static Segment newSegment(long workspaceId, String name, String description, SegmentType type,
                                      SegmentSource source, SegmentStatus status, String actor) {
        Segment s = new Segment();
        s.setWorkspaceId(workspaceId);
        s.setName(name);
        s.setDescription(Texts.trimToNull(description));
        s.setType(type);
        s.setSource(source);
        s.setStatus(status);
        s.setTotalUsers(0);
        s.setCreatedAt(Instant.now());
        s.setCreatedBy(actor);
        return s;
    }

    static UniCampaignException notFound(long id) {
        return UniCampaignException.notFound("error.notFound.segment", "Không tìm thấy tệp khách hàng id=" + id, id);
    }
}
