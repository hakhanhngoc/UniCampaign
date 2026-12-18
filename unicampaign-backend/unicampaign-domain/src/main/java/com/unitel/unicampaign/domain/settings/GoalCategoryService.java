package com.unitel.unicampaign.domain.settings;

import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.FieldViolation;
import com.unitel.unicampaign.domain.common.Texts;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Danh mục "Mục tiêu chuẩn" (SRS UC-21 tab Chính sách gửi chung, UC-06 trường 15, BR-04.5). SUPER_ADMIN thêm / sửa /
 * bật-tắt (quyền kiểm ở controller); không có xoá vì chiến dịch giữ id danh mục trong {@code goal.categoryId}.
 * Wizard chỉ chọn được danh mục đang bật ({@link #available}); {@code CampaignService} kiểm id mới chọn qua
 * {@link #findEnabled}.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class GoalCategoryService {

    public static final int CODE_MAX = 32;
    public static final int NAME_MAX = 100;
    public static final int DESCRIPTION_MAX = 500;

    /** Mã: chữ in hoa A–Z, số, gạch dưới; bắt đầu bằng chữ (vd {@code PACKAGE_UPGRADE}). */
    private static final Pattern CODE = Pattern.compile("[A-Z][A-Z0-9_]{0," + (CODE_MAX - 1) + "}");

    private final GoalCategoryRepository repo;

    @Transactional(readOnly = true)
    public List<GoalCategory> list() {
        return repo.findAllByOrderByIdAsc();
    }

    @Transactional(readOnly = true)
    public List<GoalCategory> available() {
        return repo.findByEnabledTrueOrderByIdAsc();
    }

    /** Danh mục theo id, kể cả đang tắt (hiển thị chiến dịch đã gắn từ trước). */
    @Transactional(readOnly = true)
    public Optional<GoalCategory> find(Long id) {
        return id == null ? Optional.empty() : repo.findById(id);
    }

    /** Danh mục đang bật theo id — rỗng nếu không có hoặc đã tắt. */
    @Transactional(readOnly = true)
    public Optional<GoalCategory> findEnabled(long id) {
        return repo.findById(id).filter(GoalCategory::isEnabled);
    }

    /** {@code code} được viết hoa trước khi kiểm; {@code enabled} vắng = bật. */
    @Transactional
    public GoalCategory create(String code, String name, String description, Boolean enabled, String actor) {
        String c = requireCode(code);
        String n = requireName(name);
        repo.findByCode(c).ifPresent(e -> {
            throw UniCampaignException.withKey(ErrorCode.GOAL_CATEGORY_DUPLICATE, "error.GOAL_CATEGORY_DUPLICATE.code",
                    "Mã mục tiêu " + c + " đã tồn tại", c);
        });
        requireUniqueName(n, null);
        GoalCategory g = new GoalCategory();
        g.setCode(c);
        g.setName(n);
        g.setDescription(Texts.trimToNull(description));
        g.setEnabled(enabled == null || enabled);
        g.setCreatedAt(Instant.now());
        g.setCreatedBy(actor);
        GoalCategory saved = repo.save(g);
        log.info("[GOAL_CATEGORY] {} thêm mục tiêu chuẩn {} \"{}\"", actor, c, n);
        return saved;
    }

    /** Sửa tên / mô tả / bật-tắt; mã không đổi. {@code enabled} vắng = giữ nguyên. */
    @Transactional
    public GoalCategory update(long id, String name, String description, Boolean enabled, String actor) {
        GoalCategory g = repo.findById(id).orElseThrow(() -> UniCampaignException.notFound(
                "error.notFound.goalCategory", "Không tìm thấy mục tiêu chuẩn id=" + id, id));
        String n = requireName(name);
        requireUniqueName(n, id);
        g.setName(n);
        g.setDescription(Texts.trimToNull(description));
        if (enabled != null) {
            g.setEnabled(enabled);
        }
        g.setUpdatedAt(Instant.now());
        g.setUpdatedBy(actor);
        log.info("[GOAL_CATEGORY] {} sửa mục tiêu chuẩn {} → \"{}\" ({})", actor, g.getCode(), n,
                g.isEnabled() ? "bật" : "tắt");
        return g;
    }

    private static String requireCode(String raw) {
        String c = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if (!CODE.matcher(c).matches()) {
            throw UniCampaignException.validation(List.of(new FieldViolation("code", "error.validation.goalCategoryCode",
                    "Mã gồm chữ in hoa, số và dấu _, bắt đầu bằng chữ, tối đa " + CODE_MAX + " ký tự", CODE_MAX)));
        }
        return c;
    }

    private static String requireName(String raw) {
        String n = Texts.trimToNull(raw);
        if (n == null || n.length() > NAME_MAX) {
            throw UniCampaignException.validation(List.of(new FieldViolation("name", "error.validation.goalCategoryName",
                    "Tên mục tiêu bắt buộc, tối đa " + NAME_MAX + " ký tự", NAME_MAX)));
        }
        return n;
    }

    private void requireUniqueName(String name, Long excludeId) {
        repo.findByNameIgnoreCase(name).filter(e -> !e.getId().equals(excludeId)).ifPresent(e -> {
            throw UniCampaignException.withKey(ErrorCode.GOAL_CATEGORY_DUPLICATE, "error.GOAL_CATEGORY_DUPLICATE.name",
                    "Tên mục tiêu \"" + name + "\" đã tồn tại", name);
        });
    }
}
