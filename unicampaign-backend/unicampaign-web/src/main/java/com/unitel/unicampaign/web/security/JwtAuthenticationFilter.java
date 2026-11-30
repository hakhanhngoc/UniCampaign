package com.unitel.unicampaign.web.security;

import com.unitel.unicampaign.domain.auth.AuthUser;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.user.UserStateService;
import com.unitel.unicampaign.domain.user.UserStateService.UserState;
import com.unitel.unicampaign.web.advice.GlobalExceptionHandler;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.lang.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;

/**
 * Đọc {@code Authorization: Bearer <jwt>} → principal {@link AuthUser}, authority {@code ROLE_<systemRole>}.
 * Token hết hạn → đánh dấu request {@link #AUTH_ERROR_ATTR}=TOKEN_EXPIRED để EnvelopeAuthHandler trả
 * 401 TOKEN_EXPIRED (FE sẽ gọi /auth/refresh); token sai → 401 UNAUTHORIZED. Endpoint permitAll vẫn đi qua
 * bình thường dù token hỏng.
 *
 * <p>QA DEV-002: token chỉ chứng minh danh tính. Trạng thái + system role lấy theo DB qua {@link UserStateService}
 * (cache 60 giây, evict khi đổi): user bị khoá / không còn tồn tại → 401 UNAUTHORIZED; system role đã đổi → dùng
 * role mới. DB lỗi → giữ claim trong token (log warn) để BE vẫn sống khi DB chết; endpoint cần DB tự trả 503.
 *
 * <p>QA R2 (vòng 2): ngắt mạch khi DB không tới được. Lần tra đầu tiên lỗi kết nối mở một cửa sổ
 * {@link #DB_DOWN_WINDOW}; trong cửa sổ, filter dùng thẳng claim, không chờ timeout Hikari (~5 giây) ở mỗi request,
 * và chỉ log warn một lần. Hết cửa sổ, đúng một request thử lại DB (các request đồng thời vẫn dùng claim): DB lên →
 * đóng mạch, tra bình thường; vẫn chết → mở cửa sổ mới. Lỗi không phải kết nối (bug, dữ liệu) chỉ rơi về claim cho
 * request đó, không mở mạch.
 */
@Component
@Slf4j
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    public static final String AUTH_ERROR_ATTR = "unicampaign.auth.error";
    /** Thời gian bỏ qua tra trạng thái user sau một lần DB không tới được (QA R2: ≤ 10 giây). */
    static final Duration DB_DOWN_WINDOW = Duration.ofSeconds(10);
    private static final String BEARER_PREFIX = "Bearer ";
    private static final String MDC_USER_ID = "userId";

    private final JwtUtil jwtUtil;
    private final UserStateService userStates;
    private final LongSupplier nanoClock;

    /** Mạch mở = DB vừa không tới được; {@link #retryAt} (nanoTime) chỉ có nghĩa khi mạch mở. */
    private volatile boolean dbDown;
    private volatile long retryAt;
    /** Hết cửa sổ: chỉ request thắng CAS mới thử lại DB. */
    private final AtomicBoolean probing = new AtomicBoolean();

    @Autowired
    public JwtAuthenticationFilter(JwtUtil jwtUtil, UserStateService userStates) {
        this(jwtUtil, userStates, System::nanoTime);
    }

    JwtAuthenticationFilter(JwtUtil jwtUtil, UserStateService userStates, LongSupplier nanoClock) {
        this.jwtUtil = jwtUtil;
        this.userStates = userStates;
        this.nanoClock = nanoClock;
    }

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest request,
                                    @NonNull HttpServletResponse response,
                                    @NonNull FilterChain filterChain) throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        boolean userIdSet = false;
        if (header != null && header.startsWith(BEARER_PREFIX)) {
            String token = header.substring(BEARER_PREFIX.length()).trim();
            try {
                AuthUser user = withCurrentState(jwtUtil.parse(token));
                if (user == null) {
                    request.setAttribute(AUTH_ERROR_ATTR, ErrorCode.UNAUTHORIZED);
                    SecurityContextHolder.clearContext();
                } else {
                    MDC.put(MDC_USER_ID, String.valueOf(user.id()));
                    userIdSet = true;
                    var auth = new UsernamePasswordAuthenticationToken(user, null,
                            List.of(new SimpleGrantedAuthority("ROLE_" + user.systemRole().name())));
                    SecurityContextHolder.getContext().setAuthentication(auth);
                }
            } catch (ExpiredJwtException e) {
                request.setAttribute(AUTH_ERROR_ATTR, ErrorCode.TOKEN_EXPIRED);
                SecurityContextHolder.clearContext();
            } catch (JwtException | IllegalArgumentException e) {
                log.debug("JWT parse failed: {}", e.getMessage());
                request.setAttribute(AUTH_ERROR_ATTR, ErrorCode.UNAUTHORIZED);
                SecurityContextHolder.clearContext();
            }
        }
        try {
            filterChain.doFilter(request, response);
        } finally {
            if (userIdSet) {
                MDC.remove(MDC_USER_ID);
            }
        }
    }

    /**
     * Principal theo trạng thái hiện hành; {@code null} = từ chối (user LOCKED hoặc không còn tồn tại).
     * Không đọc được DB → trả nguyên principal dựng từ claim.
     */
    AuthUser withCurrentState(AuthUser fromToken) {
        boolean probe = false;
        if (dbDown) {
            if (nanoClock.getAsLong() - retryAt < 0 || !probing.compareAndSet(false, true)) {
                return fromToken;
            }
            probe = true;
        }
        Optional<UserState> state;
        try {
            state = userStates.find(fromToken.id());
            if (probe) {
                dbDown = false;
                log.info("[AUTH] DB tới được trở lại — tra trạng thái user bình thường");
            }
        } catch (RuntimeException e) {
            if (isDbUnreachable(e)) {
                retryAt = nanoClock.getAsLong() + DB_DOWN_WINDOW.toNanos();
                dbDown = true;
                log.warn("[AUTH] DB không tới được — dùng claim trong token, bỏ qua tra trạng thái user {} giây: {}",
                        DB_DOWN_WINDOW.toSeconds(), e.getMessage());
            } else {
                log.warn("[AUTH] Không đọc được trạng thái user id={} — tạm dùng claim trong token: {}",
                        fromToken.id(), e.getMessage());
            }
            return fromToken;
        } finally {
            if (probe) {
                probing.set(false);
            }
        }
        if (state == null || state.isEmpty() || !state.get().isActive()) {
            log.debug("[AUTH] Từ chối token của user id={} (không tồn tại hoặc đã khoá)", fromToken.id());
            return null;
        }
        if (state.get().systemRole() == fromToken.systemRole()) {
            return fromToken;
        }
        return new AuthUser(fromToken.id(), fromToken.username(), state.get().systemRole(), fromToken.sessionId());
    }

    /** Cùng bảng mã với 503 DB_UNAVAILABLE, cộng nhóm "resource failure" của Spring (CannotGetJdbcConnection…). */
    static boolean isDbUnreachable(Throwable e) {
        if (GlobalExceptionHandler.isDbConnectionFailure(e)) {
            return true;
        }
        for (Throwable t = e; t != null && t.getCause() != t; t = t.getCause()) {
            if (t instanceof DataAccessResourceFailureException) {
                return true;
            }
        }
        return false;
    }
}
