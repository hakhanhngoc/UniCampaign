package com.unitel.unicampaign.web.security;

import com.unitel.unicampaign.domain.auth.AuthUser;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.user.AppUser;
import com.unitel.unicampaign.domain.user.SystemRole;
import com.unitel.unicampaign.domain.user.UserStateService;
import com.unitel.unicampaign.domain.user.UserStateService.UserState;
import com.unitel.unicampaign.domain.user.UserStatus;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** QA DEV-002: trạng thái + system role theo DB ở từng request, không tin claim {@code sr} trong token. */
class JwtAuthenticationFilterTest {

    final JwtUtil jwt = new JwtUtil(new JwtProperties(JwtUtilTest.SECRET, Duration.ofMinutes(30), Duration.ofDays(7),
            "unicampaign-unitel"));
    final UserStateService states = mock(UserStateService.class);
    final JwtAuthenticationFilter filter = new JwtAuthenticationFilter(jwt, states);

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private String tokenOf(long id, SystemRole role) {
        AppUser u = new AppUser();
        u.setId(id);
        u.setUsername("user" + id);
        u.setSystemRole(role);
        return jwt.issueAccessToken(u, 5L).token();
    }

    /** Chạy filter, trả Authentication mà chain phía sau nhìn thấy (null nếu không xác thực). */
    private Authentication run(MockHttpServletRequest req) throws Exception {
        AtomicReference<Authentication> seen = new AtomicReference<>();
        filter.doFilter(req, new MockHttpServletResponse(), new MockFilterChain() {
            @Override
            public void doFilter(ServletRequest request, ServletResponse response) {
                seen.set(SecurityContextHolder.getContext().getAuthentication());
            }
        });
        return seen.get();
    }

    private MockHttpServletRequest request(String token) {
        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/v1/me");
        req.addHeader("Authorization", "Bearer " + token);
        return req;
    }

    @Test
    @DisplayName("User đã bị khoá: token cũ còn hạn → không xác thực, đánh dấu UNAUTHORIZED (→ 401)")
    void lockedUserRejected() throws Exception {
        when(states.find(7L)).thenReturn(Optional.of(new UserState(UserStatus.LOCKED, SystemRole.USER)));
        MockHttpServletRequest req = request(tokenOf(7L, SystemRole.USER));

        assertThat(run(req)).isNull();
        assertThat(req.getAttribute(JwtAuthenticationFilter.AUTH_ERROR_ATTR)).isEqualTo(ErrorCode.UNAUTHORIZED);
    }

    @Test
    @DisplayName("User không còn tồn tại → không xác thực, đánh dấu UNAUTHORIZED")
    void missingUserRejected() throws Exception {
        when(states.find(8L)).thenReturn(Optional.empty());
        MockHttpServletRequest req = request(tokenOf(8L, SystemRole.USER));

        assertThat(run(req)).isNull();
        assertThat(req.getAttribute(JwtAuthenticationFilter.AUTH_ERROR_ATTR)).isEqualTo(ErrorCode.UNAUTHORIZED);
    }

    @Test
    @DisplayName("SUPER_ADMIN bị hạ xuống USER: token cũ (sr=SUPER_ADMIN) → authority và principal theo DB")
    void demotedSuperAdminGetsRoleFromDb() throws Exception {
        when(states.find(1L)).thenReturn(Optional.of(new UserState(UserStatus.ACTIVE, SystemRole.USER)));

        Authentication auth = run(request(tokenOf(1L, SystemRole.SUPER_ADMIN)));

        assertThat(auth.getAuthorities()).extracting(Object::toString).containsExactly("ROLE_USER");
        AuthUser principal = (AuthUser) auth.getPrincipal();
        assertThat(principal.isSuperAdmin()).isFalse();
        assertThat(principal.sessionId()).isEqualTo(5L);
    }

    @Test
    @DisplayName("USER được nâng lên SUPER_ADMIN: có hiệu lực ngay với token cũ")
    void promotedUserGetsSuperAdmin() throws Exception {
        when(states.find(3L)).thenReturn(Optional.of(new UserState(UserStatus.ACTIVE, SystemRole.SUPER_ADMIN)));

        Authentication auth = run(request(tokenOf(3L, SystemRole.USER)));

        assertThat(auth.getAuthorities()).extracting(Object::toString).containsExactly("ROLE_SUPER_ADMIN");
        assertThat(((AuthUser) auth.getPrincipal()).isSuperAdmin()).isTrue();
    }

    @Test
    @DisplayName("DB lỗi khi tra trạng thái → giữ claim trong token, request không hỏng")
    void dbFailureFallsBackToClaims() throws Exception {
        when(states.find(2L)).thenThrow(new DataAccessResourceFailureException("Connection refused"));
        MockHttpServletRequest req = request(tokenOf(2L, SystemRole.SUPER_ADMIN));

        Authentication auth = run(req);

        assertThat(auth.getAuthorities()).extracting(Object::toString).containsExactly("ROLE_SUPER_ADMIN");
        assertThat(req.getAttribute(JwtAuthenticationFilter.AUTH_ERROR_ATTR)).isNull();
    }
}
