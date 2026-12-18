package com.unitel.unicampaign.domain.segment;

import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.Texts;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.segment.SegmentEnums.SegmentSource;
import com.unitel.unicampaign.domain.segment.SegmentEnums.SegmentStatus;
import com.unitel.unicampaign.domain.segment.SegmentEnums.SegmentType;
import com.unitel.unicampaign.domain.segment.SegmentFileParser.ParseResult;
import com.unitel.unicampaign.domain.segment.SegmentMemberStore.MemberRow;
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

/**
 * Tệp khách hàng.
 * <ul>
 *   <li>QUERY: lưu điều kiện → BUILDING → sau commit, {@link SegmentBuildListener} chụp danh sách thuê bao thoả điều
 *       kiện từ LADS_SUBSCRIBER_PROFILE → READY (hoặc FAILED). Bảng hồ sơ chưa có job đồng bộ OCS thì ra 0.</li>
 *   <li>FILE: đọc file tải lên, chuẩn hoá ISDN, nạp ngay → READY.</li>
 *   <li>Xoá: chỉ khi không chiến dịch nào dùng.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class SegmentService {

    private final SegmentRepository repo;
    private final SegmentMemberStore members;
    private final ApplicationEventPublisher events;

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
        Segment s = newSegment(workspaceId, n, description, SegmentType.FILE, SegmentSource.FILE, SegmentStatus.READY, actor);
        s.setFileName(Texts.trimToNull(fileName));
        s.setTotalUsers(r.isdns().size());
        s.setImportTotalRows(r.totalRows());
        s.setImportInvalidRows(r.invalidRows());
        s.setImportDuplicateRows(r.duplicateRows());
        Segment saved = repo.saveAndFlush(s);                 // có ID và dòng cha trước khi nạp thành viên (FK)
        members.insertAll(saved.getId(), r.isdns());
        log.info("[SEGMENT] {} import tệp #{} '{}' từ {}: {} dòng, {} thuê bao hợp lệ, {} trùng, {} không hợp lệ", actor,
                saved.getId(), n, fileName, r.totalRows(), r.isdns().size(), r.duplicateRows(), r.invalidRows());
        return saved;
    }

    @Transactional(readOnly = true)
    public long estimate(List<SegmentCondition> conditions) {
        return members.countProfiles(SegmentSqlBuilder.build(conditions));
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

    /** Dựng tệp QUERY (gọi sau commit, xem {@link SegmentBuildListener}). Lỗi ném ra → listener ghi FAILED. */
    @Transactional
    public void build(long segmentId) {
        Segment s = repo.findById(segmentId).orElse(null);
        if (s == null || s.getStatus() != SegmentStatus.BUILDING || s.getType() != SegmentType.QUERY) {
            return;
        }
        int n = members.materialize(segmentId, SegmentSqlBuilder.build(s.getConditions()));
        s.setTotalUsers(n);
        s.setStatus(SegmentStatus.READY);
        s.setErrorMessage(null);
        s.setUpdatedAt(Instant.now());
        log.info("[SEGMENT] dựng xong tệp QUERY #{}: {} thuê bao", segmentId, n);
    }

    /** Transaction riêng — transaction của build() đã rollback. */
    @Transactional
    public void markFailed(long segmentId, String reason) {
        repo.findById(segmentId).ifPresent(s -> {
            s.setStatus(SegmentStatus.FAILED);
            String r = reason == null ? "Lỗi không xác định" : reason;
            s.setErrorMessage(r.length() > 1000 ? r.substring(0, 1000) : r);
            s.setUpdatedAt(Instant.now());
        });
    }

    /** Tệp QUERY còn kẹt BUILDING (vd BE tắt giữa chừng) — dựng lại khi DB sẵn sàng. */
    @Transactional(readOnly = true)
    public List<Long> pendingBuilds() {
        return repo.findIdsByTypeAndStatus(SegmentType.QUERY, SegmentStatus.BUILDING);
    }

    private String requireUniqueName(long workspaceId, String name) {
        String n = name == null ? "" : name.trim();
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
