package com.unitel.unicampaign.web.security;

import com.unitel.unicampaign.domain.auth.AuthUser;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.user.UserStateService;
import com.unitel.unicampaign.domain.user.UserStateService.UserState;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.lang.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * Đọc {@code Authorization: Bearer <jwt>} → principal {@link AuthUser}, authority {@code ROLE_<systemRole>}.
 * Token hết hạn → đánh dấu request {@link #AUTH_ERROR_ATTR}=TOKEN_EXPIRED để EnvelopeAuthHandler trả
 * 401 TOKEN_EXPIRED (FE sẽ gọi /auth/refresh); token sai → 401 UNAUTHORIZED. Endpoint permitAll vẫn đi qua
 * bình thường dù token hỏng.
 *
 * <p>QA DEV-002: token chỉ chứng minh danh tính. Trạng thái + system role lấy theo DB qua {@link UserStateService}
 * (cache 60 giây, evict khi đổi): user bị khoá / không còn tồn tại → 401 UNAUTHORIZED; system role đã đổi → dùng
 * role mới. DB lỗi → giữ claim trong token (log warn) để BE vẫn sống khi DB chết; endpoint cần DB tự trả 503.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    public static final String AUTH_ERROR_ATTR = "unicampaign.auth.error";
    private static final String BEARER_PREFIX = "Bearer ";
    private static final String MDC_USER_ID = "userId";

    private final JwtUtil jwtUtil;
    private final UserStateService userStates;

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
        Optional<UserState> state;
        try {
            state = userStates.find(fromToken.id());
        } catch (RuntimeException e) {
            log.warn("[AUTH] Không đọc được trạng thái user id={} — tạm dùng claim trong token: {}",
                    fromToken.id(), e.getMessage());
            return fromToken;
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
}
