package com.unitel.unicampaign.domain.contact;

import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.FieldViolation;
import com.unitel.unicampaign.domain.common.Texts;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.segment.IsdnNormalizer;
import com.unitel.unicampaign.domain.segment.SegmentFileParser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.io.InputStream;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Cấu hình chống làm phiền toàn hệ thống (SRS BR-21.6, UC-21; yêu cầu bổ sung mục 9): ngưỡng Frequency Cap, mã ACT_STATUS
 * bị chặn, đầu số Unitel (LADS_CONTACT_POLICY) và danh sách không gửi (LADS_CONTACT_BLOCK). Chỉ SUPER_ADMIN sửa. Thực thi
 * ở {@link ContactGuard}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ContactPolicyService {

    public static final int CAP_MAX = 1000;
    public static final int NOTE_MAX = 500;
    private static final Pattern CODE = Pattern.compile("^[A-Za-z0-9_-]{1,16}$");
    private static final Pattern DIGITS = Pattern.compile("^[0-9]+$");
    private static final Pattern SPLIT = Pattern.compile("[,;\\s]+");

    private final JdbcTemplate jdbc;

    // ───────────── Ngưỡng ─────────────

    @Transactional(readOnly = true)
    public ContactPolicy get() {
        List<ContactPolicy> rows = jdbc.query("SELECT freq_cap_day, freq_cap_week, blocked_act_status, unitel_prefixes, "
                + "updated_at, updated_by FROM lads_contact_policy WHERE id = 1", (rs, i) -> new ContactPolicy(
                (Integer) rs.getObject("freq_cap_day"), (Integer) rs.getObject("freq_cap_week"),
                list(rs.getString("blocked_act_status")), list(rs.getString("unitel_prefixes")),
                instant(rs.getTimestamp("updated_at")), rs.getString("updated_by")));
        return rows.isEmpty() ? ContactPolicy.OFF : rows.get(0);
    }

    /**
     * Lưu ngưỡng. {@code blockedActStatus}, {@code unitelPrefixes}: chuỗi cách nhau dấu phẩy / chấm phẩy / khoảng trắng;
     * trống = tắt. Đầu số nhập 020… hoặc 20… được chuẩn hoá về 85620….
     */
    @Transactional
    public ContactPolicy update(Integer freqCapDay, Integer freqCapWeek, String blockedActStatus, String unitelPrefixes,
                                String actor) {
        List<FieldViolation> errors = new ArrayList<>();
        cap("freqCapDay", freqCapDay, errors);
        cap("freqCapWeek", freqCapWeek, errors);
        List<String> codes = new ArrayList<>();
        for (String c : tokens(blockedActStatus)) {
            if (!CODE.matcher(c).matches()) {
                errors.add(new FieldViolation("blockedActStatus", "error.validation.actStatus",
                        "Mã ACT_STATUS không hợp lệ: " + c, c));
                break;
            }
            codes.add(c);
        }
        List<String> prefixes = new ArrayList<>();
        for (String p : tokens(unitelPrefixes)) {
            Optional<String> n = prefix(p);
            if (n.isEmpty()) {
                errors.add(new FieldViolation("unitelPrefixes", "error.validation.prefix", "Đầu số không hợp lệ: " + p, p));
                break;
            }
            prefixes.add(n.get());
        }
        if (!errors.isEmpty()) {
            throw UniCampaignException.validation(errors);
        }
        Instant now = Instant.now();
        jdbc.update("INSERT INTO lads_contact_policy (id, freq_cap_day, freq_cap_week, blocked_act_status, unitel_prefixes, "
                        + "updated_at, updated_by) VALUES (1, ?, ?, ?, ?, ?, ?) ON CONFLICT (id) DO UPDATE SET "
                        + "freq_cap_day = EXCLUDED.freq_cap_day, freq_cap_week = EXCLUDED.freq_cap_week, "
                        + "blocked_act_status = EXCLUDED.blocked_act_status, unitel_prefixes = EXCLUDED.unitel_prefixes, "
                        + "updated_at = EXCLUDED.updated_at, updated_by = EXCLUDED.updated_by",
                freqCapDay, freqCapWeek, join(codes), join(prefixes), OffsetDateTime.ofInstant(now, ZoneOffset.UTC), actor);
        log.info("[CONTACT] {} cập nhật chống làm phiền: {}/ngày, {}/tuần, ACT_STATUS chặn {}, đầu số Unitel {}", actor,
                freqCapDay, freqCapWeek, codes, prefixes);
        return new ContactPolicy(freqCapDay, freqCapWeek, codes, prefixes, now, actor);
    }

    /** 020… / 20… / 85620… → 85620…; 4–12 chữ số sau chuẩn hoá. */
    static Optional<String> prefix(String raw) {
        String d = raw.replaceAll("[+\\s-]", "");
        if (!DIGITS.matcher(d).matches()) {
            return Optional.empty();
        }
        if (d.startsWith("00856")) {
            d = d.substring(2);
        }
        if (!d.startsWith("856")) {
            d = "856" + (d.startsWith("0") ? d.substring(1) : d);
        }
        return d.length() >= 4 && d.length() <= 12 ? Optional.of(d) : Optional.empty();
    }

    private static void cap(String field, Integer v, List<FieldViolation> errors) {
        if (v != null && (v < 1 || v > CAP_MAX)) {
            errors.add(new FieldViolation(field, "error.validation.range", "Phải trong khoảng 1–" + CAP_MAX, 1, CAP_MAX));
        }
    }

    private static List<String> tokens(String s) {
        if (s == null || s.isBlank()) {
            return List.of();
        }
        Set<String> out = new LinkedHashSet<>();
        for (String t : SPLIT.split(s.trim())) {
            if (!t.isEmpty()) {
                out.add(t);
            }
        }
        return List.copyOf(out);
    }

    private static List<String> list(String csv) {
        return csv == null || csv.isBlank() ? List.of() : Arrays.stream(csv.split(",")).map(String::trim)
                .filter(t -> !t.isEmpty()).toList();
    }

    private static String join(List<String> items) {
        return items.isEmpty() ? null : String.join(",", items);
    }

    private static Instant instant(Timestamp t) {
        return t == null ? null : t.toInstant();
    }

    // ───────────── Danh sách không gửi ─────────────

    private static final RowMapper<ContactBlock> BLOCK = (rs, i) -> new ContactBlock(rs.getLong("id"), rs.getString("isdn"),
            ContactBlockType.valueOf(rs.getString("block_type")), rs.getString("note"), instant(rs.getTimestamp("created_at")),
            rs.getString("created_by"));

    /** Tìm theo số (chứa chuỗi số đã nhập) hoặc ghi chú; {@code type} null = mọi loại. Mới thêm trước. */
    @Transactional(readOnly = true)
    public Page<ContactBlock> page(String query, ContactBlockType type, int page, int size) {
        String q = Texts.trimToNull(query);
        String digits = q == null ? "" : q.replaceAll("\\D", "");
        if (digits.startsWith("0")) {
            digits = digits.substring(1);
        }
        String where = " WHERE (? = '' OR block_type = ?) AND (? = '' OR (? <> '' AND isdn LIKE ?) OR LOWER(note) LIKE ?)";
        String t = type == null ? "" : type.name();
        String like = "%" + digits + "%";
        String noteLike = q == null ? "%" : "%" + q.toLowerCase(Locale.ROOT).replace("%", "\\%").replace("_", "\\_") + "%";
        String qq = q == null ? "" : q;
        Object[] args = {t, t, qq, digits, like, noteLike};
        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM lads_contact_block" + where, Long.class, args);
        Object[] pageArgs = Arrays.copyOf(args, args.length + 2);
        pageArgs[args.length] = size;
        pageArgs[args.length + 1] = (long) page * size;
        List<ContactBlock> rows = jdbc.query("SELECT id, isdn, block_type, note, created_at, created_by FROM lads_contact_block"
                + where + " ORDER BY id DESC LIMIT ? OFFSET ?", BLOCK, pageArgs);
        return new PageImpl<>(rows, PageRequest.of(page, size), total == null ? 0 : total);
    }

    /** Số theo từng loại, cho các thẻ đếm trên màn hình. */
    @Transactional(readOnly = true)
    public java.util.Map<ContactBlockType, Long> counts() {
        java.util.Map<ContactBlockType, Long> out = new java.util.EnumMap<>(ContactBlockType.class);
        for (ContactBlockType t : ContactBlockType.values()) {
            out.put(t, 0L);
        }
        jdbc.query("SELECT block_type, COUNT(*) n FROM lads_contact_block GROUP BY block_type",
                rs -> {
                    out.put(ContactBlockType.valueOf(rs.getString("block_type")), rs.getLong("n"));
                });
        return out;
    }

    /** Sai định dạng → 400 isdn; đã có cùng loại → 409 CONTACT_BLOCK_DUPLICATE. */
    @Transactional
    public ContactBlock add(String rawIsdn, ContactBlockType type, String note, String actor) {
        String isdn = IsdnNormalizer.normalize(rawIsdn).orElseThrow(() -> UniCampaignException.validation(List.of(
                new FieldViolation("isdn", "error.validation.isdn", "Số thuê bao không hợp lệ: " + rawIsdn, rawIsdn))));
        List<ContactBlock> rows = jdbc.query("INSERT INTO lads_contact_block (isdn, block_type, note, created_by) "
                        + "VALUES (?, ?, ?, ?) ON CONFLICT (isdn, block_type) DO NOTHING "
                        + "RETURNING id, isdn, block_type, note, created_at, created_by", BLOCK,
                isdn, type.name(), note(note), actor);
        if (rows.isEmpty()) {
            throw new UniCampaignException(ErrorCode.CONTACT_BLOCK_DUPLICATE,
                    "Số " + isdn + " đã có trong danh sách không gửi (" + type.label() + ")", isdn);
        }
        log.info("[CONTACT] {} thêm {} vào danh sách không gửi {}", actor, IsdnNormalizer.mask(isdn), type);
        return rows.get(0);
    }

    /** Import file .xlsx / .xls / .csv cùng định dạng tệp khách hàng; bỏ qua số đã có cùng loại. */
    @Transactional
    public BlockImportResult importFile(ContactBlockType type, String note, InputStream content, String fileName,
                                        String actor) throws IOException {
        SegmentFileParser.ParseResult r = SegmentFileParser.parse(content, fileName);
        if (r.isdns().isEmpty()) {
            throw UniCampaignException.withKey(ErrorCode.SEGMENT_FILE_INVALID, "error.SEGMENT_FILE_INVALID.noIsdn",
                    "File không có số thuê bao hợp lệ nào (đã đọc " + r.totalRows() + " dòng)", r.totalRows());
        }
        String n = note(note);
        int added = 0;
        List<String> all = r.isdns();
        for (int from = 0; from < all.size(); from += 1000) {
            List<String> batch = all.subList(from, Math.min(all.size(), from + 1000));
            int[] res = jdbc.batchUpdate("INSERT INTO lads_contact_block (isdn, block_type, note, created_by) "
                            + "VALUES (?, ?, ?, ?) ON CONFLICT (isdn, block_type) DO NOTHING",
                    batch.stream().map(i -> new Object[]{i, type.name(), n, actor}).toList());
            for (int x : res) {
                added += x > 0 ? 1 : 0;
            }
        }
        BlockImportResult out = new BlockImportResult(r.totalRows(), added, all.size() - added, r.duplicateRows(),
                r.invalidRows());
        log.info("[CONTACT] {} import {} vào danh sách không gửi {}: {}", actor, fileName, type, out);
        return out;
    }

    @Transactional
    public ContactBlock delete(long id, String actor) {
        List<ContactBlock> rows = jdbc.query("DELETE FROM lads_contact_block WHERE id = ? "
                + "RETURNING id, isdn, block_type, note, created_at, created_by", BLOCK, id);
        if (rows.isEmpty()) {
            throw UniCampaignException.notFound("error.notFound.contactBlock", "Không tìm thấy số trong danh sách không gửi");
        }
        log.info("[CONTACT] {} xoá {} khỏi danh sách không gửi {}", actor, IsdnNormalizer.mask(rows.get(0).isdn()),
                rows.get(0).type());
        return rows.get(0);
    }

    private static String note(String note) {
        String n = Texts.trimToNull(note);
        return n == null ? null : n.length() > NOTE_MAX ? n.substring(0, NOTE_MAX) : n;
    }
}
