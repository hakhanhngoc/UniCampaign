package com.unitel.unicampaign.domain.user;

import com.unitel.unicampaign.domain.common.CacheNames;
import lombok.RequiredArgsConstructor;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * Trạng thái hiện hành của tài khoản cho từng request (QA DEV-002): access token chỉ chứng minh danh tính,
 * còn {@code status} / {@code systemRole} luôn lấy theo DB (qua cache {@value CacheNames#USER_STATE}, TTL 60 giây,
 * evict khi SUPER_ADMIN khoá / đổi system role — xem {@link UserService}).
 *
 * <p>DB lỗi → exception đi thẳng ra (không cache), để JwtAuthenticationFilter tự quyết định dùng claim trong token.
 */
@Service
@RequiredArgsConstructor
public class UserStateService {

    private final AppUserRepository userRepo;

    public record UserState(UserStatus status, SystemRole systemRole) {
        public boolean isActive() {
            return status == UserStatus.ACTIVE;
        }
    }

    /** Rỗng = user không còn tồn tại. */
    @Cacheable(cacheNames = CacheNames.USER_STATE, key = "#userId")
    public Optional<UserState> find(long userId) {
        return userRepo.findById(userId).map(u -> new UserState(u.getStatus(), u.getSystemRole()));
    }
}
