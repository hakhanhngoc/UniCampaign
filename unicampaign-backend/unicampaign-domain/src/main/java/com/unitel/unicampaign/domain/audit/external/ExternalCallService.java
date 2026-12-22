package com.unitel.unicampaign.domain.audit.external;

import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.Texts;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Đọc nhật ký gọi hệ thống ngoài. Việc chặn theo chế độ PROD / DEV và quyền xem nằm ở controller. */
@Service
@RequiredArgsConstructor
public class ExternalCallService {

    static final Instant NO_LOWER_BOUND = Instant.EPOCH;
    static final Instant NO_UPPER_BOUND = Instant.parse("9999-12-31T00:00:00Z");
    private static final char LIKE_ESCAPE = '!';

    private final ExternalCallRepository repo;

    @Transactional(readOnly = true)
    public List<ExternalCall> byRequestId(String requestId) {
        return requestId == null || requestId.isBlank() ? List.of()
                : repo.findByRequestIdOrderByStartedAtAscIdAsc(requestId);
    }

    /** requestId → số lần gọi ngoài; requestId không có lần gọi nào thì không có trong map. */
    @Transactional(readOnly = true)
    public Map<String, Long> countByRequestIds(Collection<String> requestIds) {
        Map<String, Long> out = new HashMap<>();
        List<String> ids = requestIds.stream().filter(s -> s != null && !s.isBlank()).distinct().toList();
        if (ids.isEmpty()) {
            return out;
        }
        for (Object[] row : repo.countByRequestIds(ids)) {
            out.put((String) row[0], ((Number) row[1]).longValue());
        }
        return out;
    }

    @Transactional(readOnly = true)
    public Page<ExternalCallSummary> search(ExternalCallFilter f, Pageable pageable) {
        return repo.search(f.system(), f.source(), f.failed(), containsPattern(f.text()),
                f.from() == null ? NO_LOWER_BOUND : f.from(),
                f.to() == null ? NO_UPPER_BOUND : f.to(),
                pageable);
    }

    @Transactional(readOnly = true)
    public ExternalCall get(Long id) {
        return repo.findById(id).orElseThrow(() -> new UniCampaignException(ErrorCode.NOT_FOUND,
                "Không tìm thấy lần gọi hệ thống ngoài #" + id));
    }

    /** Mẫu LIKE "chứa", giữ nguyên hoa thường (nội dung nguyên văn: số thuê bao, mã giao dịch…). */
    static String containsPattern(String q) {
        String t = Texts.trimToNull(q);
        if (t == null) {
            return null;
        }
        StringBuilder sb = new StringBuilder("%");
        for (char c : t.toCharArray()) {
            if (c == LIKE_ESCAPE || c == '%' || c == '_') {
                sb.append(LIKE_ESCAPE);
            }
            sb.append(c);
        }
        return sb.append('%').toString();
    }
}
