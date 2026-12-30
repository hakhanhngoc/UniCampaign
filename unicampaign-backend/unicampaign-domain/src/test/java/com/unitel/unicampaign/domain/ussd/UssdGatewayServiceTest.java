package com.unitel.unicampaign.domain.ussd;

import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.FieldViolation;
import com.unitel.unicampaign.domain.common.SecretCipher;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.settings.ConnectionTestCode;
import com.unitel.unicampaign.domain.ussd.UssdException.Kind;
import com.unitel.unicampaign.domain.ussd.UssdGatewayService.GatewayInput;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UssdGatewayServiceTest {

    static final String BASE = "http://10.0.0.1:8081/ussd-push-api";

    @Mock UssdGatewaySettingRepository repo;
    @Mock UssdGateway gateway;
    final SecretCipher cipher = new SecretCipher("test-secrets-key-0123456789abcdef", "");

    UssdGatewayService service() {
        return new UssdGatewayService(repo, cipher, gateway);
    }

    UssdGatewaySetting stored(boolean enabled) {
        UssdGatewaySetting s = new UssdGatewaySetting();
        s.setId(UssdGatewaySetting.SINGLETON_ID);
        s.setBaseUrl(BASE);
        s.setUsername("campaign");
        s.setPasswordEnc(cipher.encrypt("pw"));
        s.setTimeoutSeconds(15);
        s.setEnabled(enabled);
        s.setUpdatedAt(Instant.parse("2026-12-29T01:00:00Z"));
        return s;
    }

    static List<String> fields(Throwable e) {
        return ((UniCampaignException) e).getErrors().stream().map(FieldViolation::field).toList();
    }

    @Test
    @DisplayName("Địa chỉ gốc: bỏ / cuối; thiếu /ussd-push-api hoặc có hai / liền nhau → lỗi; không phải http(s) → lỗi")
    void baseUrlRules() {
        List<FieldViolation> errors = new ArrayList<>();
        assertThat(UssdGatewayService.normalizeBaseUrl(errors, " " + BASE + "/ ")).isEqualTo(BASE);
        assertThat(errors).isEmpty();
        UssdGatewayService.normalizeBaseUrl(errors, "http://10.0.0.1:8081");
        UssdGatewayService.normalizeBaseUrl(errors, "http://10.0.0.1:8081//ussd-push-api");
        UssdGatewayService.normalizeBaseUrl(errors, "ftp://x/ussd-push-api");
        assertThat(errors).extracting(FieldViolation::messageKey).containsExactly("error.validation.ussdBaseUrl",
                "error.validation.ussdBaseUrl", "error.validation.urlInvalid");
    }

    @Test
    @DisplayName("Lưu lần đầu: bắt buộc mật khẩu; tên đăng nhập không có dấu ':'; thời gian chờ 1..120")
    void saveValidation() {
        when(repo.findById(1L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service().save(new GatewayInput(BASE, "a:b", null, 500, true), "admin"))
                .satisfies(e -> assertThat(fields(e)).containsExactly("username", "password", "timeoutSeconds"));
        verify(repo, never()).save(any());
    }

    @Test
    @DisplayName("Lưu: mật khẩu mã hoá; đổi địa chỉ xoá kết quả kiểm tra và quyền cũ; bỏ trống mật khẩu = giữ")
    void saveKeepsPasswordAndClearsTest() {
        UssdGatewaySetting s = stored(true);
        String enc = s.getPasswordEnc();
        s.setTestAt(Instant.now());
        s.setTestCode(ConnectionTestCode.OK);
        s.setPermissions("SCRIPT_VIEW");
        when(repo.findById(1L)).thenReturn(Optional.of(s));
        when(repo.save(any())).thenAnswer(i -> i.getArgument(0));

        UssdGatewaySetting saved = service().save(new GatewayInput(BASE, "campaign", "", 20, true), "admin");
        assertThat(saved.getPasswordEnc()).isEqualTo(enc);
        assertThat(saved.getPermissions()).as("không đổi địa chỉ → giữ kết quả").isEqualTo("SCRIPT_VIEW");

        saved = service().save(new GatewayInput("http://10.0.0.2:8081/ussd-push-api", "campaign", null, null, true), "admin");
        assertThat(saved.getTimeoutSeconds()).isEqualTo(15);
        assertThat(saved.getPermissions()).isNull();
        assertThat(saved.getTestAt()).isNull();
    }

    @Test
    @DisplayName("Kiểm tra kết nối: đọc được kịch bản → OK + SCRIPT_VIEW; API 06 bị 403 → không có WEBSERVICE_VIEW; lưu quyền dò được")
    void testConnectionPermissions() {
        UssdGatewaySetting s = stored(false);
        when(repo.findById(1L)).thenReturn(Optional.of(s));
        when(gateway.listScripts(any(), isNull(), isNull(), isNull(), eq(1), eq(1)))
                .thenReturn(new UssdGateway.ScriptPage(1, 1, 12, List.of()));
        when(gateway.listWebservices(any())).thenThrow(new UssdException(Kind.FORBIDDEN, 403, "FORBIDDEN", "No permission", null, null));

        UssdGatewayService.TestOutcome r = service().testConnection("admin");

        assertThat(r.code()).isEqualTo(ConnectionTestCode.OK);
        assertThat(r.permissions()).containsExactly("SCRIPT_VIEW");
        assertThat(r.detail()).contains("12 kịch bản").contains("không có quyền xem Webservice");
        assertThat(s.getPermissions()).isEqualTo("SCRIPT_VIEW");
        assertThat(s.getTestOk()).isTrue();
    }

    @Test
    @DisplayName("Kiểm tra kết nối: 401 → AUTH_FAILED, không dò tiếp API 06; sai host → UNKNOWN_HOST")
    void testConnectionFailures() {
        when(repo.findById(1L)).thenReturn(Optional.of(stored(true)));
        when(gateway.listScripts(any(), any(), any(), any(), anyInt(), anyInt()))
                .thenThrow(new UssdException(Kind.UNAUTHORIZED, 401, "UNAUTHORIZED", "Bad credentials", null, "r1"));
        assertThat(service().testConnection("admin").code()).isEqualTo(ConnectionTestCode.AUTH_FAILED);
        verify(gateway, never()).listWebservices(any());

        assertThat(UssdGatewayService.testCode(new UssdException(Kind.UNREACHABLE, null, "UNKNOWN_HOST", "x", null, null)))
                .isEqualTo(ConnectionTestCode.UNKNOWN_HOST);
        assertThat(UssdGatewayService.testCode(new UssdException(Kind.UNREACHABLE, "x"))).isEqualTo(ConnectionTestCode.REFUSED);
    }

    @Test
    @DisplayName("Danh sách kịch bản: page FE từ 0 → USSD từ 1, size kẹp 1..100; wizard chỉ lấy kịch bản đang bật và cần kết nối đang bật")
    void scriptsPaging() {
        when(repo.findById(1L)).thenReturn(Optional.of(stored(true)));
        when(gateway.listScripts(any(), eq("data"), isNull(), eq(2), eq(3), eq(100)))
                .thenReturn(new UssdGateway.ScriptPage(3, 100, 350, List.of(new UssdGateway.ScriptSummary(1, "A", 2, 1))));
        var page = service().scripts(" data ", null, 2, 2, 500);
        assertThat(page.getTotalElements()).isEqualTo(350);
        assertThat(page.getNumber()).isEqualTo(2);

        when(repo.findById(1L)).thenReturn(Optional.of(stored(false)));
        assertThatThrownBy(() -> service().availableScripts(null, 0, 50))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> {
                    assertThat(e.getCode()).isEqualTo(ErrorCode.USSD_NOT_CONFIGURED);
                    assertThat(e.getMessageKey()).isEqualTo("error.USSD_NOT_CONFIGURED.disabled");
                });
    }

    @Test
    @DisplayName("Chi tiết kịch bản: USSD 404 → 404 của UniCampaign; 409 → USSD_REJECTED; mất kết nối → USSD_UNAVAILABLE")
    void scriptErrors() {
        when(repo.findById(1L)).thenReturn(Optional.of(stored(true)));
        when(gateway.getScript(any(), eq(9L))).thenThrow(new UssdException(Kind.NOT_FOUND, 404, "SCRIPT_NOT_FOUND", "nf", null, null));
        assertThatThrownBy(() -> service().script(9, false)).isInstanceOfSatisfying(UniCampaignException.class,
                e -> assertThat(e.getMessageKey()).isEqualTo("error.notFound.ussdScript"));

        assertThat(UssdGatewayService.fail(new UssdException(Kind.REJECTED, 409, "SCRIPT_INACTIVE", "off", null, null)).getCode())
                .isEqualTo(ErrorCode.USSD_REJECTED);
        assertThat(UssdGatewayService.fail(new UssdException(Kind.TIMEOUT, "t")).getCode()).isEqualTo(ErrorCode.USSD_UNAVAILABLE);
        assertThat(UssdGatewayService.fail(new UssdException(Kind.UNAUTHORIZED, "u")).getMessageKey())
                .isEqualTo("error.USSD_UNAVAILABLE.unauthorized");
    }

    @Test
    @DisplayName("Bộ máy gửi tin: chưa cấu hình / đang tắt → problem; bật → target có mật khẩu đã giải mã")
    void engineTarget() {
        when(repo.findById(1L)).thenReturn(Optional.empty());
        assertThat(service().engineTarget().problem()).contains("Chưa cấu hình");
        when(repo.findById(1L)).thenReturn(Optional.of(stored(false)));
        assertThat(service().engineTarget().problem()).contains("đang tắt");
        when(repo.findById(1L)).thenReturn(Optional.of(stored(true)));
        UssdGateway.Target t = service().engineTarget().target();
        assertThat(t.password()).isEqualTo("pw");
        assertThat(t.timeout()).isEqualTo(Duration.ofSeconds(15));
        assertThat(t.toString()).doesNotContain("pw");
    }

    @Test
    @DisplayName("Ghi: USSD 400 có field → 400 VALIDATION_ERROR đúng đường dẫn USSD; tạo mới hết thời gian chờ → createUnknown; 409 → USSD_REJECTED")
    void failWrite() {
        UniCampaignException e = UssdGatewayService.failWrite(new UssdException(Kind.REJECTED, 400, "INVALID_SCRIPT",
                "This state requires content", "states[1].content", "r"), false);
        assertThat(e.getCode()).isEqualTo(ErrorCode.VALIDATION_ERROR);
        assertThat(e.getErrors()).singleElement().satisfies(v -> {
            assertThat(v.field()).isEqualTo("states[1].content");
            assertThat(v.messageKey()).isEqualTo("error.validation.ussdRejected");
            assertThat(v.args()).containsExactly("INVALID_SCRIPT: This state requires content");
        });
        assertThat(UssdGatewayService.failWrite(new UssdException(Kind.TIMEOUT, "t"), true).getMessageKey())
                .isEqualTo("error.USSD_UNAVAILABLE.createUnknown");
        assertThat(UssdGatewayService.failWrite(new UssdException(Kind.TIMEOUT, "t"), false).getMessageKey())
                .isNotEqualTo("error.USSD_UNAVAILABLE.createUnknown");
        assertThat(UssdGatewayService.failWrite(new UssdException(Kind.REJECTED, 409, "SCRIPT_IN_USE",
                "Disable the script before editing its content", null, null), false).getCode()).isEqualTo(ErrorCode.USSD_REJECTED);
    }

    @Test
    @DisplayName("Kịch bản: kiểm tối thiểu tên, loại, khung giờ HH:mm, bước có tên và stateId khác 0 trước khi gọi USSD")
    void validateScript() {
        UssdGateway.ScriptInput bad = new UssdGateway.ScriptInput(" ", 3, 1, List.of(new UssdGateway.Window("8:00", "20:00", 1)),
                List.of(new UssdGateway.StateInput(0, "x", 0, null, "a", null, null),
                        new UssdGateway.StateInput(-2, "", 1, null, "b".repeat(1001), null, null)), null);
        assertThatThrownBy(() -> UssdGatewayService.validateScript(bad)).satisfies(e -> assertThat(fields(e)).containsExactly(
                "name", "pushType", "windows[0]", "states[0].stateId", "states[1].name", "states[1].content", "transitions"));

        when(repo.findById(1L)).thenReturn(Optional.of(stored(true)));
        UssdGateway.ScriptInput ok = new UssdGateway.ScriptInput("Thông báo", 1, 1, List.of(new UssdGateway.Window("08:00", "20:00", 1)),
                List.of(new UssdGateway.StateInput(-1, "Nội dung", 0, null, "Xin chào", null, null)), List.of());
        when(gateway.createScript(any(), eq(ok))).thenReturn(new UssdGateway.ScriptSaveResult(336, 1, 0, List.of()));
        assertThat(service().createScript(ok, "admin").programId()).isEqualTo(336);
    }

    @Test
    @DisplayName("Webservice: SET cần cả username và password; CLEAR chỉ khi sửa; timeout 1..120000; URL http(s)")
    void validateWebservice() {
        UssdGateway.WebserviceInput bad = new UssdGateway.WebserviceInput("A", 1, "ftp://x", 3, null, null, 0, null, null,
                UssdGateway.Credentials.SET, "u", " ");
        assertThatThrownBy(() -> UssdGatewayService.validateWebservice(bad, true)).satisfies(e -> assertThat(fields(e))
                .containsExactly("url", "webserviceType", "timeout", "password"));
        UssdGateway.WebserviceInput clear = new UssdGateway.WebserviceInput("A", 1, "http://x", 1, null, "c", 10, null, null,
                UssdGateway.Credentials.CLEAR, null, null);
        assertThatThrownBy(() -> UssdGatewayService.validateWebservice(clear, true)).satisfies(e -> assertThat(fields(e))
                .containsExactly("credentials"));
        UssdGatewayService.validateWebservice(clear, false);
        assertThat(clear.toString()).doesNotContain("null, null");
    }

    @Test
    @DisplayName("Bật / tắt: status chỉ 0 hoặc 1; USSD 404 → 404 của UniCampaign")
    void statusChanges() {
        assertThatThrownBy(() -> service().setScriptStatus(5, 2, "admin")).satisfies(e -> assertThat(fields(e)).containsExactly("status"));
        when(repo.findById(1L)).thenReturn(Optional.of(stored(true)));
        when(gateway.setWebserviceStatus(any(), eq(9L), eq(0))).thenThrow(new UssdException(Kind.NOT_FOUND, 404, "WS_NOT_FOUND", "nf", null, null));
        assertThatThrownBy(() -> service().setWebserviceStatus(9, 0, "admin")).isInstanceOfSatisfying(UniCampaignException.class,
                e -> assertThat(e.getMessageKey()).isEqualTo("error.notFound.ussdWebservice"));
    }

    @Test
    @DisplayName("programId trong templateId: số nguyên dương; trống / chữ / 0 → null")
    void programIdOf() {
        assertThat(UssdGatewayService.programIdOf(" 10234 ")).isEqualTo(10234L);
        assertThat(UssdGatewayService.programIdOf(null)).isNull();
        assertThat(UssdGatewayService.programIdOf("abc")).isNull();
        assertThat(UssdGatewayService.programIdOf("0")).isNull();
    }

    @Test
    @DisplayName("Gửi thử: số đúng định dạng (856 / +856 / 0 / không mã nước) chuẩn hoá về 856…; sai hoặc nhiều số → lỗi ô isdn")
    void testIsdnFormat() {
        assertThat(UssdGatewayService.testIsdn("8562055551234")).isEqualTo("8562055551234");
        assertThat(UssdGatewayService.testIsdn(" +8562055551234 ")).isEqualTo("8562055551234");
        assertThat(UssdGatewayService.testIsdn("02055551234")).isEqualTo("8562055551234");
        assertThat(UssdGatewayService.testIsdn("2055551234")).isEqualTo("8562055551234");
        assertThat(UssdGatewayService.testIsdn("305551234")).isEqualTo("856305551234");
        for (String bad : List.of("205555123", "20555512345", "4055551234", "8562055551234,8562055551235",
                "2055551234 2055551235", "20 5555 1234", "abc", "+85620555512a")) {
            assertThatThrownBy(() -> UssdGatewayService.testIsdn(bad)).as(bad)
                    .isInstanceOfSatisfying(UniCampaignException.class, e -> {
                        assertThat(fields(e)).containsExactly("isdn");
                        assertThat(e.getErrors().get(0).messageKey()).isEqualTo("error.validation.ussdTestIsdn");
                    });
        }
        assertThatThrownBy(() -> UssdGatewayService.testIsdn("  ")).isInstanceOfSatisfying(UniCampaignException.class,
                e -> assertThat(e.getErrors().get(0).messageKey()).isEqualTo("error.validation.required"));
    }

    // 10:00 giờ Lào
    static final Instant TEN_AM = Instant.parse("2026-12-30T03:00:00Z");
    // 22:30 giờ Lào
    static final Instant NIGHT = Instant.parse("2026-12-30T15:30:00Z");

    static UssdGateway.ScriptDetail detail(long id, int status, boolean full) {
        List<UssdGateway.State> states = full ? List.of(
                new UssdGateway.State(12, "Menu", 2, 1, "1. Dang ky", null, null),
                new UssdGateway.State(11, "Mo dau", 0, 1, "Xin chao", null, 12L),
                new UssdGateway.State(13, "Goi WS", 3, null, null, 121L, null)) : List.of();
        List<UssdGateway.Transition> tr = full ? List.of(new UssdGateway.Transition(12, "1", 13)) : List.of();
        return new UssdGateway.ScriptDetail(id, "Dang ky", 2, status, "Xin chao",
                List.of(new UssdGateway.Window("08:00", "20:00", 1), new UssdGateway.Window("21:00", "23:00", 0)), states, tr);
    }

    static UssdGateway.PushResult inserted(long via) {
        return new UssdGateway.PushResult("UC-TEST", via, "b", 1, 1, 0, List.of(new UssdGateway.PushItem(0, 77L, "INSERTED")));
    }

    @Test
    @DisplayName("Gửi thử trong khung giờ: gửi thẳng kịch bản gốc, campaignId UC-TEST, hạn 1 giờ; sai định dạng thì không gọi USSD")
    void testPushInWindow() {
        assertThatThrownBy(() -> service().testPush(5, "123", null, "admin", TEN_AM)).isInstanceOf(UniCampaignException.class);
        verify(gateway, never()).push(any(), any(), anyLong(), any(), any(), any());

        when(repo.findById(1L)).thenReturn(Optional.of(stored(true)));
        when(gateway.getScript(any(), eq(5L))).thenReturn(detail(5, 1, true));
        when(gateway.push(any(), eq("UC-TEST"), eq(5L), any(), any(), eq(List.of("8562055551234")))).thenReturn(inserted(5));
        var r = service().testPush(5, "02055551234", null, "admin", TEN_AM);
        assertThat(r.result()).isEqualTo("INSERTED");
        assertThat(r.viaCopy()).isFalse();
        assertThat(r.viaProgramId()).isEqualTo(5L);
        assertThat(r.isdnMasked()).isEqualTo("85620xxxxx234");
        assertThat(r.batchId()).startsWith("UCT-5-");
        assertThat(r.expiresAt().toInstant()).isEqualTo(TEN_AM.plus(Duration.ofHours(1)));
        verify(gateway, never()).createScript(any(), any());
    }

    @Test
    @DisplayName("Gửi thử ngoài khung giờ, chưa có bản sao: tạo bản sao [TEST] khung 00:00–23:59 cùng bước / nhánh rồi gửi qua bản sao")
    void testPushCreatesCopy() {
        when(repo.findById(1L)).thenReturn(Optional.of(stored(true)));
        when(gateway.getScript(any(), eq(5L))).thenReturn(detail(5, 1, true));
        when(gateway.listScripts(any(), eq("[TEST] #5"), isNull(), isNull(), eq(1), eq(100)))
                .thenReturn(new UssdGateway.ScriptPage(1, 100, 1, List.of(new UssdGateway.ScriptSummary(50, "[TEST] #50 x Khac", 2, 1))));
        when(gateway.createScript(any(), any())).thenReturn(new UssdGateway.ScriptSaveResult(900, 1, 0, List.of()));
        when(gateway.push(any(), eq("UC-TEST"), eq(900L), any(), any(), any())).thenReturn(inserted(900));

        var r = service().testPush(5, "2055551234", null, "admin", NIGHT);
        assertThat(r.viaCopy()).isTrue();
        assertThat(r.viaProgramId()).isEqualTo(900L);
        assertThat(r.programId()).isEqualTo(5L);
        var captor = org.mockito.ArgumentCaptor.forClass(UssdGateway.ScriptInput.class);
        verify(gateway).createScript(any(), captor.capture());
        UssdGateway.ScriptInput in = captor.getValue();
        assertThat(in.name()).startsWith("[TEST] #5 ").endsWith(" Dang ky");
        assertThat(in.status()).isEqualTo(1);
        assertThat(in.windows()).containsExactly(new UssdGateway.Window("00:00", "23:59", 1));
    }

    @Test
    @DisplayName("Bản sao: bước đánh số âm theo thứ tự stateId gốc, bước mặc định / nhánh / Webservice ánh xạ theo; dấu vân tay bỏ qua tên và khung giờ")
    void copyInputMapping() {
        UssdGateway.ScriptInput in = UssdGatewayService.copyInput(detail(5, 1, true), "P ");
        assertThat(in.states()).extracting(UssdGateway.StateInput::stateId).containsExactly(-1L, -2L, -3L);
        assertThat(in.states().get(0).name()).isEqualTo("Mo dau");
        assertThat(in.states().get(0).defaultNextStep()).isEqualTo(-2L);
        assertThat(in.states().get(2).webserviceId()).isEqualTo(121L);
        assertThat(in.transitions()).containsExactly(new UssdGateway.Transition(-2, "1", -3));
        assertThat(in.name()).isEqualTo("P Dang ky");

        UssdGateway.ScriptDetail a = detail(5, 1, true);
        UssdGateway.ScriptDetail renamed = new UssdGateway.ScriptDetail(7, "Ten khac", 2, 0, "x", List.of(), a.states(), a.transitions());
        assertThat(UssdGatewayService.fingerprint(renamed)).isEqualTo(UssdGatewayService.fingerprint(a)).hasSize(8);
        UssdGateway.ScriptDetail changed = new UssdGateway.ScriptDetail(5, "Dang ky", 2, 1, "x", a.windows(),
                List.of(a.states().get(0), new UssdGateway.State(11, "Mo dau", 0, 1, "Noi dung moi", null, 12L), a.states().get(2)),
                a.transitions());
        assertThat(UssdGatewayService.fingerprint(changed)).isNotEqualTo(UssdGatewayService.fingerprint(a));
    }

    @Test
    @DisplayName("Bản sao đã có: cùng dấu vân tay và đang bật → dùng lại; nội dung gốc đổi → tắt bản sao, ghi đè rồi gửi")
    void testPushReusesOrUpdatesCopy() {
        when(repo.findById(1L)).thenReturn(Optional.of(stored(true)));
        UssdGateway.ScriptDetail d = detail(5, 1, true);
        when(gateway.getScript(any(), eq(5L))).thenReturn(d);
        String fp = UssdGatewayService.fingerprint(d);
        when(gateway.listScripts(any(), eq("[TEST] #5"), isNull(), isNull(), eq(1), eq(100)))
                .thenReturn(new UssdGateway.ScriptPage(1, 100, 1, List.of(new UssdGateway.ScriptSummary(900, "[TEST] #5 " + fp + " Dang ky", 2, 1))))
                .thenReturn(new UssdGateway.ScriptPage(1, 100, 1, List.of(new UssdGateway.ScriptSummary(900, "[TEST] #5 0000abcd Dang ky", 2, 1))));
        when(gateway.push(any(), any(), eq(900L), any(), any(), any())).thenReturn(inserted(900));

        assertThat(service().testPush(5, "2055551234", null, "admin", NIGHT).viaProgramId()).isEqualTo(900L);
        verify(gateway, never()).updateScript(any(), anyLong(), any());

        when(gateway.setScriptStatus(any(), eq(900L), eq(0))).thenReturn(new UssdGateway.ScriptSaveResult(900, 0, 0, List.of()));
        when(gateway.updateScript(any(), eq(900L), any())).thenReturn(new UssdGateway.ScriptSaveResult(900, 1, 0, List.of()));
        assertThat(service().testPush(5, "2055551234", null, "admin", NIGHT).viaProgramId()).isEqualTo(900L);
        verify(gateway).setScriptStatus(any(), eq(900L), eq(0));
        verify(gateway).updateScript(any(), eq(900L), any());
        verify(gateway, never()).createScript(any(), any());
    }

    @Test
    @DisplayName("Gửi thử: kịch bản tắt → lỗi; ngoài giờ mà tài khoản chỉ xem được bản xem trước (thiếu SCRIPT_ADMIN) → báo cần quyền, không gửi")
    void testPushRefusals() {
        when(repo.findById(1L)).thenReturn(Optional.of(stored(true)));
        when(gateway.getScript(any(), eq(5L))).thenReturn(detail(5, 0, true));
        assertThatThrownBy(() -> service().testPush(5, "2055551234", null, "admin", TEN_AM))
                .isInstanceOfSatisfying(UniCampaignException.class,
                        e -> assertThat(e.getMessageKey()).isEqualTo("error.USSD_REJECTED.testScriptDisabled"));

        when(gateway.getScript(any(), eq(6L))).thenReturn(detail(6, 1, false));
        assertThatThrownBy(() -> service().testPush(6, "2055551234", null, "admin", NIGHT))
                .isInstanceOfSatisfying(UniCampaignException.class,
                        e -> assertThat(e.getMessageKey()).isEqualTo("error.USSD_UNAVAILABLE.testNeedsScriptAdmin"));
        verify(gateway, never()).push(any(), any(), anyLong(), any(), any(), any());

        when(repo.findById(1L)).thenReturn(Optional.of(stored(false)));
        assertThatThrownBy(() -> service().testPush(5, "2055551234", null, "admin", TEN_AM))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> assertThat(e.getCode()).isEqualTo(ErrorCode.USSD_NOT_CONFIGURED));
    }

    @Test
    @DisplayName("Khung giờ: chỉ khung đang bật, tính cả phút kết thúc")
    void windowOpen() {
        var w = List.of(new UssdGateway.Window("08:00", "20:00", 1), new UssdGateway.Window("21:00", "23:00", 0));
        assertThat(UssdGatewayService.windowOpen(w, TEN_AM)).isTrue();
        assertThat(UssdGatewayService.windowOpen(w, Instant.parse("2026-12-30T13:00:59Z"))).isTrue();
        assertThat(UssdGatewayService.windowOpen(w, Instant.parse("2026-12-30T13:01:00Z"))).isFalse();
        assertThat(UssdGatewayService.windowOpen(w, NIGHT)).isFalse();
        assertThat(UssdGatewayService.windowOpen(null, TEN_AM)).isFalse();
    }

    @Test
    @DisplayName("Gửi thử: cùng requestKey → cùng batchId (USSD trả DUPLICATE, không push lại); requestKey sai dạng → lỗi, không gọi USSD")
    void testPushRequestKey() {
        assertThatThrownBy(() -> service().testPush(5, "2055551234", "bad key!", "admin", TEN_AM))
                .isInstanceOfSatisfying(UniCampaignException.class, e -> assertThat(fields(e)).containsExactly("requestKey"));
        verify(gateway, never()).push(any(), any(), anyLong(), any(), any(), any());

        when(repo.findById(1L)).thenReturn(Optional.of(stored(true)));
        when(gateway.getScript(any(), eq(5L))).thenReturn(detail(5, 1, true));
        String key = "3f6c1a52-8b1e-4c7a-9d0e-2a4b6c8d0e1f";
        when(gateway.push(any(), eq("UC-TEST"), eq(5L), eq("UCT-5-" + key), any(), any()))
                .thenReturn(inserted(5))
                .thenReturn(new UssdGateway.PushResult("UC-TEST", 5, "UCT-5-" + key, 1, 0, 1, List.of(new UssdGateway.PushItem(0, 77L, "DUPLICATE"))));
        assertThat(service().testPush(5, "2055551234", key, "admin", TEN_AM).result()).isEqualTo("INSERTED");
        var again = service().testPush(5, "2055551234", " " + key + " ", "admin", TEN_AM);
        assertThat(again.result()).isEqualTo("DUPLICATE");
        assertThat(again.queueId()).isEqualTo(77L);
    }

    @Test
    @DisplayName("Ô chọn kịch bản của wizard ẩn bản sao [TEST]")
    void availableHidesTestCopies() {
        when(repo.findById(1L)).thenReturn(Optional.of(stored(true)));
        when(gateway.listScripts(any(), isNull(), eq(1), isNull(), eq(1), eq(50))).thenReturn(new UssdGateway.ScriptPage(1, 50, 2, List.of(
                new UssdGateway.ScriptSummary(5, "Dang ky", 2, 1), new UssdGateway.ScriptSummary(900, "[TEST] #5 abcd1234 Dang ky", 2, 1))));
        var page = service().availableScripts(null, 0, 50);
        assertThat(page.getContent()).extracting(UssdGateway.ScriptSummary::programId).containsExactly(5L);
        assertThat(page.getTotalElements()).isEqualTo(1);
    }
}
