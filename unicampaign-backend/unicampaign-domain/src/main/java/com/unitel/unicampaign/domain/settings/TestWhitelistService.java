package com.unitel.unicampaign.domain.settings;

import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.FieldViolation;
import com.unitel.unicampaign.domain.common.Texts;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.segment.IsdnNormalizer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Whitelist số nội bộ cho bắn tin thử chiến dịch (SRS BR-06.17, UC-21 tab Chính sách gửi chung). SUPER_ADMIN quản lý
 * (quyền kiểm ở controller); {@link #notAllowed} được {@code CampaignService.testSend} dùng để chặn số ngoài danh sách.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class TestWhitelistService {

    /** Ghi chú tối đa, khớp cột NOTE. */
    public static final int NOTE_MAX = 255;

    private final TestWhitelistRepository repo;

    @Transactional(readOnly = true)
    public List<TestWhitelistEntry> list() {
        return repo.findAllByOrderByIsdnAsc();
    }

    /** Số đang bật — để wizard cho chọn (SRS UC-06 trường 17). */
    @Transactional(readOnly = true)
    public List<TestWhitelistEntry> available() {
        return repo.findByEnabledTrueOrderByIsdnAsc();
    }

    @Transactional
    public TestWhitelistEntry create(String isdn, String note, Boolean enabled, String actor) {
        String n = requireIsdn(isdn);
        requireUnique(n, null);
        TestWhitelistEntry e = new TestWhitelistEntry();
        e.setIsdn(n);
        e.setNote(Texts.trimToNull(note));
        e.setEnabled(enabled == null || enabled);
        e.setCreatedAt(Instant.now());
        e.setCreatedBy(actor);
        TestWhitelistEntry saved = repo.save(e);
        log.info("[WHITELIST] {} thêm số bắn thử {}", actor, n);
        return saved;
    }

    @Transactional
    public TestWhitelistEntry update(long id, String isdn, String note, Boolean enabled, String actor) {
        TestWhitelistEntry e = get(id);
        String n = requireIsdn(isdn);
        requireUnique(n, id);
        e.setIsdn(n);
        e.setNote(Texts.trimToNull(note));
        if (enabled != null) {
            e.setEnabled(enabled);
        }
        e.setUpdatedAt(Instant.now());
        e.setUpdatedBy(actor);
        log.info("[WHITELIST] {} sửa số bắn thử #{} → {} ({})", actor, id, n, e.isEnabled() ? "bật" : "tắt");
        return e;
    }

    @Transactional
    public TestWhitelistEntry delete(long id, String actor) {
        TestWhitelistEntry e = get(id);
        repo.delete(e);
        log.info("[WHITELIST] {} xoá số bắn thử {}", actor, e.getIsdn());
        return e;
    }

    /**
     * Các số (giữ nguyên dạng người dùng nhập) không được bắn thử: sai định dạng hoặc không có trong whitelist đang bật.
     * Rỗng = mọi số đều được phép.
     */
    @Transactional(readOnly = true)
    public List<String> notAllowed(List<String> rawIsdns) {
        Set<String> normalized = new LinkedHashSet<>();
        for (String raw : rawIsdns) {
            IsdnNormalizer.normalize(raw).ifPresent(normalized::add);
        }
        Set<String> allowed = normalized.isEmpty() ? Set.of()
                : repo.findByEnabledTrueAndIsdnIn(normalized).stream().map(TestWhitelistEntry::getIsdn)
                .collect(Collectors.toSet());
        return rawIsdns.stream()
                .filter(raw -> IsdnNormalizer.normalize(raw).map(n -> !allowed.contains(n)).orElse(true))
                .toList();
    }

    private TestWhitelistEntry get(long id) {
        return repo.findById(id).orElseThrow(() -> UniCampaignException.notFound("error.notFound.testWhitelist",
                "Không tìm thấy số trong whitelist id=" + id, id));
    }

    private static String requireIsdn(String raw) {
        Optional<String> n = IsdnNormalizer.normalize(raw);
        if (n.isEmpty()) {
            throw UniCampaignException.validation(List.of(new FieldViolation("isdn", "error.validation.isdn",
                    "Số thuê bao không hợp lệ: " + raw, String.valueOf(raw))));
        }
        return n.get();
    }

    private void requireUnique(String isdn, Long excludeId) {
        repo.findByIsdn(isdn).filter(e -> !e.getId().equals(excludeId)).ifPresent(e -> {
            throw new UniCampaignException(ErrorCode.TEST_WHITELIST_DUPLICATE,
                    "Số " + isdn + " đã có trong whitelist", isdn);
        });
    }
}
