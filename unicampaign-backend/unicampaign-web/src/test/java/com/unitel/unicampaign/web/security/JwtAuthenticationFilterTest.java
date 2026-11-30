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
import org.hibernate.exception.JDBCConnectionException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.CannotCreateTransactionException;

import java.sql.SQLTransientConnectionException;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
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

    // ───── QA R2: ngắt mạch khi DB không tới được ─────

    final AtomicLong now = new AtomicLong(1_000_000_000L);
    final JwtAuthenticationFilter breaker = new JwtAuthenticationFilter(jwt, states, now::get);

    /** Lỗi thật khi Hikari hết thời gian chờ kết nối (Spring → Hibernate → Hikari). */
    private static RuntimeException hikariTimeout() {
        return new CannotCreateTransactionException("Could not open JPA EntityManager for transaction",
                new JDBCConnectionException("Unable to acquire JDBC Connection",
                        new SQLTransientConnectionException("unicampaign-hikari - Connection is not available, "
                                + "request timed out after 5001ms")));
    }

    private AuthUser claims(long id) {
        return new AuthUser(id, "user" + id, SystemRole.USER, 5L);
    }

    private void advance(Duration d) {
        now.addAndGet(d.toNanos());
    }

    @Test
    @DisplayName("R2: DB chết — chỉ request đầu trong cửa sổ tra DB, các request sau dùng claim ngay")
    void dbDownSkipsLookupsInsideWindow() {
        when(states.find(anyLong())).thenThrow(hikariTimeout());

        assertThat(breaker.withCurrentState(claims(2L))).isEqualTo(claims(2L));
        advance(Duration.ofSeconds(3));
        assertThat(breaker.withCurrentState(claims(3L))).isEqualTo(claims(3L));
        advance(Duration.ofSeconds(6));
        assertThat(breaker.withCurrentState(claims(4L))).isEqualTo(claims(4L));

        verify(states, times(1)).find(anyLong());
    }

    @Test
    @DisplayName("R2: hết cửa sổ, DB lên lại → request kế tiếp tra DB (user đã khoá bị từ chối), mạch đóng")
    void windowExpiresAndDbBackClosesBreaker() {
        when(states.find(7L)).thenThrow(hikariTimeout())
                .thenReturn(Optional.of(new UserState(UserStatus.LOCKED, SystemRole.USER)));

        breaker.withCurrentState(claims(7L));
        advance(JwtAuthenticationFilter.DB_DOWN_WINDOW);

        assertThat(breaker.withCurrentState(claims(7L))).isNull();
        assertThat(breaker.withCurrentState(claims(7L))).isNull();
        verify(states, times(3)).find(7L);
    }

    @Test
    @DisplayName("R2: hết cửa sổ mà DB vẫn chết → mở cửa sổ mới, lại bỏ qua tra cứu")
    void stillDownReopensWindow() {
        when(states.find(anyLong())).thenThrow(hikariTimeout());

        breaker.withCurrentState(claims(2L));
        advance(JwtAuthenticationFilter.DB_DOWN_WINDOW.plusSeconds(1));
        breaker.withCurrentState(claims(2L));
        advance(Duration.ofSeconds(9));
        breaker.withCurrentState(claims(2L));

        verify(states, times(2)).find(anyLong());
    }

    @Test
    @DisplayName("R2: lỗi không phải kết nối DB → request đó dùng claim nhưng không mở mạch")
    void nonConnectionErrorDoesNotOpenBreaker() {
        when(states.find(anyLong())).thenThrow(new IllegalStateException("lỗi dữ liệu"))
                .thenReturn(Optional.of(new UserState(UserStatus.ACTIVE, SystemRole.USER)));

        assertThat(breaker.withCurrentState(claims(2L))).isEqualTo(claims(2L));
        assertThat(breaker.withCurrentState(claims(2L))).isEqualTo(claims(2L));
        verify(states, times(2)).find(anyLong());
    }

    @Test
    @DisplayName("R2: đang có một request thử lại DB → request đồng thời dùng claim, không chờ kết nối")
    void onlyOneProbeAtATime() throws Exception {
        CountDownLatch probeStarted = new CountDownLatch(1);
        CountDownLatch releaseProbe = new CountDownLatch(1);
        when(states.find(anyLong())).thenThrow(hikariTimeout()).thenAnswer(inv -> {
            probeStarted.countDown();
            releaseProbe.await(5, TimeUnit.SECONDS);
            return Optional.of(new UserState(UserStatus.ACTIVE, SystemRole.USER));
        });
        breaker.withCurrentState(claims(2L));
        advance(JwtAuthenticationFilter.DB_DOWN_WINDOW);

        Thread prober = new Thread(() -> breaker.withCurrentState(claims(2L)));
        prober.start();
        assertThat(probeStarted.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(breaker.withCurrentState(claims(3L))).isEqualTo(claims(3L));
        releaseProbe.countDown();
        prober.join(5000);

        verify(states, times(2)).find(anyLong());
    }

    @Test
    @DisplayName("R2: nhận diện lỗi kết nối — Hikari timeout, CannotGetJdbcConnection; không nhận lỗi khác")
    void classifiesDbUnreachable() {
        assertThat(JwtAuthenticationFilter.isDbUnreachable(hikariTimeout())).isTrue();
        assertThat(JwtAuthenticationFilter.isDbUnreachable(
                new CannotGetJdbcConnectionException("Failed to obtain JDBC Connection"))).isTrue();
        assertThat(JwtAuthenticationFilter.isDbUnreachable(new IllegalStateException("x"))).isFalse();
    }
}
