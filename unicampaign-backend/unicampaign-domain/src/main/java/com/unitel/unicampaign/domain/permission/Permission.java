package com.unitel.unicampaign.domain.permission;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * Danh mục permission (contract §2). Danh mục cố định trong code; ma trận role → permission
 * lưu ở LADS_ROLE_PERMISSION (SUPER_ADMIN sửa được). Mô tả i18n: key {@code permission.<CODE>}.
 * Thứ tự enum = thứ tự hiển thị.
 *
 * <p>QA DEV-003 (PO 28/11/2026, V6): tách {@link #MEMBER_ADD} (thêm thành viên — SRS 3.4.2) khỏi
 * {@link #MEMBER_MANAGE} (nay chỉ còn đổi vai trò / gỡ thành viên — SRS 3.4.3, 3.4.4). Không đổi tên mã cũ.
 *
 * <p>SRS UniCampaign UC-20, BR-20.3 (V14): 16 quyền. Tách {@link #SEGMENT_VIEW} khỏi CAMPAIGN_VIEW,
 * {@link #CAMPAIGN_CANCEL} khỏi CAMPAIGN_UPDATE, {@link #AUDIT_VIEW} khỏi REPORT_VIEW.
 */
public enum Permission {
    WORKSPACE_VIEW(PermissionGroup.WORKSPACE, "Xem thông tin workspace"),
    WORKSPACE_UPDATE(PermissionGroup.WORKSPACE, "Cập nhật thông tin workspace"),
    MEMBER_ADD(PermissionGroup.MEMBER, "Thêm thành viên"),
    MEMBER_MANAGE(PermissionGroup.MEMBER, "Đổi vai trò / gỡ thành viên"),
    CAMPAIGN_VIEW(PermissionGroup.CAMPAIGN, "Xem chiến dịch"),
    CAMPAIGN_CREATE(PermissionGroup.CAMPAIGN, "Tạo chiến dịch"),
    CAMPAIGN_UPDATE(PermissionGroup.CAMPAIGN, "Sửa chiến dịch"),
    CAMPAIGN_SUBMIT(PermissionGroup.CAMPAIGN, "Gửi duyệt chiến dịch"),
    CAMPAIGN_APPROVE(PermissionGroup.CAMPAIGN, "Phê duyệt chiến dịch"),
    CAMPAIGN_CANCEL(PermissionGroup.CAMPAIGN, "Huỷ chiến dịch"),
    CAMPAIGN_DELETE(PermissionGroup.CAMPAIGN, "Xoá chiến dịch"),
    SEGMENT_VIEW(PermissionGroup.SEGMENT, "Xem tệp khách hàng"),
    SEGMENT_MANAGE(PermissionGroup.SEGMENT, "Quản lý tập khách hàng (segment)"),
    SECRET_KEY_MANAGE(PermissionGroup.SECRET_KEY, "Quản lý secret key"),
    REPORT_VIEW(PermissionGroup.REPORT, "Xem báo cáo"),
    AUDIT_VIEW(PermissionGroup.REPORT, "Xem nhật ký");

    private final PermissionGroup group;
    private final String defaultDescription;

    Permission(PermissionGroup group, String defaultDescription) {
        this.group = group;
        this.defaultDescription = defaultDescription;
    }

    public PermissionGroup group() {
        return group;
    }

    public String defaultDescription() {
        return defaultDescription;
    }

    public String messageKey() {
        return "permission." + name();
    }

    public static Optional<Permission> fromCode(String code) {
        if (code == null) {
            return Optional.empty();
        }
        return Arrays.stream(values()).filter(p -> p.name().equals(code)).findFirst();
    }

    public static List<String> allCodes() {
        return Arrays.stream(values()).map(Enum::name).toList();
    }
}
