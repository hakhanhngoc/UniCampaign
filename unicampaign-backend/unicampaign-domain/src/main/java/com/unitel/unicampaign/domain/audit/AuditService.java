package com.unitel.unicampaign.domain.audit;

import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.Texts;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
@RequiredArgsConstructor
public class AuditService {

    /**
     * Không lọc theo thời gian → dùng mốc rất xa thay cho null (xem {@link AuditLogRepository#search}):
     * PostgreSQL không suy được kiểu của tham số thời gian null trong {@code ? IS NULL}.
     */
    static final Instant NO_LOWER_BOUND = Instant.EPOCH;
    static final Instant NO_UPPER_BOUND = Instant.parse("9999-12-31T00:00:00Z");

    private final AuditLogRepository repo;

    /** actor tìm "chứa" (không phân biệt hoa thường); actionType/entityType/status so khớp chính xác. */
    @Transactional(readOnly = true)
    public Page<AuditLog> search(AuditFilter f, Pageable pageable) {
        return repo.search(Texts.likePattern(f.actor()),
                Texts.trimToNull(f.actionType()),
                Texts.trimToNull(f.entityType()),
                f.workspaceId(),
                f.status(),
                f.from() == null ? NO_LOWER_BOUND : f.from(),
                f.to() == null ? NO_UPPER_BOUND : f.to(),
                pageable);
    }

    @Transactional(readOnly = true)
    public AuditLog get(Long id) {
        return repo.findById(id).orElseThrow(() -> new UniCampaignException(ErrorCode.NOT_FOUND,
                "Không tìm thấy dòng nhật ký #" + id));
    }
}
