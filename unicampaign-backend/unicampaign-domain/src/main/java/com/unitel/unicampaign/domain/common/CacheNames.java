package com.unitel.unicampaign.domain.common;

/**
 * Tên cache Caffeine — đặt ở domain để service dùng trong @Cacheable/@CacheEvict
 * mà không phụ thuộc ngược sang unicampaign-infra (CacheConfig đăng ký các tên này).
 */
public final class CacheNames {

    /** role (OWNER/ADMIN/MEMBER) → danh sách permission code. Evict khi SUPER_ADMIN sửa ma trận. */
    public static final String ROLE_PERMISSIONS = "auth.role-permissions";

    /**
     * userId → trạng thái + system role hiện hành (JwtAuthenticationFilter tra mỗi request). TTL 60 giây;
     * evict khi SUPER_ADMIN đổi trạng thái / system role ({@code UserService}).
     */
    public static final String USER_STATE = "auth.user-state";

    private CacheNames() {
    }
}
