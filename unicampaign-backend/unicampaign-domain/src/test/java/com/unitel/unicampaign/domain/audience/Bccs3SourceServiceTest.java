package com.unitel.unicampaign.domain.audience;

import com.unitel.unicampaign.domain.audience.AudienceException.Kind;
import com.unitel.unicampaign.domain.audience.AudienceRequests.RawColumn;
import com.unitel.unicampaign.domain.audience.AudienceRequests.RawRequest;
import com.unitel.unicampaign.domain.audience.Bccs3SourceService.SourceInput;
import com.unitel.unicampaign.domain.audience.Bccs3SourceService.TestOutcome;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.FieldViolation;
import com.unitel.unicampaign.domain.common.SecretCipher;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.settings.ConnectionTestCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class Bccs3SourceServiceTest {

    @Mock
    Bccs3SourceSettingRepository repo;
    @Mock
    Bccs3Gateway gateway;

    final SecretCipher cipher = new SecretCipher("test-secrets-key-0123456789abcdef", "");
    Bccs3SourceService service;
    /** "Bảng" một dòng giả lập. */
    Bccs3SourceSetting stored;

    @BeforeEach
    void setUp() {
        service = new Bccs3SourceService(repo, cipher, gateway);
        stored = null;
        when(repo.findById(Bccs3SourceSetting.SINGLETON_ID)).thenAnswer(inv -> Optional.ofNullable(stored));
        when(repo.save(any())).thenAnswer(inv -> {
            stored = inv.getArgument(0);
            return stored;
        });
    }

    private static SourceInput input(String baseUrl, String apiKey, boolean enabled) {
        return new SourceInput(baseUrl, apiKey, null, null, null, enabled);
    }

    private static List<String> fields(Throwable e) {
        return ((UniCampaignException) e).getErrors().stream().map(FieldViolation::field).toList();
    }

    private static RawRequest validRequest() {
        return new RawRequest("subscriber_info", List.of(new RawColumn("isdn", "STRING", "PHONE")), List.of());
    }

    private void configured(boolean enabled) {
        service.save(input("http://host:8082/api/v1/internal/bbcs3", "k-123", enabled), "sa");
    }

    @Nested
    @DisplayName("Lưu cấu hình")
    class Save {

        @Test
        @DisplayName("lần đầu: bỏ / cuối địa chỉ, timeout mặc định 10 / 10 / 120 giây, API key lưu mã hoá")
        void createsWithDefaults() {
            Bccs3SourceSetting s = service.save(input(" http://host:8082/api/v1/internal/bbcs3/ ", "k-123", true), "sa");

            assertThat(s.getId()).isEqualTo(Bccs3SourceSetting.SINGLETON_ID);
            assertThat(s.getBaseUrl()).isEqualTo("http://host:8082/api/v1/internal/bbcs3");
            assertThat(s.getConnectTimeoutSeconds()).isEqualTo(10);
            assertThat(s.getReadTimeoutSeconds()).isEqualTo(10);
            assertThat(s.getStreamIdleSeconds()).isEqualTo(120);
            assertThat(s.getApiKeyEnc()).isNotNull().doesNotContain("k-123");
            assertThat(cipher.decrypt(s.getApiKeyEnc())).isEqualTo("k-123");
            assertThat(s.getUpdatedBy()).isEqualTo("sa");
        }

        @Test
        @DisplayName("lần đầu thiếu địa chỉ / API key, URL không phải http(s), timeout ngoài khoảng → 400 kèm từng trường")
        void validates() {
            assertThatThrownBy(() -> service.save(new SourceInput("ftp://x", null, 0, 121, 3601, true), "sa"))
                    .satisfies(e -> assertThat(fields(e)).containsExactlyInAnyOrder("baseUrl", "apiKey",
                            "connectTimeoutSeconds", "readTimeoutSeconds", "streamIdleSeconds"));
            assertThatThrownBy(() -> service.save(input("http://h", "has space", true), "sa"))
                    .satisfies(e -> assertThat(fields(e)).containsExactly("apiKey"));
        }

        @Test
        @DisplayName("API key bỏ trống khi sửa = giữ key cũ; đổi địa chỉ xoá kết quả kiểm tra cũ")
        void keepsKeyAndClearsTest() {
            configured(true);
            String enc = stored.getApiKeyEnc();
            stored.setTestCode(ConnectionTestCode.OK);
            stored.setTestOk(true);

            service.save(input("http://host:8082/api/v1/internal/bbcs3", "", false), "sa");
            assertThat(stored.getApiKeyEnc()).isEqualTo(enc);
            assertThat(stored.getTestCode()).isEqualTo(ConnectionTestCode.OK);
            assertThat(stored.isEnabled()).isFalse();

            service.save(input("http://other:8082/api/v1/internal/bbcs3", null, false), "sa");
            assertThat(stored.getApiKeyEnc()).isEqualTo(enc);
            assertThat(stored.getTestCode()).isNull();
            assertThat(stored.getTestOk()).isNull();
        }
    }

    @Nested
    @DisplayName("Kiểm tra kết nối")
    class TestConnection {

        @Test
        @DisplayName("chưa cấu hình → 400 BCCS3_NOT_CONFIGURED, không gọi BCCS3")
        void notConfigured() {
            assertThatThrownBy(() -> service.testConnection("sa"))
                    .isInstanceOfSatisfying(UniCampaignException.class,
                            e -> assertThat(e.getCode()).isEqualTo(ErrorCode.BCCS3_NOT_CONFIGURED));
            verifyNoInteractions(gateway);
        }

        @Test
        @DisplayName("đọc được danh sách bảng → OK, gọi với API key đã giải mã, lưu kết quả (kể cả khi nguồn đang tắt)")
        void ok() {
            configured(false);
            when(gateway.tables(any())).thenReturn(List.of("a", "b", "c"));

            TestOutcome r = service.testConnection("sa");

            assertThat(r.ok()).isTrue();
            assertThat(r.detail()).isEqualTo("Đọc được danh sách bảng: 3 bảng");
            ArgumentCaptor<Bccs3Gateway.Target> t = ArgumentCaptor.forClass(Bccs3Gateway.Target.class);
            verify(gateway).tables(t.capture());
            assertThat(t.getValue().apiKey()).isEqualTo("k-123");
            assertThat(t.getValue().readTimeout()).isEqualTo(Duration.ofSeconds(10));
            assertThat(stored.getTestCode()).isEqualTo(ConnectionTestCode.OK);
            assertThat(stored.getTestOk()).isTrue();
        }

        @Test
        @DisplayName("lỗi BCCS3 đổi sang mã kiểm tra: 401/403 → AUTH_FAILED, quá giờ → TIMEOUT, sai định dạng → PROTOCOL_ERROR")
        void mapsErrors() {
            configured(true);
            doThrow(new AudienceException(Kind.UNAUTHORIZED, "HTTP 401")).when(gateway).tables(any());
            assertThat(service.testConnection("sa").code()).isEqualTo(ConnectionTestCode.AUTH_FAILED);

            doThrow(new AudienceException(Kind.TIMEOUT, "quá giờ")).when(gateway).tables(any());
            assertThat(service.testConnection("sa").code()).isEqualTo(ConnectionTestCode.TIMEOUT);

            doThrow(new AudienceException(Kind.PROTOCOL, "không phải JSON")).when(gateway).tables(any());
            TestOutcome r = service.testConnection("sa");
            assertThat(r.code()).isEqualTo(ConnectionTestCode.PROTOCOL_ERROR);
            assertThat(stored.getTestOk()).isFalse();
        }
    }

    @Nested
    @DisplayName("Màn tạo tệp")
    class Builder {

        @Test
        @DisplayName("chưa cấu hình → BCCS3_NOT_CONFIGURED; đang tắt → BCCS3_NOT_CONFIGURED (key .disabled), không gọi BCCS3")
        void requiresEnabled() {
            assertThatThrownBy(() -> service.tables())
                    .isInstanceOfSatisfying(UniCampaignException.class,
                            e -> assertThat(e.getCode()).isEqualTo(ErrorCode.BCCS3_NOT_CONFIGURED));
            configured(false);
            assertThatThrownBy(() -> service.tables())
                    .isInstanceOfSatisfying(UniCampaignException.class, e -> {
                        assertThat(e.getCode()).isEqualTo(ErrorCode.BCCS3_NOT_CONFIGURED);
                        assertThat(e.getMessageKey()).isEqualTo("error.BCCS3_NOT_CONFIGURED.disabled");
                    });
            verifyNoInteractions(gateway);
            assertThat(service.availability()).isEqualTo(new Bccs3SourceService.Availability(true, false));
        }

        @Test
        @DisplayName("bảng sắp xếp theo tên; cột chuẩn hoá kiểu; tên bảng lạ → 400 không gọi BCCS3")
        void tablesAndColumns() {
            configured(true);
            when(gateway.tables(any())).thenReturn(List.of("zeta", "Alpha", "beta"));
            when(gateway.columns(any(), eq("sub_info"))).thenReturn(List.of(
                    new Bccs3Gateway.RawColumn("isdn", "varchar(20)"), new Bccs3Gateway.RawColumn("age", "int")));

            assertThat(service.tables()).containsExactly("Alpha", "beta", "zeta");
            assertThat(service.columns("sub_info")).containsExactly(
                    new Audience.Column("isdn", Audience.DataType.STRING), new Audience.Column("age", Audience.DataType.INT));
            assertThatThrownBy(() -> service.columns("a/../b"))
                    .isInstanceOfSatisfying(UniCampaignException.class,
                            e -> assertThat(e.getCode()).isEqualTo(ErrorCode.VALIDATION_ERROR));
            verify(gateway, never()).columns(any(), eq("a/../b"));
        }

        @Test
        @DisplayName("BCCS3 từ chối API key → 503 BCCS3_UNAVAILABLE (key .unauthorized); mất kết nối → 503 kèm lý do")
        void mapsGatewayErrors() {
            configured(true);
            doThrow(new AudienceException(Kind.UNAUTHORIZED, "HTTP 403")).when(gateway).tables(any());
            assertThatThrownBy(() -> service.tables())
                    .isInstanceOfSatisfying(UniCampaignException.class, e -> {
                        assertThat(e.getCode()).isEqualTo(ErrorCode.BCCS3_UNAVAILABLE);
                        assertThat(e.getMessageKey()).isEqualTo("error.BCCS3_UNAVAILABLE.unauthorized");
                    });
            doThrow(new AudienceException(Kind.UNAVAILABLE, "HTTP 502")).when(gateway).tables(any());
            assertThatThrownBy(() -> service.tables())
                    .isInstanceOfSatisfying(UniCampaignException.class, e -> {
                        assertThat(e.getCode()).isEqualTo(ErrorCode.BCCS3_UNAVAILABLE);
                        assertThat(e.getArgs()).containsExactly("HTTP 502");
                    });
        }

        @Test
        @DisplayName("requireValid: request sai cục bộ → 400 không gọi BCCS3; BCCS3 trả valid=false → 400 trường request kèm lý do")
        void requireValid() {
            configured(true);
            assertThatThrownBy(() -> service.requireValid(new RawRequest("t", List.of(), List.of())))
                    .satisfies(e -> assertThat(fields(e)).containsExactly("request.selectedColumns"));
            verify(gateway, never()).verify(any(), any());

            when(gateway.verify(any(), any())).thenReturn(new Audience.VerifyResult(false, "Column isdn not found"));
            assertThatThrownBy(() -> service.requireValid(validRequest()))
                    .isInstanceOfSatisfying(UniCampaignException.class, e -> {
                        assertThat(e.getErrors()).singleElement().satisfies(v -> {
                            assertThat(v.field()).isEqualTo("request");
                            assertThat(v.messageKey()).isEqualTo("error.validation.audienceInvalid");
                            assertThat(v.args()).containsExactly("Column isdn not found");
                        });
                    });

            when(gateway.verify(any(), any())).thenReturn(new Audience.VerifyResult(true, null));
            assertThat(service.requireValid(validRequest()).phoneColumn().columnName()).isEqualTo("isdn");
        }

        @Test
        @DisplayName("streamTarget: chưa cấu hình → AudienceException UNAVAILABLE; đang tắt vẫn trả cấu hình (tệp đang dựng nạp tiếp)")
        void streamTarget() {
            assertThatThrownBy(() -> service.streamTarget())
                    .isInstanceOfSatisfying(AudienceException.class, e -> assertThat(e.kind()).isEqualTo(Kind.UNAVAILABLE));
            configured(false);
            Bccs3Gateway.Target t = service.streamTarget();
            assertThat(t.apiKey()).isEqualTo("k-123");
            assertThat(t.streamIdleTimeout()).isEqualTo(Duration.ofSeconds(120));
        }
    }
}
