package com.unitel.unicampaign.domain.contact;

/**
 * Kết quả import file vào danh sách không gửi: totalRows = added + existing + duplicate + invalid.
 *
 * @param existing  số hợp lệ đã có sẵn trong danh sách với cùng loại
 * @param duplicate dòng trùng số với một dòng trước đó trong file
 */
public record BlockImportResult(int totalRows, int added, int existing, int duplicate, int invalid) {
}
