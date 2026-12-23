package com.unitel.unicampaign.domain.settings;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.Channel;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;

/**
 * LADS_SENDER_NUMBER — đầu số / brandname gửi tin cùng cấu hình riêng của nó (V7, chuyển từ LaoAds): kết nối, phạm vi
 * workspace, chính sách gửi. Các trường chính sách NULL = theo chính sách chung.
 * Từ V19 mỗi bản ghi thuộc đúng một kênh ({@link #channel}): SMS (kết nối gateway SMPP / HTTP / SOAP), USSD (chưa có
 * kết nối), WhatsApp (ADA WhatsApp Business API, V28). Mã duy nhất trong một kênh, không phân biệt hoa thường; giữ đúng hoa thường.
 */
@Entity
@Table(name = "LADS_SENDER_NUMBER")
@Getter
@Setter
@NoArgsConstructor
public class SenderNumber {

    /** SMS / USSD: đầu số; WHATSAPP: brand = tài khoản WhatsApp chính thức, chỉ loại BRANDNAME. */
    public static final Set<Channel> SUPPORTED_CHANNELS = EnumSet.of(Channel.SMS, Channel.USSD, Channel.WHATSAPP);

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "lads_sender_number_seq")
    @SequenceGenerator(name = "lads_sender_number_seq", sequenceName = "LADS_SENDER_NUMBER_SEQ", allocationSize = 1)
    @Column(name = "ID")
    private Long id;

    @Column(name = "CODE", nullable = false, length = 32)
    private String code;

    @Enumerated(EnumType.STRING)
    @Column(name = "KIND", nullable = false, length = 16)
    private SenderKind kind;

    @Column(name = "DESCRIPTION", length = 255)
    private String description;

    @Column(name = "ENABLED", nullable = false)
    private boolean enabled = true;

    /** Kênh của bản ghi (V19); cố định sau khi tạo. */
    @Enumerated(EnumType.STRING)
    @Column(name = "CHANNEL", nullable = false, length = 16)
    private Channel channel = Channel.SMS;

    @Column(name = "ALL_WORKSPACES", nullable = false)
    private boolean allWorkspaces = true;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "LADS_SENDER_WORKSPACE", joinColumns = @JoinColumn(name = "SENDER_ID"))
    @Column(name = "WORKSPACE_ID", nullable = false)
    private Set<Long> workspaceIds = new HashSet<>();

    // ───── Kết nối gateway (protocol null = chưa cấu hình) ─────

    @Enumerated(EnumType.STRING)
    @Column(name = "GW_PROTOCOL", length = 8)
    private GatewayProtocol gwProtocol;

    @Column(name = "GW_HOST", length = 255)
    private String gwHost;

    @Column(name = "GW_PORT")
    private Integer gwPort;

    @Column(name = "GW_SYSTEM_TYPE", length = 13)
    private String gwSystemType;

    /** HTTP: URL API; SOAP: URL endpoint web service (…/Service.asmx). */
    @Column(name = "GW_URL", length = 1000)
    private String gwUrl;

    /** SOAP sendMT: ServiceId gateway cấp (V9). */
    @Column(name = "GW_SERVICE_ID", length = 64)
    private String gwServiceId;

    /** SOAP sendMT: SessionId gửi kèm, chuỗi chữ số (V10, mặc định "0"). */
    @Column(name = "GW_SESSION_ID", length = 20)
    private String gwSessionId;

    /** SOAP sendMT: Status gửi kèm, chuỗi chữ số (V10, mặc định "1"). */
    @Column(name = "GW_MT_STATUS", length = 10)
    private String gwMtStatus;

    @Column(name = "GW_USERNAME", length = 128)
    private String gwUsername;

    /** Mật khẩu đã mã hoá bằng {@link com.unitel.unicampaign.domain.common.SecretCipher}. */
    @Column(name = "GW_PASSWORD_ENC", length = 1000)
    private String gwPasswordEnc;

    @Column(name = "GW_TPS")
    private Integer gwTps;

    @Column(name = "GW_TEST_AT")
    private Instant gwTestAt;

    @Column(name = "GW_TEST_OK")
    private Boolean gwTestOk;

    @Enumerated(EnumType.STRING)
    @Column(name = "GW_TEST_CODE", length = 16)
    private ConnectionTestCode gwTestCode;

    @Column(name = "GW_TEST_DETAIL", length = 500)
    private String gwTestDetail;

    @Column(name = "GW_TEST_LATENCY_MS")
    private Long gwTestLatencyMs;

    // ───── ADA WhatsApp Business API (V28; chỉ kênh WHATSAPP; kết quả kiểm tra dùng chung GW_TEST_*) ─────

    @Column(name = "WA_API_URL", length = 500)
    private String waApiUrl;

    /** Email tài khoản đăng nhập ADA BMP. */
    @Column(name = "WA_EMAIL", length = 254)
    private String waEmail;

    /** Mật khẩu ADA đã mã hoá bằng {@link com.unitel.unicampaign.domain.common.SecretCipher}. */
    @Column(name = "WA_PASSWORD_ENC", length = 1000)
    private String waPasswordEnc;

    /** Số WhatsApp doanh nghiệp đã đăng ký ở ADA (tham số {@code from} khi gửi), dạng mã quốc gia. */
    @Column(name = "WA_FROM_NUMBER", length = 20)
    private String waFromNumber;

    /** WABA ID — API media / mẫu tin của ADA cần; không bắt buộc. */
    @Column(name = "WA_BUSINESS_ACCOUNT_ID", length = 32)
    private String waBusinessAccountId;

    /** Khoá bí mật trong URL webhook trạng thái giao tin của ADA (V31) — sinh khi tạo brand, không đổi khi sửa. */
    @Column(name = "WA_WEBHOOK_TOKEN", length = 64)
    private String waWebhookToken;

    // ───── Chính sách gửi riêng (null = theo chính sách chung) ─────

    @Column(name = "RETRY_MAX")
    private Integer retryMax;

    @Column(name = "RETRY_INTERVAL_MIN")
    private Integer retryIntervalMin;

    /** null = theo chung; true = khung giờ riêng; false = đầu số này không chặn giờ. */
    @Column(name = "SILENT_ENABLED")
    private Boolean silentEnabled;

    @Column(name = "SILENT_FROM", length = 5)
    private String silentFrom;

    @Column(name = "SILENT_TO", length = 5)
    private String silentTo;

    @Column(name = "DAILY_LIMIT")
    private Long dailyLimit;

    @Column(name = "CREATED_AT", nullable = false)
    private Instant createdAt;

    @Column(name = "CREATED_BY", length = 64)
    private String createdBy;

    @Column(name = "UPDATED_AT")
    private Instant updatedAt;

    @Column(name = "UPDATED_BY", length = 64)
    private String updatedBy;

    public boolean supports(Channel c) {
        return channel == c;
    }

    /** Workspace có được dùng đầu số này không. */
    public boolean allowedFor(long workspaceId) {
        return allWorkspaces || (workspaceIds != null && workspaceIds.contains(workspaceId));
    }

    /** Đầu số có trường chính sách nào khác chính sách chung không. */
    public boolean hasPolicyOverride() {
        return retryMax != null || retryIntervalMin != null || silentEnabled != null || dailyLimit != null;
    }
}
