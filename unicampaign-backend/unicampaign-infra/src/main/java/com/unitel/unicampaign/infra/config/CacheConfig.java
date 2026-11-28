package com.unitel.unicampaign.infra.config;

import com.github.benmanes.caffeine.cache.Caffeine;
import com.unitel.unicampaign.domain.common.CacheNames;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.cache.transaction.TransactionAwareCacheManagerProxy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Caffeine cache (style BOC): mặc định TTL 5 phút, tối đa 2000 entry/cache. Tên cache khai báo ở
 * {@link CacheNames} (domain) để service dùng trực tiếp.
 *
 * <table>
 *   <tr><th>Cache</th><th>Nội dung</th><th>Evict</th></tr>
 *   <tr><td>{@value CacheNames#ROLE_PERMISSIONS}</td><td>role → permission codes</td>
 *       <td>PUT /admin/roles/{code}/permissions</td></tr>
 *   <tr><td>{@value CacheNames#USER_STATE}</td><td>userId → trạng thái + system role (TTL 60 giây — trần độ trễ
 *       khi chạy nhiều instance)</td><td>PUT /admin/users/{id}, PATCH /admin/users/{id}/status</td></tr>
 * </table>
 *
 * <p>Bọc {@link TransactionAwareCacheManagerProxy}: put/evict chạy SAU khi transaction commit — tránh request
 * đồng thời nạp lại giá trị cũ vào cache trong khoảng giữa evict và commit (khoá tài khoản phải có hiệu lực từ
 * request kế tiếp).
 */
@Configuration
@EnableCaching
public class CacheConfig {

    static final long USER_STATE_TTL_SECONDS = 60;

    @Bean
    public CacheManager cacheManager() {
        CaffeineCacheManager mgr = new CaffeineCacheManager();
        mgr.setCacheNames(List.of(CacheNames.ROLE_PERMISSIONS));
        mgr.setCaffeine(Caffeine.newBuilder()
                .expireAfterWrite(5, TimeUnit.MINUTES)
                .maximumSize(2000)
                .recordStats());
        mgr.registerCustomCache(CacheNames.USER_STATE, Caffeine.newBuilder()
                .expireAfterWrite(USER_STATE_TTL_SECONDS, TimeUnit.SECONDS)
                .maximumSize(10_000)
                .recordStats()
                .build());
        return new TransactionAwareCacheManagerProxy(mgr);
    }
}
