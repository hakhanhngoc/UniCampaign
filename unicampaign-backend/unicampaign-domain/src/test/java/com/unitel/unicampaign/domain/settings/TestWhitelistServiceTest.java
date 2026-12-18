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

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** SRS BR-06.17: whitelist số nội bộ cho bắn tin thử (repo mock, không DB). */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class TestWhitelistServiceTest {

    @Mock
    TestWhitelistRepository repo;

    TestWhitelistService service;

    @BeforeEach
    void setUp() {
        service = new TestWhitelistService(repo);
        when(repo.findByIsdn(any())).thenReturn(Optional.empty());
        when(repo.save(any(TestWhitelistEntry.class))).thenAnswer(inv -> {
            TestWhitelistEntry e = inv.getArgument(0);
            e.setId(1L);
            return e;
        });
    }

    @Test
    @DisplayName("Thêm số: chuẩn hoá về 856…, bỏ khoảng trắng ghi chú, mặc định bật")
    void createNormalizes() {
        TestWhitelistEntry e = service.create("020 5555 1234", "  Máy test QA  ", null, "superadmin");
        assertThat(e.getIsdn()).isEqualTo("8562055551234");
        assertThat(e.getNote()).isEqualTo("Máy test QA");
        assertThat(e.isEnabled()).isTrue();
        assertThat(e.getCreatedBy()).isEqualTo("superadmin");
    }

    @Test
    @DisplayName("Số sai định dạng → 400 VALIDATION_ERROR; số đã có (kể cả viết khác dạng) → 409 TEST_WHITELIST_DUPLICATE")
    void invalidAndDuplicate() {
        assertCode(() -> service.create("abc", null, true, "sa"), ErrorCode.VALIDATION_ERROR);
        TestWhitelistEntry existing = entry(7L, "8562055551234", true);
        when(repo.findByIsdn("8562055551234")).thenReturn(Optional.of(existing));
        assertCode(() -> service.create("+856 20 5555 1234", null, true, "sa"), ErrorCode.TEST_WHITELIST_DUPLICATE);
        verify(repo, never()).save(any());
    }

    @Test
    @DisplayName("Sửa giữ nguyên số của chính nó không bị coi là trùng; trùng số khác → 409")
    void updateUniqueness() {
        TestWhitelistEntry self = entry(7L, "8562055551234", true);
        TestWhitelistEntry other = entry(8L, "8562055559999", true);
        when(repo.findById(7L)).thenReturn(Optional.of(self));
        when(repo.findByIsdn("8562055551234")).thenReturn(Optional.of(self));
        when(repo.findByIsdn("8562055559999")).thenReturn(Optional.of(other));
        TestWhitelistEntry r = service.update(7L, "2055551234", "ghi chú", false, "sa");
        assertThat(r.isEnabled()).isFalse();
        assertThat(r.getUpdatedBy()).isEqualTo("sa");
        assertCode(() -> service.update(7L, "2055559999", null, null, "sa"), ErrorCode.TEST_WHITELIST_DUPLICATE);
    }

    @Test
    @DisplayName("notAllowed: trả số sai định dạng và số không có / đang tắt trong whitelist, giữ dạng người dùng nhập")
    void notAllowed() {
        when(repo.findByEnabledTrueAndIsdnIn(anyCollection())).thenAnswer(inv -> {
            Collection<String> asked = inv.getArgument(0);
            return asked.contains("8562055551234") ? List.of(entry(1L, "8562055551234", true)) : List.of();
        });
        assertThat(service.notAllowed(List.of("020 5555 1234", "2055559999", "xyz"))).containsExactly("2055559999", "xyz");
        assertThat(service.notAllowed(List.of("+8562055551234"))).isEmpty();
    }

    @Test
    void unknownIdIsNotFound() {
        when(repo.findById(99L)).thenReturn(Optional.empty());
        assertCode(() -> service.delete(99L, "sa"), ErrorCode.NOT_FOUND);
    }

    private static TestWhitelistEntry entry(long id, String isdn, boolean enabled) {
        TestWhitelistEntry e = new TestWhitelistEntry();
        e.setId(id);
        e.setIsdn(isdn);
        e.setEnabled(enabled);
        return e;
    }

    private static void assertCode(Runnable r, ErrorCode code) {
        assertThatThrownBy(r::run)
                .isInstanceOf(UniCampaignException.class)
                .extracting(e -> ((UniCampaignException) e).getCode())
                .isEqualTo(code);
    }
}
