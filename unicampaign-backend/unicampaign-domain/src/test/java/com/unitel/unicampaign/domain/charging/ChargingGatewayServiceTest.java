package com.unitel.unicampaign.domain.charging;

import com.unitel.unicampaign.domain.charging.ChargingGatewayService.ChargeInput;
import com.unitel.unicampaign.domain.charging.ChargingGatewayService.ChargeOutcome;
import com.unitel.unicampaign.domain.charging.ChargingGatewayService.GatewayInput;
import com.unitel.unicampaign.domain.charging.ChargingGatewayService.TestOutcome;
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
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ChargingGatewayServiceTest {

    @Mock
    ChargingGatewaySettingRepository repo;
    @Mock
    ChargingGateway gateway;

    final SecretCipher cipher = new SecretCipher("test-secrets-key-0123456789abcdef", "");
    ChargingGatewayService service;
    /** "Bảng" một dòng giả lập. */
    ChargingGatewaySetting stored;

    @BeforeEach
    void setUp() {
        service = new ChargingGatewayService(repo, cipher, gateway);
        stored = null;
        when(repo.findById(ChargingGatewaySetting.SINGLETON_ID)).thenAnswer(inv -> Optional.ofNullable(stored));
        when(repo.save(any())).thenAnswer(inv -> {
            stored = inv.getArgument(0);
            return stored;
        });
    }

    private static GatewayInput input(String password) {
        return new GatewayInput(" http://cggw.example:8888/vcgw?wsdl ", "uc_user", password, "uc_provider", "uc_service",
                null, null, null, false);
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
        @DisplayName("lần đầu: mặc định lệnh ModifyBalReturnAllBal, timeout 10 giây; mật khẩu lưu mã hoá")
        void createsWithDefaults() {
            ChargingGatewaySetting s = service.save(input("p@ss"), "sa");

            assertThat(s.getId()).isEqualTo(ChargingGatewaySetting.SINGLETON_ID);
            assertThat(s.getUrl()).isEqualTo("http://cggw.example:8888/vcgw?wsdl");
            assertThat(s.getCmd()).isEqualTo("ModifyBalReturnAllBal");
            assertThat(s.getConnectTimeoutSeconds()).isEqualTo(10);
            assertThat(s.getReadTimeoutSeconds()).isEqualTo(10);
            assertThat(s.isEnabled()).isFalse();
            assertThat(s.getPasswordEnc()).startsWith("v1:").doesNotContain("p@ss");
            assertThat(cipher.decrypt(s.getPasswordEnc())).isEqualTo("p@ss");
            assertThat(s.getUpdatedBy()).isEqualTo("sa");
        }

        @Test
        @DisplayName("lần đầu không có mật khẩu → 400 field password")
        void passwordRequiredFirstTime() {
            assertThatThrownBy(() -> service.save(input(""), "sa"))
                    .satisfies(e -> assertThat(fields(e)).containsExactly("password"));
            verify(repo, never()).save(any());
        }

        @Test
        @DisplayName("thiếu / sai trường → 400 đủ các field")
        void validates() {
            GatewayInput bad = new GatewayInput("ftp://x", " ", "p", "prov\u0001ider", "x".repeat(65), "Modify Bal",
                    0, 121, true);
            assertThatThrownBy(() -> service.save(bad, "sa")).satisfies(e -> {
                assertThat(fields(e)).containsExactlyInAnyOrder("url", "username", "providerId", "serviceId", "cmd",
                        "connectTimeoutSeconds", "readTimeoutSeconds");
                assertThat(keys(e)).contains("error.validation.urlInvalid", "error.validation.required",
                        "error.validation.maxLength", "error.validation.range");
            });
        }

        @Test
        @DisplayName("mật khẩu bỏ trống khi sửa = giữ; đổi timeout / bật không xoá kết quả kiểm tra")
        void keepsPasswordAndTest() {
            service.save(input("p@ss"), "sa");
            String enc = stored.getPasswordEnc();
            stored.setTestAt(Instant.now());
            stored.setTestOk(true);
            stored.setTestCode(ConnectionTestCode.OK);

            ChargingGatewaySetting s = service.save(new GatewayInput("http://cggw.example:8888/vcgw?wsdl", "uc_user",
                    null, "uc_provider", "uc_service", "ModifyBalReturnAllBal", 5, 20, true), "sa2");

            assertThat(s.getPasswordEnc()).isEqualTo(enc);
            assertThat(s.getConnectTimeoutSeconds()).isEqualTo(5);
            assertThat(s.getReadTimeoutSeconds()).isEqualTo(20);
            assertThat(s.isEnabled()).isTrue();
            assertThat(s.getTestCode()).isEqualTo(ConnectionTestCode.OK);
        }

        @Test
        @DisplayName("đổi providerId hoặc mật khẩu → xoá kết quả kiểm tra cũ")
        void endpointChangeClearsTest() {
            service.save(input("p@ss"), "sa");
            stored.setTestAt(Instant.now());
            stored.setTestCode(ConnectionTestCode.OK);

            service.save(new GatewayInput("http://cggw.example:8888/vcgw?wsdl", "uc_user", "", "other_provider",
                    "uc_service", null, null, null, false), "sa");
            assertThat(stored.getTestAt()).isNull();
            assertThat(stored.getTestCode()).isNull();

            stored.setTestAt(Instant.now());
            service.save(new GatewayInput("http://cggw.example:8888/vcgw?wsdl", "uc_user", "new-pass", "other_provider",
                    "uc_service", null, null, null, false), "sa");
            assertThat(stored.getTestAt()).isNull();
            assertThat(cipher.decrypt(stored.getPasswordEnc())).isEqualTo("new-pass");
        }
    }

    @Nested
    @DisplayName("Kiểm tra kết nối")
    class TestConnection {

        @Test
        @DisplayName("chưa cấu hình → 400 chargingNotConfigured, không gọi CGGW")
        void notConfigured() {
            assertThatThrownBy(() -> service.testConnection("sa"))
                    .satisfies(e -> assertThat(keys(e)).containsExactly("error.validation.chargingNotConfigured"));
            verify(gateway, never()).authenticate(any(), any());
        }

        @Test
        @DisplayName("gọi ProcessAuthen với mật khẩu đã giải mã, lưu kết quả")
        void authenticatesAndStores() {
            service.save(input("p@ss"), "sa");
            when(gateway.authenticate(any(), eq("ModifyBalReturnAllBal"))).thenReturn(new ChargingGateway.Result(
                    ConnectionTestCode.OK, "CGGW đã trả lời ProcessAuthen: return=202", 12L, "202", "", null));

            TestOutcome r = service.testConnection("sa");

            ArgumentCaptor<ChargingGateway.Target> target = ArgumentCaptor.forClass(ChargingGateway.Target.class);
            verify(gateway).authenticate(target.capture(), eq("ModifyBalReturnAllBal"));
            assertThat(target.getValue().password()).isEqualTo("p@ss");
            assertThat(target.getValue().providerId()).isEqualTo("uc_provider");
            assertThat(target.getValue().connectTimeout()).isEqualTo(Duration.ofSeconds(10));
            assertThat(target.getValue().toString()).doesNotContain("p@ss");
            assertThat(r.ok()).isTrue();
            assertThat(stored.getTestCode()).isEqualTo(ConnectionTestCode.OK);
            assertThat(stored.getTestDetail()).contains("return=202");
            assertThat(stored.getTestLatencyMs()).isEqualTo(12L);
        }

        @Test
        @DisplayName("không giải mã được mật khẩu (khoá đổi) → ERROR, không gọi CGGW")
        void undecryptable() {
            service.save(input("p@ss"), "sa");
            stored.setPasswordEnc("v1:hỏng");

            TestOutcome r = service.testConnection("sa");

            assertThat(r.code()).isEqualTo(ConnectionTestCode.ERROR);
            assertThat(r.detail()).contains("nhập lại mật khẩu");
            verify(gateway, never()).authenticate(any(), any());
        }
    }

    @Nested
    @DisplayName("Cộng thử")
    class TestCharge {

        @Test
        @DisplayName("chuẩn hoá số, dựng processCharging với lệnh đã lưu, requestId và reqTime giờ Lào")
        void charges() {
            service.save(input("p@ss"), "sa");
            when(gateway.charge(any(), any())).thenReturn(new ChargingGateway.Result(ConnectionTestCode.OK,
                    "CGGW chấp nhận: return=0", 30L, "0", "", "ok"));

            ChargeOutcome r = service.testCharge(new ChargeInput("020 5555 1234", 13, 500L, 30, null), "sa");

            ArgumentCaptor<ChargingGateway.Charge> charge = ArgumentCaptor.forClass(ChargingGateway.Charge.class);
            verify(gateway).charge(any(), charge.capture());
            ChargingGateway.Charge c = charge.getValue();
            assertThat(c.msisdn()).isEqualTo("8562055551234");
            assertThat(c.amount()).isEqualTo("500");
            assertThat(c.cmd()).isEqualTo("ModifyBalReturnAllBal");
            assertThat(c.balTypeId()).isEqualTo(13);
            assertThat(c.addDays()).isEqualTo(30);
            assertThat(c.contents()).isEqualTo("UniCampaign test");
            assertThat(c.reqTime()).matches("\\d{14}");
            assertThat(c.requestId()).matches("8562055551234_\\d{17}");
            assertThat(r.ok()).isTrue();
            assertThat(r.receiver()).isEqualTo("8562055551234");
            assertThat(r.requestId()).isEqualTo(c.requestId());
            assertThat(r.returnValue()).isEqualTo("0");
            assertThat(r.description()).isEqualTo("ok");
        }

        @Test
        @DisplayName("bỏ trống AddDays → 7 ngày (mặc định theo tài liệu tích hợp CGGW)")
        void defaultAddDays() {
            service.save(input("p@ss"), "sa");
            when(gateway.charge(any(), any())).thenReturn(new ChargingGateway.Result(ConnectionTestCode.OK,
                    "CGGW chấp nhận: ErrorCode=0", 30L, null, "0", "ok"));

            service.testCharge(new ChargeInput("2055551234", 13, 500L, null, null), "sa");

            ArgumentCaptor<ChargingGateway.Charge> charge = ArgumentCaptor.forClass(ChargingGateway.Charge.class);
            verify(gateway).charge(any(), charge.capture());
            assertThat(charge.getValue().addDays()).isEqualTo(7);
        }

        @Test
        @DisplayName("số sai, thiếu BalTypeID / số lượng, AddDays ngoài khoảng → 400, không gọi CGGW")
        void validates() {
            service.save(input("p@ss"), "sa");
            assertThatThrownBy(() -> service.testCharge(new ChargeInput("abc", null, 0L, 3651, "x".repeat(201)), "sa"))
                    .satisfies(e -> assertThat(fields(e))
                            .containsExactlyInAnyOrder("isdn", "balTypeId", "amount", "addDays", "contents"));
            verify(gateway, never()).charge(any(), any());
        }

        @Test
        @DisplayName("chưa cấu hình → 400 chargingNotConfigured")
        void notConfigured() {
            assertThatThrownBy(() -> service.testCharge(new ChargeInput("2055551234", 1, 1L, 0, null), "sa"))
                    .satisfies(e -> assertThat(keys(e)).containsExactly("error.validation.chargingNotConfigured"));
        }
    }

    @Nested
    @DisplayName("Bộ máy gửi chiến dịch")
    class Engine {

        @Test
        @DisplayName("chưa cấu hình / đang tắt → không có đích, nêu lý do; đang bật → đích kèm lệnh đã lưu")
        void engineTarget() {
            assertThat(service.engineTarget().problem()).contains("Chưa cấu hình");
            service.save(input("p@ss"), "sa");
            assertThat(service.engineTarget().problem()).contains("đang tắt");
            service.save(new GatewayInput("http://cggw.example:8888/vcgw", "uc_user", null, "uc_provider", "uc_service",
                    "Deduct", null, null, true), "sa");
            ChargingGatewayService.EngineTarget t = service.engineTarget();
            assertThat(t.ok()).isTrue();
            assertThat(t.cmd()).isEqualTo("Deduct");
            assertThat(t.target().password()).isEqualTo("p@ss");
        }

        @Test
        @DisplayName("engineCharge gửi processCharging với BalTypeID, số lượng, AddDays, contents và reqTime giờ Lào")
        void engineCharge() {
            service.save(new GatewayInput("http://cggw.example:8888/vcgw", "uc_user", "p@ss", "uc_provider", "uc_service",
                    null, null, null, true), "sa");
            ChargingGatewayService.EngineTarget t = service.engineTarget();
            when(gateway.charge(any(), any())).thenReturn(new ChargingGateway.Result(
                    com.unitel.unicampaign.domain.settings.ConnectionTestCode.OK, "ok", 5L, "0", "0", null));

            service.engineCharge(t, "8562055510001", 19, 500, 30, "GIFT;WEB;UNICAMPAIGN;CP00007;ADD_DATA", "rq-1",
                    java.time.Instant.parse("2026-12-28T03:04:05Z"));

            org.mockito.ArgumentCaptor<ChargingGateway.Charge> c = org.mockito.ArgumentCaptor.forClass(ChargingGateway.Charge.class);
            verify(gateway).charge(eq(t.target()), c.capture());
            assertThat(c.getValue()).isEqualTo(new ChargingGateway.Charge("8562055510001", "500", "ModifyBalReturnAllBal", 19,
                    30, "GIFT;WEB;UNICAMPAIGN;CP00007;ADD_DATA", "rq-1", "20261228100405"));
        }
    }

    @Test
    @DisplayName("Ánh xạ hành động → BalTypeID theo đề xuất BOIT: bal_01, bal_24, bal_19, bal_12, bal_14; U-Money không qua CGGW")
    void giftMapping() {
        assertThat(CggwGift.balTypeId(com.unitel.unicampaign.domain.pricing.ActionType.ADD_MONEY)).isEqualTo(1);
        assertThat(CggwGift.balTypeId(com.unitel.unicampaign.domain.pricing.ActionType.ADD_PROMOTION)).isEqualTo(24);
        assertThat(CggwGift.balTypeId(com.unitel.unicampaign.domain.pricing.ActionType.ADD_DATA)).isEqualTo(19);
        assertThat(CggwGift.balTypeId(com.unitel.unicampaign.domain.pricing.ActionType.ADD_SMS)).isEqualTo(12);
        assertThat(CggwGift.balTypeId(com.unitel.unicampaign.domain.pricing.ActionType.ADD_CALL_MINUTES)).isEqualTo(14);
        assertThat(CggwGift.isGift(com.unitel.unicampaign.domain.pricing.ActionType.TOP_UP)).isFalse();
        assertThat(CggwGift.isGift(com.unitel.unicampaign.domain.pricing.ActionType.NOTIFICATION_SMS)).isFalse();
        assertThat(CggwGift.contents("CP;0\n7", com.unitel.unicampaign.domain.pricing.ActionType.ADD_SMS))
                .isEqualTo("GIFT;WEB;UNICAMPAIGN;CP07;ADD_SMS");
    }
}
