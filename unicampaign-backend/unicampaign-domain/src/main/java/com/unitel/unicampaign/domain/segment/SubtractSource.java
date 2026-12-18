package com.unitel.unicampaign.domain.segment;

import java.util.List;

/**
 * Nguồn của tệp "Phép trừ tệp (A − B)" (SRS UC-11, BR-11.4): tệp gốc A và các tệp loại trừ B, id + tên lúc tạo. Tên giữ
 * để vẫn hiển thị được khi A / B bị đổi tên hay xoá sau đó — tệp kết quả độc lập, không đổi theo A / B.
 */
public record SubtractSource(long baseId, String baseName, List<Ref> excludes) {

    public record Ref(long id, String name) {
    }

    public List<Long> excludeIds() {
        return excludes == null ? List.of() : excludes.stream().map(Ref::id).toList();
    }
}
