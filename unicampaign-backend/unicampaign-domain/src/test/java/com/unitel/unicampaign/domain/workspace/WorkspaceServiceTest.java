package com.unitel.unicampaign.domain.workspace;

import com.unitel.unicampaign.domain.auth.AuthUser;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.Texts;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.permission.PermissionEvaluator;
import com.unitel.unicampaign.domain.user.AppUser;
import com.unitel.unicampaign.domain.user.AppUserRepository;
import com.unitel.unicampaign.domain.user.SystemRole;
import com.unitel.unicampaign.domain.user.UserStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** SRS BR-13.2 / BR-18.2: tên workspace duy nhất toàn hệ thống (repo mock, không DB). */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class WorkspaceServiceTest {

    @Mock
    WorkspaceRepository workspaceRepo;
    @Mock
    WorkspaceMemberRepository memberRepo;
    @Mock
    AppUserRepository userRepo;
    @Mock
    PermissionEvaluator permissionEvaluator;

    WorkspaceService service;
    final List<Workspace> all = new ArrayList<>();
    final AuthUser sa = new AuthUser(1L, "superadmin", SystemRole.SUPER_ADMIN, null);

    @BeforeEach
    void setUp() {
        service = new WorkspaceService(workspaceRepo, memberRepo, userRepo, permissionEvaluator);
        when(workspaceRepo.findAll()).thenReturn(all);
        when(workspaceRepo.existsByCode(anyString())).thenReturn(false);
        when(workspaceRepo.save(any(Workspace.class))).thenAnswer(inv -> {
            Workspace w = inv.getArgument(0);
            w.setId(99L);
            return w;
        });
        AppUser owner = new AppUser();
        owner.setId(5L);
        owner.setUsername("owner_x");
        owner.setStatus(UserStatus.ACTIVE);
        when(userRepo.findByUsername("owner_x")).thenReturn(Optional.of(owner));
        ws(1L, "Phòng BSD");
        ws(2L, "Phòng BCD");
    }

    @Test
    @DisplayName("Chuẩn hoá tên để so trùng: bỏ khoảng trắng đầu / cuối, gộp khoảng trắng giữa, chữ thường")
    void nameKey() {
        assertThat(Texts.nameKey("  Phòng \t  BSD ")).isEqualTo("phòng bsd");
        assertThat(Texts.nameKey("   ")).isNull();
        assertThat(Texts.nameKey(null)).isNull();
    }

    @Test
    @DisplayName("Tạo workspace trùng tên (khác hoa thường, thừa khoảng trắng) → 409 WORKSPACE_NAME_DUPLICATE")
    void createDuplicateName() {
        assertCode(() -> service.create("NEW", "  phòng   bsd ", null, "owner_x", sa), ErrorCode.WORKSPACE_NAME_DUPLICATE);
        verify(workspaceRepo, never()).save(any());
    }

    @Test
    @DisplayName("Tạo workspace tên mới → lưu tên đã bỏ khoảng trắng đầu / cuối")
    void createUniqueName() {
        Workspace w = service.create("new", " Phòng Mới ", null, "owner_x", sa);
        assertThat(w.getName()).isEqualTo("Phòng Mới");
        assertThat(w.getCode()).isEqualTo("NEW");
    }

    @Test
    @DisplayName("Đổi tên trùng workspace khác → 409; giữ tên (đổi hoa thường) của chính mình → hợp lệ")
    void updateName() {
        assertCode(() -> service.update(1L, "PHÒNG  BCD", null, null, null, null, sa), ErrorCode.WORKSPACE_NAME_DUPLICATE);
        Workspace w = service.update(1L, "phòng bsd", "Mô tả", null, null, null, sa);
        assertThat(w.getName()).isEqualTo("phòng bsd");
    }

    @Test
    @DisplayName("Workspace cũ đã trùng tên từ trước vẫn sửa được mô tả khi không đổi tên")
    void legacyDuplicateKeepsWorking() {
        ws(3L, "Phòng BSD");
        Workspace w = service.update(3L, "Phòng BSD", "Mô tả mới", null, null, null, sa);
        assertThat(w.getDescription()).isEqualTo("Mô tả mới");
    }

    private void ws(long id, String name) {
        Workspace w = new Workspace();
        w.setId(id);
        w.setCode("WS" + id);
        w.setName(name);
        w.setStatus(WorkspaceStatus.ACTIVE);
        all.add(w);
        when(workspaceRepo.findById(id)).thenReturn(Optional.of(w));
    }

    private static void assertCode(Runnable r, ErrorCode code) {
        assertThatThrownBy(r::run)
                .isInstanceOf(UniCampaignException.class)
                .extracting(e -> ((UniCampaignException) e).getCode())
                .isEqualTo(code);
    }
}
