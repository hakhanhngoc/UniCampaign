package com.unitel.unicampaign.domain.common;

/**
 * Tên cache Caffeine — đặt ở domain để service dùng trong @Cacheable/@CacheEvict
 * mà không phụ thuộc ngược sang unicampaign-infra (CacheConfig đăng ký các tên này).
 */
public final class CacheNames {

    /** role (OWNER/ADMIN/MEMBER) → danh sách permission code. Evict khi SUPER_ADMIN sửa ma trận. */
    public static final String ROLE_PERMISSIONS = "auth.role-permissions";

    private CacheNames() {
    }
}
