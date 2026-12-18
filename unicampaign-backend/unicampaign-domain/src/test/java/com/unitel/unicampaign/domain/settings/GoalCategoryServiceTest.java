package com.unitel.unicampaign.domain.settings;

import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** SRS UC-21 / UC-06 trường 15: danh mục Mục tiêu chuẩn (repo mock, không DB). */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class GoalCategoryServiceTest {

    @Mock
    GoalCategoryRepository repo;

    GoalCategoryService service;

    @BeforeEach
    void setUp() {
        service = new GoalCategoryService(repo);
        when(repo.findByCode(any())).thenReturn(Optional.empty());
        when(repo.findByNameIgnoreCase(any())).thenReturn(Optional.empty());
        when(repo.save(any(GoalCategory.class))).thenAnswer(inv -> {
            GoalCategory g = inv.getArgument(0);
            g.setId(9L);
            return g;
        });
    }

    static GoalCategory existing(long id, String code, String name, boolean enabled) {
        GoalCategory g = new GoalCategory();
        g.setId(id);
        g.setCode(code);
        g.setName(name);
        g.setEnabled(enabled);
        return g;
    }

    @Test
    @DisplayName("Thêm: mã viết hoa, bỏ khoảng trắng tên / mô tả, mặc định bật")
    void createNormalizes() {
        GoalCategory g = service.create(" churn_save ", "  Giữ chân thuê bao  ", "  ", null, "superadmin");
        assertThat(g.getCode()).isEqualTo("CHURN_SAVE");
        assertThat(g.getName()).isEqualTo("Giữ chân thuê bao");
        assertThat(g.getDescription()).isNull();
        assertThat(g.isEnabled()).isTrue();
        assertThat(g.getCreatedBy()).isEqualTo("superadmin");
    }

    @Test
    @DisplayName("Mã sai dạng / tên trống hoặc quá 100 ký tự → 400; mã hoặc tên đã có → 409 GOAL_CATEGORY_DUPLICATE")
    void invalidAndDuplicate() {
        assertCode(() -> service.create("1ABC", "Tên", null, true, "sa"), ErrorCode.VALIDATION_ERROR);
        assertCode(() -> service.create("A-B", "Tên", null, true, "sa"), ErrorCode.VALIDATION_ERROR);
        assertCode(() -> service.create("A".repeat(33), "Tên", null, true, "sa"), ErrorCode.VALIDATION_ERROR);
        assertCode(() -> service.create("ABC", "   ", null, true, "sa"), ErrorCode.VALIDATION_ERROR);
        assertCode(() -> service.create("ABC", "x".repeat(101), null, true, "sa"), ErrorCode.VALIDATION_ERROR);

        when(repo.findByCode("REACTIVATION")).thenReturn(Optional.of(existing(1L, "REACTIVATION", "Kích hoạt lại", true)));
        assertThatThrownBy(() -> service.create("reactivation", "Khác", null, true, "sa"))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> {
                    assertThat(e.getCode()).isEqualTo(ErrorCode.GOAL_CATEGORY_DUPLICATE);
                    assertThat(e.getMessageKey()).isEqualTo("error.GOAL_CATEGORY_DUPLICATE.code");
                });
        when(repo.findByNameIgnoreCase("nâng cấp gói")).thenReturn(Optional.of(existing(2L, "PACKAGE_UPGRADE", "Nâng cấp gói", true)));
        assertThatThrownBy(() -> service.create("UPGRADE2", "nâng cấp gói", null, true, "sa"))
                .isInstanceOfSatisfying(UniCampaignException.class, e ->
                        assertThat(e.getMessageKey()).isEqualTo("error.GOAL_CATEGORY_DUPLICATE.name"));
        verify(repo, never()).save(any());
    }

    @Test
    @DisplayName("Sửa: đổi tên / mô tả / tắt, mã giữ nguyên; giữ tên cũ (chính nó) không bị coi là trùng; enabled vắng = giữ")
    void update() {
        GoalCategory g = existing(2L, "PACKAGE_UPGRADE", "Nâng cấp gói", true);
        when(repo.findById(2L)).thenReturn(Optional.of(g));
        when(repo.findByNameIgnoreCase("Nâng cấp gói")).thenReturn(Optional.of(g));

        service.update(2L, "Nâng cấp gói", "Gói data trở lên", false, "sa");
        assertThat(g.getCode()).isEqualTo("PACKAGE_UPGRADE");
        assertThat(g.isEnabled()).isFalse();
        assertThat(g.getDescription()).isEqualTo("Gói data trở lên");
        assertThat(g.getUpdatedBy()).isEqualTo("sa");

        service.update(2L, "Nâng cấp gói", null, null, "sa");
        assertThat(g.isEnabled()).as("enabled vắng").isFalse();

        when(repo.findByNameIgnoreCase("Kích hoạt lại")).thenReturn(Optional.of(existing(1L, "REACTIVATION", "Kích hoạt lại", true)));
        assertCode(() -> service.update(2L, "Kích hoạt lại", null, null, "sa"), ErrorCode.GOAL_CATEGORY_DUPLICATE);
        assertCode(() -> service.update(404L, "X", null, null, "sa"), ErrorCode.NOT_FOUND);
    }

    @Test
    @DisplayName("findEnabled: chỉ trả danh mục đang bật")
    void findEnabled() {
        when(repo.findById(1L)).thenReturn(Optional.of(existing(1L, "A", "A", true)));
        when(repo.findById(2L)).thenReturn(Optional.of(existing(2L, "B", "B", false)));
        assertThat(service.findEnabled(1L)).isPresent();
        assertThat(service.findEnabled(2L)).isEmpty();
        assertThat(service.findEnabled(3L)).isEmpty();
        assertThat(service.find(null)).isEmpty();
    }

    private static void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, ErrorCode code) {
        assertThatThrownBy(call).isInstanceOfSatisfying(UniCampaignException.class,
                e -> assertThat(e.getCode()).isEqualTo(code));
    }
}
