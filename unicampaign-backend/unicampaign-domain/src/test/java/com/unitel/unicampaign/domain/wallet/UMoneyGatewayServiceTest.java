package com.unitel.unicampaign.domain.wallet;

import com.unitel.unicampaign.domain.common.FieldViolation;
import com.unitel.unicampaign.domain.common.SecretCipher;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.settings.ConnectionTestCode;
import com.unitel.unicampaign.domain.wallet.UMoneyGatewayService.GatewayInput;
import com.unitel.unicampaign.domain.wallet.UMoneyGatewayService.TestOutcome;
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
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class UMoneyGatewayServiceTest {

    @Mock
    UMoneyGatewaySettingRepository repo;
    @Mock
    UMoneyGateway gateway;

    final SecretCipher cipher = new SecretCipher("test-secrets-key-0123456789abcdef", "");
    UMoneyGatewayService service;
    /** "Bảng" một dòng giả lập. */
    UMoneyGatewaySetting stored;

    @BeforeEach
    void setUp() {
        service = new UMoneyGatewayService(repo, cipher, gateway);
        stored = null;
        when(repo.findById(UMoneyGatewaySetting.SINGLETON_ID)).thenAnswer(inv -> Optional.ofNullable(stored));
        when(repo.save(any())).thenAnswer(inv -> {
            stored = inv.getArgument(0);
            return stored;
        });
    }

    private static GatewayInput input(String secret, String password) {
        return new GatewayInput(" http://umoney.example:8087/ ", null, " ", "uc-client", secret, "uc_partner", password,
                "PROMO_TEST", null, null, false);
    }

    private static GatewayInput edit(String baseUrl, String clientId, String secret, String password, String creditPath,
                                     String merchantService) {
        return new GatewayInput(baseUrl, "/ewallet/token", creditPath, clientId, secret, "uc_partner", password,
                merchantService, 5, 20, true);
    }

    private static List<String> fields(Throwable e) {
        return ((UniCampaignException) e).getErrors().stream().map(FieldViolation::field).toList();
    }

    private static List<String> keys(Throwable e) {
        return ((UniCampaignException) e).getErrors().stream().map(FieldViolation::messageKey).toList();
    }

    @Nested
    @DisplayName("Lưu cấu hình")
    class Save {

        @Test
        @DisplayName("lần đầu: bỏ / cuối địa chỉ, đường dẫn mặc định, timeout 10 giây; client secret và mật khẩu lưu mã hoá")
        void createsWithDefaults() {
            UMoneyGatewaySetting s = service.save(input("s3cr3t", "p@ss"), "sa");

            assertThat(s.getId()).isEqualTo(UMoneyGatewaySetting.SINGLETON_ID);
            assertThat(s.getBaseUrl()).isEqualTo("http://umoney.example:8087");
            assertThat(s.getTokenPath()).isEqualTo("/ewallet/token");
            assertThat(s.getCreditPath()).isEqualTo("/api/v1.0/partner/creditAccount");
            assertThat(s.getConnectTimeoutSeconds()).isEqualTo(10);
            assertThat(s.getReadTimeoutSeconds()).isEqualTo(10);
            assertThat(s.isEnabled()).isFalse();
            assertThat(s.getClientSecretEnc()).startsWith("v1:").doesNotContain("s3cr3t");
            assertThat(s.getPasswordEnc()).startsWith("v1:").doesNotContain("p@ss");
            assertThat(cipher.decrypt(s.getClientSecretEnc())).isEqualTo("s3cr3t");
            assertThat(cipher.decrypt(s.getPasswordEnc())).isEqualTo("p@ss");
            assertThat(s.getMerchantService()).isEqualTo("PROMO_TEST");
            assertThat(s.getUpdatedBy()).isEqualTo("sa");
        }

        @Test
        @DisplayName("lần đầu thiếu client secret và mật khẩu → 400 hai field, không lưu")
        void secretsRequiredFirstTime() {
            assertThatThrownBy(() -> service.save(input("", null), "sa"))
                    .satisfies(e -> assertThat(fields(e)).containsExactly("clientSecret", "password"));
            verify(repo, never()).save(any());
        }

        @Test
        @DisplayName("thiếu / sai trường → 400 đủ các field")
        void validates() {
            GatewayInput bad = new GatewayInput("ftp://x", "ewallet/token", "/a b", "client:id", "s\u0001",
                    " ", "x".repeat(257), "x".repeat(65), 0, 121, true);
            assertThatThrownBy(() -> service.save(bad, "sa")).satisfies(e -> {
                assertThat(fields(e)).containsExactlyInAnyOrder("baseUrl", "tokenPath", "creditPath", "clientId",
                        "clientSecret", "username", "password", "merchantService", "connectTimeoutSeconds",
                        "readTimeoutSeconds");
                assertThat(keys(e)).contains("error.validation.urlInvalid", "error.validation.umoneyPath",
                        "error.validation.invalidValue", "error.validation.required", "error.validation.maxLength",
                        "error.validation.range");
            });
        }

        @Test
        @DisplayName("bí mật bỏ trống khi sửa = giữ; đổi đường dẫn cộng tiền / merchantService / timeout không xoá kết quả kiểm tra")
        void keepsSecretsAndTest() {
            service.save(input("s3cr3t", "p@ss"), "sa");
            String secretEnc = stored.getClientSecretEnc();
            String passwordEnc = stored.getPasswordEnc();
            stored.setTestAt(Instant.now());
            stored.setTestOk(true);
            stored.setTestCode(ConnectionTestCode.OK);

            UMoneyGatewaySetting s = service.save(edit("http://umoney.example:8087", "uc-client", null, "",
                    "/api/v2/credit", "OTHER_SERVICE"), "sa2");

            assertThat(s.getClientSecretEnc()).isEqualTo(secretEnc);
            assertThat(s.getPasswordEnc()).isEqualTo(passwordEnc);
            assertThat(s.getCreditPath()).isEqualTo("/api/v2/credit");
            assertThat(s.getMerchantService()).isEqualTo("OTHER_SERVICE");
            assertThat(s.getConnectTimeoutSeconds()).isEqualTo(5);
            assertThat(s.getReadTimeoutSeconds()).isEqualTo(20);
            assertThat(s.isEnabled()).isTrue();
            assertThat(s.getTestCode()).isEqualTo(ConnectionTestCode.OK);
        }

        @Test
        @DisplayName("đổi client id, địa chỉ hoặc một bí mật → xoá kết quả kiểm tra cũ")
        void endpointChangeClearsTest() {
            service.save(input("s3cr3t", "p@ss"), "sa");

            stored.setTestAt(Instant.now());
            service.save(edit("http://umoney.example:8087", "other-client", null, null, null, "PROMO_TEST"), "sa");
            assertThat(stored.getTestAt()).isNull();

            stored.setTestAt(Instant.now());
            service.save(edit("http://umoney2.example:8087", "other-client", null, null, null, "PROMO_TEST"), "sa");
            assertThat(stored.getTestAt()).isNull();

            stored.setTestAt(Instant.now());
            service.save(edit("http://umoney2.example:8087", "other-client", "new-secret", null, null, "PROMO_TEST"), "sa");
            assertThat(stored.getTestAt()).isNull();
            assertThat(cipher.decrypt(stored.getClientSecretEnc())).isEqualTo("new-secret");
        }
    }

    @Nested
    @DisplayName("Kiểm tra kết nối")
    class TestConnection {

        @Test
        @DisplayName("chưa cấu hình → 400 umoneyNotConfigured, không gọi U-Money")
        void notConfigured() {
            assertThatThrownBy(() -> service.testConnection("sa"))
                    .satisfies(e -> assertThat(keys(e)).containsExactly("error.validation.umoneyNotConfigured"));
            verify(gateway, never()).authenticate(any());
        }

        @Test
        @DisplayName("lấy token theo cấu hình đã lưu (bí mật đã giải mã) và lưu kết quả")
        void savesResult() {
            service.save(input("s3cr3t", "p@ss"), "sa");
            when(gateway.authenticate(any())).thenReturn(new UMoneyGateway.Result(ConnectionTestCode.OK,
                    "Lấy token thành công", 42L));

            TestOutcome r = service.testConnection("sa");

            ArgumentCaptor<UMoneyGateway.Target> target = ArgumentCaptor.forClass(UMoneyGateway.Target.class);
            verify(gateway).authenticate(target.capture());
            assertThat(target.getValue().baseUrl()).isEqualTo("http://umoney.example:8087");
            assertThat(target.getValue().tokenPath()).isEqualTo("/ewallet/token");
            assertThat(target.getValue().clientSecret()).isEqualTo("s3cr3t");
            assertThat(target.getValue().password()).isEqualTo("p@ss");
            assertThat(target.getValue().readTimeout()).isEqualTo(Duration.ofSeconds(10));
            assertThat(target.getValue().toString()).doesNotContain("s3cr3t").doesNotContain("p@ss");
            assertThat(r.ok()).isTrue();
            assertThat(stored.getTestOk()).isTrue();
            assertThat(stored.getTestCode()).isEqualTo(ConnectionTestCode.OK);
            assertThat(stored.getTestLatencyMs()).isEqualTo(42L);
        }

        @Test
        @DisplayName("không giải mã được bí mật (đổi khoá) → ERROR, không gọi U-Money")
        void undecryptable() {
            service.save(input("s3cr3t", "p@ss"), "sa");
            stored.setPasswordEnc("v1:hỏng");

            TestOutcome r = service.testConnection("sa");

            assertThat(r.code()).isEqualTo(ConnectionTestCode.ERROR);
            assertThat(stored.getTestCode()).isEqualTo(ConnectionTestCode.ERROR);
            verify(gateway, never()).authenticate(any());
        }

        @Test
        @DisplayName("cấu hình bị sửa trong lúc chờ U-Money → không ghi kết quả cũ lên cấu hình mới")
        void staleResultDropped() {
            service.save(input("s3cr3t", "p@ss"), "sa");
            when(gateway.authenticate(any())).thenAnswer(inv -> {
                // như JPA ngoài transaction: lần đọc sau trả bản ghi mới, đã được người khác lưu lại
                UMoneyGatewaySetting newer = new UMoneyGatewaySetting();
                newer.setId(UMoneyGatewaySetting.SINGLETON_ID);
                newer.setUpdatedAt(Instant.now().plusSeconds(60));
                stored = newer;
                return new UMoneyGateway.Result(ConnectionTestCode.AUTH_FAILED, "HTTP 401", 5L);
            });

            TestOutcome r = service.testConnection("sa");

            assertThat(r.code()).isEqualTo(ConnectionTestCode.AUTH_FAILED);
            assertThat(stored.getTestCode()).isNull();
        }
    }
}
