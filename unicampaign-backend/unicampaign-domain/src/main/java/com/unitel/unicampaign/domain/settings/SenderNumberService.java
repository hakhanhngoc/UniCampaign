package com.unitel.unicampaign.domain.settings;

import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.Texts;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/** Danh mục đầu số gửi tin. Đọc: mọi user đăng nhập; ghi: SUPER_ADMIN (chặn ở controller). Không xoá — tắt bằng enabled. */
@Service
@RequiredArgsConstructor
@Slf4j
public class SenderNumberService {

    private final SenderNumberRepository repo;

    @Transactional(readOnly = true)
    public List<SenderNumber> list() {
        return repo.findAllByOrderByIdAsc();
    }

    @Transactional
    public SenderNumber create(String code, SenderKind kind, String description, boolean enabled, String actor) {
        String c = normalize(code);
        if (repo.existsByCodeIgnoreCase(c)) {
            throw duplicate(c);
        }
        SenderNumber s = new SenderNumber();
        s.setCode(c);
        s.setKind(kind);
        s.setDescription(Texts.trimToNull(description));
        s.setEnabled(enabled);
        s.setCreatedAt(Instant.now());
        s.setCreatedBy(actor);
        SenderNumber saved = repo.save(s);
        log.info("[SENDER] {} thêm đầu số {} ({})", actor, c, kind);
        return saved;
    }

    /** Cập nhật từng phần: tham số null = giữ nguyên (FE gửi cả object hoặc chỉ {enabled}). */
    @Transactional
    public SenderNumber update(long id, String code, SenderKind kind, String description, Boolean enabled, String actor) {
        SenderNumber s = repo.findById(id).orElseThrow(() -> UniCampaignException.notFound("error.notFound.senderNumber",
                "Không tìm thấy đầu số id=" + id, id));
        if (code != null) {
            String c = normalize(code);
            if (repo.existsByCodeIgnoreCaseAndIdNot(c, id)) {
                throw duplicate(c);
            }
            s.setCode(c);
        }
        if (kind != null) {
            s.setKind(kind);
        }
        if (description != null) {
            s.setDescription(Texts.trimToNull(description));
        }
        if (enabled != null) {
            s.setEnabled(enabled);
        }
        s.setUpdatedAt(Instant.now());
        s.setUpdatedBy(actor);
        return s;
    }

    /** Brandname/đầu số không phân biệt hoa thường → lưu chữ hoa, bỏ khoảng trắng hai đầu. */
    static String normalize(String code) {
        return code.trim().toUpperCase(java.util.Locale.ROOT);
    }

    private static UniCampaignException duplicate(String code) {
        return new UniCampaignException(ErrorCode.SENDER_CODE_DUPLICATE, "Đầu số '" + code + "' đã tồn tại", code);
    }
}
