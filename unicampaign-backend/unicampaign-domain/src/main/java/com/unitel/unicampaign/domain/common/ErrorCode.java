package com.unitel.unicampaign.domain.common;

/**
 * Mã lỗi nghiệp vụ = giá trị {@code statusCode} trong envelope lỗi (xem docs/API_CONTRACT_V1.md §1).
 * Mỗi mã gắn sẵn HTTP status. Thông báo i18n tra theo key {@code error.<MÃ>} trong messages_*.properties.
 *
 * <p>Domain không phụ thuộc spring-web nên giữ status dạng int; GlobalExceptionHandler map sang HTTP.
 */
public enum ErrorCode {

    // ===== Chuẩn (contract §1) =====
    UNAUTHORIZED(401),
    TOKEN_EXPIRED(401),
    FORBIDDEN(403),
    NOT_FOUND(404),
    VALIDATION_ERROR(400),
    INVALID_PARAM(400),
    BAD_REQUEST_BODY(400),
    CONFLICT(409),
    INTERNAL_ERROR(500),

    // ===== Bổ sung (không có trong contract v1 — xem báo cáo deviation) =====
    METHOD_NOT_ALLOWED(405),
    DB_UNAVAILABLE(503),
    USER_LOCKED(403),
    VSA_UNAVAILABLE(503),
    EXPORT_TOO_LARGE(400),
    /** QA DEV-010: người tạo chiến dịch không tự duyệt / từ chối chiến dịch của mình (trừ SUPER_ADMIN). */
    SELF_APPROVAL_FORBIDDEN(403),

    // ===== Workspace / thành viên (contract §1, §4, §5) =====
    WORKSPACE_REQUIRED(400),
    WORKSPACE_CODE_DUPLICATE(409),
    /** SRS BR-13.2 / BR-18.2: tên workspace trùng (không phân biệt hoa thường, sau khi chuẩn hoá khoảng trắng). */
    WORKSPACE_NAME_DUPLICATE(409),
    USER_NOT_FOUND(404),
    MEMBER_DUPLICATE(409),
    OWNER_ONLY(403),
    CANNOT_CHANGE_SELF(400),
    CANNOT_REMOVE_OWNER(400),
    CANNOT_REMOVE_SELF(400),
    /** Tài khoản đang bị khoá — không thêm vào workspace / không gán làm OWNER. */
    MEMBER_USER_LOCKED(409),
    /** Email / SĐT khớp nhiều tài khoản — phải nhập username để chọn đúng người. */
    MEMBER_IDENTIFIER_AMBIGUOUS(409),
    /** Không hạ vai trò OWNER cuối cùng (đang ACTIVE) của workspace. */
    LAST_OWNER(409),

    // ===== Auth / user (contract §3, §6) =====
    USERNAME_DUPLICATE(409),
    CANNOT_LOCK_SELF(400),
    WRONG_PASSWORD(400),
    VSA_DISABLED(400),
    VSA_USER_NOT_PROVISIONED(403),

    // ===== Bảng giá (contract §7) =====
    PRICE_QUOTE_NOT_DRAFT(409),

    // ===== Đợt 2: cài đặt gửi tin, tệp khách hàng, chiến dịch =====
    SENDER_CODE_DUPLICATE(409),
    /** Còn chiến dịch chưa kết thúc dùng đầu số — tắt đầu số thay vì xoá. */
    SENDER_IN_USE(409),
    /** SRS BR-06.17: số đã có trong whitelist bắn thử. */
    TEST_WHITELIST_DUPLICATE(409),
    /** SRS BR-06.18: số đã có trong danh sách không gửi với cùng loại (V36). */
    CONTACT_BLOCK_DUPLICATE(409),
    /** SRS BR-06.17: bắn thử tới số sai định dạng hoặc ngoài whitelist đang bật — không gửi số nào. */
    TEST_ISDN_NOT_ALLOWED(400),
    /** Mã hoặc tên danh mục Mục tiêu chuẩn đã có (key {@code .code} / {@code .name}). */
    GOAL_CATEGORY_DUPLICATE(409),
    SEGMENT_NAME_DUPLICATE(409),
    SEGMENT_NOT_READY(409),
    SEGMENT_FILE_INVALID(400),
    /** SRS BR-10.3: còn chiến dịch chưa kết thúc dùng tệp — chưa lưu trữ được. */
    SEGMENT_IN_USE(409),
    GROUP_NAME_DUPLICATE(409),
    CAMPAIGN_LOCKED(409),
    INVALID_TRANSITION(409),
    /** QA DEV-004: tên chiến dịch trùng (không phân biệt hoa thường) trong cùng workspace. */
    CAMPAIGN_NAME_DUPLICATE(409),
    /** Nhóm còn chuỗi kế thừa chưa kết thúc — không xoá được (đặc tả nhóm 3.5, P-07). */
    GROUP_HAS_ACTIVE_CHAIN(409),
    /** Thao tác vi phạm khoá chuỗi kế thừa (key {@code .rootOnly}, {@code .approved}, {@code .hasChildren}…, mục 11.4). */
    CHAIN_LOCKED(409),
    /** Lưu thay đổi làm chiến dịch kế thừa phía sau không còn hợp lệ — cần xác nhận "Vẫn lưu" (P-09). */
    CHAIN_AFFECTED(409),
    /** Gửi duyệt chuỗi khi còn chiến dịch thiếu dữ liệu / Cần sửa (MSG-25). */
    CHAIN_INVALID(400),
    /** Gói duyệt chuỗi đã đổi so với bản người duyệt đang xem (mục 11.2). */
    CHAIN_CHANGED(409),

    // ===== Đồng bộ dữ liệu (chuyển từ BOC, contract §12) =====
    /** Tên CSDL nguồn / tiến trình trùng (không phân biệt hoa thường). */
    SYNC_NAME_DUPLICATE(409),
    /** Dùng / sửa / chạy CSDL nguồn hoặc tiến trình đã lưu trữ; lưu trữ lại hoặc khôi phục sai trạng thái. */
    SYNC_ARCHIVED(409),
    /** Tiến trình đang có lần chạy RUNNING. */
    SYNC_ALREADY_RUNNING(409),
    /** Không kết nối / đăng nhập / đọc được CSDL nguồn (xem trước SQL, tạo bảng đích). */
    SYNC_SOURCE_ERROR(400),
    /** Bảng đích sai tên, là bảng hệ thống, thiếu cột, đã tồn tại / chưa tồn tại… */
    SYNC_TARGET_INVALID(400),
    /** Phụ thuộc tự trỏ, trùng hoặc tạo vòng lặp. */
    SYNC_DEPENDENCY_INVALID(409),
    /** Chạy lại lần chạy không thuộc tiến trình hoặc không ở trạng thái FAILED / BLOCKED. */
    SYNC_RETRY_INVALID(409),

    // ===== Nguồn tệp khách hàng BCCS3 Audience API (V29) =====
    /** Chưa cấu hình kết nối BCCS3 Audience hoặc nguồn đang tắt (key {@code .disabled}). */
    BCCS3_NOT_CONFIGURED(400),
    /** API key sai (key {@code .unauthorized}), không giải mã được API key ({@code .decrypt}), mất kết nối / service lỗi. */
    BCCS3_UNAVAILABLE(503),

    // ===== USSD Push API (V38) =====
    /** Chưa cấu hình kết nối USSD Push hoặc kết nối đang tắt (key {@code .disabled}). */
    USSD_NOT_CONFIGURED(400),
    /** USSD từ chối request (4xx): tham số sai, kịch bản đang tắt… — kèm mã + message của USSD. */
    USSD_REJECTED(400),
    /** Sai tài khoản ({@code .unauthorized}), IP / quyền bị chặn ({@code .forbidden}), không giải mã được mật khẩu
     *  ({@code .decrypt}), mất kết nối / USSD lỗi. */
    USSD_UNAVAILABLE(503);

    private final int httpStatus;

    ErrorCode(int httpStatus) {
        this.httpStatus = httpStatus;
    }

    public int httpStatus() {
        return httpStatus;
    }

    /** Key mặc định trong messages_*.properties. */
    public String messageKey() {
        return "error." + name();
    }
}
