package com.unitel.unicampaign.domain.settings;

import com.unitel.unicampaign.domain.campaign.CampaignEnums.Channel;
import com.unitel.unicampaign.domain.campaign.CampaignSendStore;
import com.unitel.unicampaign.domain.campaign.CampaignService;
import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.FieldViolation;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.common.SecretCipher;
import com.unitel.unicampaign.domain.settings.SenderNumberService.GatewayInput;
import com.unitel.unicampaign.domain.settings.SenderNumberService.PolicyInput;
import com.unitel.unicampaign.domain.settings.SenderNumberService.SenderInput;
import com.unitel.unicampaign.domain.settings.SenderNumberService.WhatsAppInput;
import com.unitel.unicampaign.domain.workspace.Workspace;
import com.unitel.unicampaign.domain.workspace.WorkspaceRepository;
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

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class SenderNumberServiceTest {

    @Mock
    SenderNumberRepository repo;
    @Mock
    WorkspaceRepository workspaceRepo;
    @Mock
    CampaignService campaignService;
    @Mock
    ConnectionProbe probe;
    @Mock
    MtGateway mtGateway;
    @Mock
    WhatsAppProbe whatsAppProbe;
    @Mock
    WhatsAppGateway whatsApp;
    @Mock
    CampaignSendStore sends;

    final SecretCipher cipher = new SecretCipher("test-secrets-key-0123456789abcdef", "");
    SenderNumberService service;

    @BeforeEach
    void setUp() {
        service = new SenderNumberService(repo, workspaceRepo, campaignService, cipher, probe, mtGateway, whatsAppProbe, sends, whatsApp);
        when(repo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(workspaceRepo.findAllById(anyIterable())).thenAnswer(inv -> {
            List<Workspace> out = new java.util.ArrayList<>();
            for (Object id : (Iterable<?>) inv.getArgument(0)) {
                if ((Long) id < 100) {
                    Workspace w = new Workspace();
                    w.setId((Long) id);
                    out.add(w);
                }
            }
            return out;
        });
    }

    private static SenderInput input(String code, SenderKind kind, String channel, GatewayInput gw, PolicyInput p) {
        return new SenderInput(code, kind, "mô tả", true, channel, true, List.of(), gw, WhatsAppInput.NONE, p);
    }

    private static SenderInput whatsapp(String code, WhatsAppInput wa) {
        return new SenderInput(code, null, "brand", true, "WHATSAPP", true, List.of(), smpp("pw"), wa, PolicyInput.INHERIT);
    }

    private static GatewayInput smpp(String password) {
        return new GatewayInput("SMPP", "smsc.local", 2775, "CMT", null, "unicamp", password, false, 50, null, null, null);
    }

    private static GatewayInput soap(String password) {
        return new GatewayInput("SOAP", null, null, null, "http://gw.local/vasp/Service.asmx", "unicamp", password, false,
                null, "camp", null, null);
    }

    private static List<String> fields(Throwable e) {
        return ((UniCampaignException) e).getErrors().stream().map(FieldViolation::field).toList();
    }

    private static List<String> keys(Throwable e) {
        return ((UniCampaignException) e).getErrors().stream().map(FieldViolation::messageKey).toList();
    }

    private static SenderNumber existing(long id, String code) {
        SenderNumber s = new SenderNumber();
        s.setId(id);
        s.setCode(code);
        s.setKind(SenderKind.SHORTCODE);
        s.setEnabled(true);
        s.setCreatedAt(Instant.now());
        return s;
    }

    @Nested
    @DisplayName("Tạo / sửa — cấu hình hợp lệ")
    class Valid {

        @Test
        @DisplayName("SMPP: cắt khoảng trắng nhưng giữ hoa thường của mã (SMSC phân biệt), lưu kênh, mã hoá mật khẩu")
        void createSmpp() {
            SenderNumber s = service.create(input(" Unitel_x ", SenderKind.SHORTCODE, " sms ", smpp("pw123"),
                    new PolicyInput(2, 15, true, "21:30", "07:00", 1000L)), "superadmin");

            assertThat(s.getCode()).isEqualTo("Unitel_x");
            assertThat(s.getChannel()).isEqualTo(Channel.SMS);
            assertThat(s.getGwProtocol()).isEqualTo(GatewayProtocol.SMPP);
            assertThat(s.getGwPasswordEnc()).startsWith("v1:").doesNotContain("pw123");
            assertThat(cipher.decrypt(s.getGwPasswordEnc())).isEqualTo("pw123");
            assertThat(s.getRetryMax()).isEqualTo(2);
            assertThat(s.getSilentFrom()).isEqualTo("21:30");
            assertThat(s.getDailyLimit()).isEqualTo(1000L);
            assertThat(s.getCreatedBy()).isEqualTo("superadmin");
        }

        @Test
        @DisplayName("SMPP: nhận mật khẩu dài hơn 8 ký tự của chuẩn 3.4 (SMSC Unitel cấp mật khẩu dài)")
        void smppPasswordLongerThanSpec() {
            String pw = "abcdefg@2099";
            SenderNumber s = service.create(input("UNITEL", SenderKind.BRANDNAME, "SMS", smpp(pw),
                    PolicyInput.INHERIT), "superadmin");
            assertThat(cipher.decrypt(s.getGwPasswordEnc())).isEqualTo(pw);

            String max = "p".repeat(SenderNumberService.SMPP_PASSWORD_MAX);
            SenderNumber t = service.create(input("UNITEL2", SenderKind.BRANDNAME, "SMS", smpp(max),
                    PolicyInput.INHERIT), "superadmin");
            assertThat(cipher.decrypt(t.getGwPasswordEnc())).isEqualTo(max);
        }

        @Test
        @DisplayName("phạm vi giới hạn: lưu đúng danh sách workspace")
        void scopedWorkspaces() {
            SenderInput in = new SenderInput("BRAND", SenderKind.BRANDNAME, null, true, "SMS", false,
                    List.of(1L, 2L), GatewayInput.NONE, WhatsAppInput.NONE, PolicyInput.INHERIT);
            SenderNumber s = service.create(in, "superadmin");
            assertThat(s.isAllWorkspaces()).isFalse();
            assertThat(s.getWorkspaceIds()).containsExactlyInAnyOrder(1L, 2L);
            assertThat(s.allowedFor(1L)).isTrue();
            assertThat(s.allowedFor(3L)).isFalse();
        }

        @Test
        @DisplayName("sửa: bỏ trống mật khẩu = giữ; clearPassword = xoá; đổi endpoint xoá kết quả kiểm tra cũ")
        void passwordSemantics() {
            SenderNumber s = existing(1, "118");
            s.setGwProtocol(GatewayProtocol.SMPP);
            s.setGwHost("smsc.local");
            s.setGwPort(2775);
            s.setGwUsername("unicamp");
            s.setGwPasswordEnc(cipher.encrypt("old"));
            s.setGwTestAt(Instant.now());
            s.setGwTestOk(true);
            s.setGwTestCode(ConnectionTestCode.OK);
            when(repo.findById(1L)).thenReturn(Optional.of(s));

            service.update(1, input("118", SenderKind.SHORTCODE, "SMS", smpp(null), PolicyInput.INHERIT), "a");
            assertThat(cipher.decrypt(s.getGwPasswordEnc())).isEqualTo("old");
            assertThat(s.getGwTestCode()).as("cùng endpoint, giữ kết quả kiểm tra").isEqualTo(ConnectionTestCode.OK);

            service.update(1, input("118", SenderKind.SHORTCODE, "SMS",
                    new GatewayInput("SMPP", "smsc2.local", 2775, null, null, "unicamp", "", false, null, null, null, null),
                    PolicyInput.INHERIT), "a");
            assertThat(s.getGwHost()).isEqualTo("smsc2.local");
            assertThat(s.getGwTestCode()).as("đổi host → kết quả cũ không còn đúng").isNull();
            assertThat(cipher.decrypt(s.getGwPasswordEnc())).isEqualTo("old");

            service.update(1, input("118", SenderKind.SHORTCODE, "SMS",
                    new GatewayInput("SMPP", "smsc2.local", 2775, null, null, "unicamp", null, true, null, null, null, null),
                    PolicyInput.INHERIT), "a");
            assertThat(s.getGwPasswordEnc()).isNull();
        }

        @Test
        @DisplayName("protocol NONE xoá sạch cấu hình kết nối; policy null = theo chung")
        void noneClearsGateway() {
            SenderNumber s = existing(1, "209");
            s.setGwProtocol(GatewayProtocol.HTTP);
            s.setGwUrl("https://gw.local/send");
            s.setGwPasswordEnc(cipher.encrypt("token"));
            s.setGwTps(10);
            s.setRetryMax(5);
            when(repo.findById(1L)).thenReturn(Optional.of(s));

            service.update(1, input("209", SenderKind.SHORTCODE, "SMS", GatewayInput.NONE, PolicyInput.INHERIT), "a");

            assertThat(s.getGwProtocol()).isNull();
            assertThat(s.getGwUrl()).isNull();
            assertThat(s.getGwPasswordEnc()).isNull();
            assertThat(s.getGwTps()).isNull();
            assertThat(s.hasPolicyOverride()).isFalse();
        }

        @Test
        @DisplayName("SOAP sendMT: lưu URL / tài khoản / ServiceId / SessionId / Status, mã hoá mật khẩu; đổi sang SMPP thì bỏ phần SOAP")
        void soapGateway() {
            SenderNumber s = service.create(input("Unitel", SenderKind.BRANDNAME, "SMS", soap("p@ss"),
                    PolicyInput.INHERIT), "superadmin");
            assertThat(s.getGwProtocol()).isEqualTo(GatewayProtocol.SOAP);
            assertThat(s.getGwUrl()).isEqualTo("http://gw.local/vasp/Service.asmx");
            assertThat(s.getGwUsername()).isEqualTo("unicamp");
            assertThat(s.getGwServiceId()).isEqualTo("camp");
            assertThat(s.getGwSessionId()).as("bỏ trống SessionId → 0 như request mẫu").isEqualTo("0");
            assertThat(s.getGwMtStatus()).as("bỏ trống Status → 1 như request mẫu").isEqualTo("1");
            assertThat(s.getGwHost()).isNull();
            assertThat(cipher.decrypt(s.getGwPasswordEnc())).isEqualTo("p@ss");

            s.setId(5L);
            s.setGwTestCode(ConnectionTestCode.OK);
            when(repo.findById(5L)).thenReturn(Optional.of(s));
            service.update(5, input("Unitel", SenderKind.BRANDNAME, "SMS",
                    new GatewayInput("SOAP", null, null, null, "http://gw.local/vasp/Service.asmx", "unicamp", null, false,
                            null, "camp", " 12 ", "2"), PolicyInput.INHERIT), "a");
            assertThat(s.getGwSessionId()).isEqualTo("12");
            assertThat(s.getGwMtStatus()).isEqualTo("2");
            assertThat(s.getGwTestCode()).as("SessionId / Status không thuộc kết nối → giữ kết quả kiểm tra")
                    .isEqualTo(ConnectionTestCode.OK);

            service.update(5, input("Unitel", SenderKind.BRANDNAME, "SMS",
                    new GatewayInput("SOAP", null, null, null, "http://gw.local/vasp/Service.asmx", "unicamp", null, false,
                            null, "camp2", null, null), PolicyInput.INHERIT), "a");
            assertThat(s.getGwServiceId()).isEqualTo("camp2");
            assertThat(s.getGwTestCode()).as("đổi ServiceId → kết quả kiểm tra cũ không còn đúng").isNull();

            service.update(5, input("Unitel", SenderKind.BRANDNAME, "SMS", smpp(null), PolicyInput.INHERIT), "a");
            assertThat(s.getGwUrl()).isNull();
            assertThat(s.getGwServiceId()).isNull();
            assertThat(s.getGwSessionId()).isNull();
            assertThat(s.getGwMtStatus()).isNull();
            assertThat(s.getGwHost()).isEqualTo("smsc.local");
        }

        @Test
        @DisplayName("USSD: luôn đầu số ngắn, bỏ qua kết nối gateway gửi kèm")
        void ussdIsShortcodeWithoutGateway() {
            SenderNumber s = service.create(input("1555", SenderKind.BRANDNAME, "USSD", smpp("pw"), PolicyInput.INHERIT), "a");
            assertThat(s.getChannel()).isEqualTo(Channel.USSD);
            assertThat(s.getKind()).isEqualTo(SenderKind.SHORTCODE);
            assertThat(s.getGwProtocol()).isNull();
            assertThat(s.getGwPasswordEnc()).isNull();
        }

        @Test
        @DisplayName("sửa: kênh cố định sau khi tạo — gửi kênh khác vẫn giữ kênh đã lưu")
        void channelFixedOnUpdate() {
            SenderNumber s = existing(1, "118");
            when(repo.findById(1L)).thenReturn(Optional.of(s));
            service.update(1, input("118", SenderKind.SHORTCODE, "USSD", GatewayInput.NONE, PolicyInput.INHERIT), "a");
            assertThat(s.getChannel()).isEqualTo(Channel.SMS);
        }

        @Test
        @DisplayName("cùng một mã được có ở kênh khác — trùng mã chỉ xét trong cùng kênh")
        void sameCodeOtherChannel() {
            when(repo.existsByChannelAndCodeIgnoreCase(Channel.SMS, "118")).thenReturn(true);
            SenderNumber s = service.create(input("118", null, "USSD", GatewayInput.NONE, PolicyInput.INHERIT), "a");
            assertThat(s.getChannel()).isEqualTo(Channel.USSD);
        }
    }

    @Nested
    @DisplayName("WhatsApp — ADA WhatsApp Business API")
    class WhatsApp {

        @Test
        @DisplayName("tạo: luôn brand, mã hoá mật khẩu ADA, địa chỉ mặc định theo tài liệu ADA, bỏ qua gateway SMS gửi kèm")
        void create() {
            SenderNumber s = service.create(whatsapp("Unitel",
                    new WhatsAppInput(null, " ops@example.com ", "p@ss word", false, " 8562055551234 ", "987654321")), "a");
            assertThat(s.getChannel()).isEqualTo(Channel.WHATSAPP);
            assertThat(s.getKind()).isEqualTo(SenderKind.BRANDNAME);
            assertThat(s.getWaApiUrl()).isEqualTo("https://bizmsgapi.ada-asia.com/prod");
            assertThat(s.getWaEmail()).isEqualTo("ops@example.com");
            assertThat(s.getWaFromNumber()).isEqualTo("8562055551234");
            assertThat(s.getWaBusinessAccountId()).isEqualTo("987654321");
            assertThat(s.getWaPasswordEnc()).startsWith("v1:").doesNotContain("p@ss");
            assertThat(cipher.decrypt(s.getWaPasswordEnc())).as("mật khẩu giữ nguyên ký tự").isEqualTo("p@ss word");
            assertThat(s.getGwProtocol()).isNull();
            assertThat(s.getGwPasswordEnc()).isNull();
        }

        @Test
        @DisplayName("bỏ trống mọi trường = chưa cấu hình kết nối (hợp lệ)")
        void blankIsNotConfigured() {
            SenderNumber s = service.create(whatsapp("Unitel", WhatsAppInput.NONE), "a");
            assertThat(s.getWaApiUrl()).isNull();
            assertThat(s.getWaEmail()).isNull();
            assertThat(s.getWaPasswordEnc()).isNull();
            assertThat(s.getWaFromNumber()).isNull();
        }

        @Test
        @DisplayName("email sai, thiếu mật khẩu, số gửi đi / WABA ID sai, URL sai → 400; chỉ có WABA ID → thiếu email / mật khẩu / số")
        void invalid() {
            assertThatThrownBy(() -> service.create(whatsapp("Unitel",
                    new WhatsAppInput("ftp://ada", "not-an-email", null, false, "02055", "x9")), "a"))
                    .satisfies(e -> assertThat(fields(e)).containsExactlyInAnyOrder("whatsapp.apiUrl", "whatsapp.email",
                            "whatsapp.password", "whatsapp.fromNumber", "whatsapp.businessAccountId"));
            assertThatThrownBy(() -> service.create(whatsapp("Unitel",
                    new WhatsAppInput(null, null, null, false, null, "99")), "a"))
                    .satisfies(e -> assertThat(fields(e)).containsExactlyInAnyOrder("whatsapp.email",
                            "whatsapp.password", "whatsapp.fromNumber"));
            assertThatThrownBy(() -> service.create(whatsapp("Unitel",
                    new WhatsAppInput(null, "ops@example.com", "a\u0001b", false, "8562055551234", null)), "a"))
                    .satisfies(e -> assertThat(fields(e)).containsExactly("whatsapp.password"));
        }

        @Test
        @DisplayName("sửa: mật khẩu trống = giữ; đổi email xoá kết quả kiểm tra, đổi số gửi / WABA ID thì giữ; clearPassword → thiếu mật khẩu")
        void passwordSemantics() {
            SenderNumber s = existing(3, "Unitel");
            s.setChannel(Channel.WHATSAPP);
            s.setKind(SenderKind.BRANDNAME);
            s.setWaApiUrl("https://bizmsgapi.ada-asia.com/prod");
            s.setWaEmail("ops@example.com");
            s.setWaFromNumber("8562055551234");
            s.setWaPasswordEnc(cipher.encrypt("old"));
            s.setGwTestAt(Instant.now());
            s.setGwTestCode(ConnectionTestCode.OK);
            when(repo.findById(3L)).thenReturn(Optional.of(s));

            service.update(3, whatsapp("Unitel",
                    new WhatsAppInput(null, "ops@example.com", "", false, "8562055559999", "555")), "a");
            assertThat(cipher.decrypt(s.getWaPasswordEnc())).isEqualTo("old");
            assertThat(s.getWaFromNumber()).isEqualTo("8562055559999");
            assertThat(s.getWaBusinessAccountId()).isEqualTo("555");
            assertThat(s.getGwTestCode()).as("số gửi / WABA ID không dùng khi đăng nhập → giữ kết quả")
                    .isEqualTo(ConnectionTestCode.OK);

            service.update(3, whatsapp("Unitel",
                    new WhatsAppInput(null, "admin@example.com", null, false, "8562055559999", null)), "a");
            assertThat(s.getWaEmail()).isEqualTo("admin@example.com");
            assertThat(s.getGwTestCode()).as("đổi email → kết quả cũ không còn đúng").isNull();

            assertThatThrownBy(() -> service.update(3, whatsapp("Unitel",
                    new WhatsAppInput(null, "admin@example.com", null, true, "8562055559999", null)), "a"))
                    .satisfies(e -> assertThat(fields(e)).containsExactly("whatsapp.password"));

            service.update(3, whatsapp("Unitel", WhatsAppInput.NONE), "a");
            assertThat(s.getWaEmail()).as("bỏ trống hết → gỡ cấu hình").isNull();
            assertThat(s.getWaApiUrl()).isNull();
            assertThat(s.getWaFromNumber()).isNull();
            assertThat(s.getWaPasswordEnc()).isNull();
        }

        @Test
        @DisplayName("kiểm tra kết nối: đăng nhập ADA bằng mật khẩu đã giải mã, lưu kết quả; chưa cấu hình → 400")
        void testConnection() {
            SenderNumber s = existing(3, "Unitel");
            s.setChannel(Channel.WHATSAPP);
            when(repo.findById(3L)).thenReturn(Optional.of(s));
            assertThatThrownBy(() -> service.testConnection(3, "a"))
                    .satisfies(e -> assertThat(keys(e)).containsExactly("error.validation.whatsappNotConfigured"));

            s.setWaEmail("ops@example.com");
            s.setWaPasswordEnc(cipher.encrypt("secret"));
            when(whatsAppProbe.probe(any())).thenReturn(new ConnectionProbe.Result(ConnectionTestCode.OK,
                    "Đăng nhập ADA thành công", 80L));

            var out = service.testConnection(3, "a");

            ArgumentCaptor<WhatsAppProbe.Target> target = ArgumentCaptor.forClass(WhatsAppProbe.Target.class);
            verify(whatsAppProbe).probe(target.capture());
            assertThat(target.getValue().password()).isEqualTo("secret");
            assertThat(target.getValue().email()).isEqualTo("ops@example.com");
            assertThat(target.getValue().apiUrl()).as("chưa lưu địa chỉ → mặc định").isEqualTo("https://bizmsgapi.ada-asia.com/prod");
            assertThat(target.getValue().toString()).doesNotContain("secret");
            assertThat(out.ok()).isTrue();
            assertThat(s.getGwTestCode()).isEqualTo(ConnectionTestCode.OK);
            verify(probe, never()).probe(any());
        }
    }

    @Nested
    @DisplayName("Tạo / sửa — dữ liệu sai")
    class Invalid {

        @Test
        @DisplayName("SMS thiếu loại đầu số; phạm vi giới hạn cần workspace")
        void kindAndScope() {
            SenderInput in = new SenderInput("BRAND", null, null, true, "SMS", false,
                    List.of(), GatewayInput.NONE, WhatsAppInput.NONE, PolicyInput.INHERIT);
            assertThatThrownBy(() -> service.create(in, "a"))
                    .satisfies(e -> {
                        assertThat(fields(e)).contains("kind");
                        assertThat(keys(e)).contains("error.validation.workspacesRequired");
                    });
        }

        @Test
        @DisplayName("thiếu kênh / kênh không hỗ trợ / workspace không tồn tại")
        void badChannelsAndWorkspaces() {
            assertThatThrownBy(() -> service.create(input("118", SenderKind.SHORTCODE, null, GatewayInput.NONE,
                    PolicyInput.INHERIT), "a")).satisfies(e -> assertThat(keys(e)).contains("error.validation.channelRequired"));
            assertThatThrownBy(() -> service.create(input("118", SenderKind.SHORTCODE, "EMAIL", GatewayInput.NONE,
                    PolicyInput.INHERIT), "a")).satisfies(e -> assertThat(fields(e)).contains("channel"));
            SenderInput unknownWs = new SenderInput("118", SenderKind.SHORTCODE, null, true, "SMS", false,
                    List.of(1L, 999L), GatewayInput.NONE, WhatsAppInput.NONE, PolicyInput.INHERIT);
            assertThatThrownBy(() -> service.create(unknownWs, "a")).satisfies(e -> assertThat(fields(e)).contains("workspaceIds"));
        }

        @Test
        @DisplayName("SMPP thiếu host / port / system_id, mật khẩu > 64 ký tự; HTTP URL sai")
        void gatewayFields() {
            GatewayInput bad = new GatewayInput("SMPP", null, 70000, null, null, null, "x".repeat(65), false, 0, null, null, null);
            assertThatThrownBy(() -> service.create(input("118", SenderKind.SHORTCODE, "SMS", bad,
                    PolicyInput.INHERIT), "a"))
                    .satisfies(e -> assertThat(fields(e)).contains("gateway.host", "gateway.port", "gateway.username",
                            "gateway.password", "gateway.tps"));
            GatewayInput http = new GatewayInput("HTTP", null, null, null, "ftp://gw.local", null, null, false, null, null, null, null);
            assertThatThrownBy(() -> service.create(input("118", SenderKind.SHORTCODE, "SMS", http,
                    PolicyInput.INHERIT), "a"))
                    .satisfies(e -> assertThat(keys(e)).contains("error.validation.urlInvalid"));
            GatewayInput proto = new GatewayInput("FTP", null, null, null, null, null, null, false, null, null, null, null);
            assertThatThrownBy(() -> service.create(input("118", SenderKind.SHORTCODE, "SMS", proto,
                    PolicyInput.INHERIT), "a"))
                    .satisfies(e -> assertThat(fields(e)).contains("gateway.protocol"));
        }

        @Test
        @DisplayName("SOAP thiếu URL / tài khoản / ServiceId; URL sai; mật khẩu có ký tự điều khiển; SessionId / Status không phải số")
        void soapFields() {
            GatewayInput empty = new GatewayInput("SOAP", null, null, null, null, null, null, false, null, null, null, null);
            assertThatThrownBy(() -> service.create(input("Unitel", SenderKind.BRANDNAME, "SMS", empty,
                    PolicyInput.INHERIT), "a"))
                    .satisfies(e -> assertThat(fields(e)).contains("gateway.url", "gateway.username", "gateway.serviceId"));
            GatewayInput bad = new GatewayInput("SOAP", null, null, null, "smsgw.example:9000/vasp", "u", "a\nb", false,
                    null, "x".repeat(65), "abc", "-1");
            assertThatThrownBy(() -> service.create(input("Unitel", SenderKind.BRANDNAME, "SMS", bad,
                    PolicyInput.INHERIT), "a"))
                    .satisfies(e -> {
                        assertThat(keys(e)).contains("error.validation.urlInvalid");
                        assertThat(fields(e)).contains("gateway.serviceId", "gateway.password", "gateway.sessionId",
                                "gateway.mtStatus");
                        assertThat(keys(e)).contains("error.validation.digitsOnly");
                    });
        }

        @Test
        @DisplayName("chính sách: khung giờ riêng cần HH:mm, retry / giới hạn ngoài khoảng")
        void policyFields() {
            PolicyInput p = new PolicyInput(11, 0, true, "25:00", null, 0L);
            assertThatThrownBy(() -> service.create(input("118", SenderKind.SHORTCODE, "SMS", GatewayInput.NONE, p), "a"))
                    .satisfies(e -> assertThat(fields(e)).contains("policy.retryMaxAttempts", "policy.retryIntervalMinutes",
                            "policy.silentFrom", "policy.silentTo", "policy.dailyLimit"));
        }

        @Test
        @DisplayName("trùng mã → 409 SENDER_CODE_DUPLICATE")
        void duplicate() {
            when(repo.existsByChannelAndCodeIgnoreCase(Channel.SMS, "118")).thenReturn(true);
            assertThatThrownBy(() -> service.create(input("118", SenderKind.SHORTCODE, "SMS", GatewayInput.NONE,
                    PolicyInput.INHERIT), "a"))
                    .isInstanceOfSatisfying(UniCampaignException.class,
                            e -> assertThat(e.getCode()).isEqualTo(ErrorCode.SENDER_CODE_DUPLICATE));
        }

        @Test
        @DisplayName("mã chỉ khác hoa thường với mã đã có (Unitel / UNITEL) vẫn là trùng — so không phân biệt hoa thường")
        void duplicateIgnoringCase() {
            when(repo.existsByChannelAndCodeIgnoreCaseAndIdNot(Channel.SMS, "Unitel", 2L)).thenReturn(true);
            when(repo.findById(2L)).thenReturn(Optional.of(existing(2, "Unitel_old")));
            assertThatThrownBy(() -> service.update(2, input("Unitel", SenderKind.BRANDNAME, "SMS", GatewayInput.NONE,
                    PolicyInput.INHERIT), "a"))
                    .isInstanceOfSatisfying(UniCampaignException.class,
                            e -> assertThat(e.getCode()).isEqualTo(ErrorCode.SENDER_CODE_DUPLICATE));
        }
    }

    @Nested
    @DisplayName("Xoá đầu số")
    class Delete {

        @Test
        @DisplayName("không còn chiến dịch nào dùng → xoá")
        void deletesWhenUnused() {
            SenderNumber s = existing(7, "209");
            when(repo.findById(7L)).thenReturn(Optional.of(s));
            when(campaignService.codesUsingSender("209", Channel.SMS)).thenReturn(List.of());

            assertThat(service.delete(7, "superadmin")).isSameAs(s);
            verify(repo).delete(s);
        }

        @Test
        @DisplayName("chiến dịch chưa kết thúc đang dùng → 409 SENDER_IN_USE, nêu tối đa 5 mã")
        void blockedWhenInUse() {
            when(repo.findById(1L)).thenReturn(Optional.of(existing(1, "118")));
            when(campaignService.codesUsingSender("118", Channel.SMS))
                    .thenReturn(List.of("CP01", "CP02", "CP03", "CP04", "CP05", "CP06", "CP07"));

            assertThatThrownBy(() -> service.delete(1, "superadmin"))
                    .isInstanceOfSatisfying(UniCampaignException.class, e -> {
                        assertThat(e.getCode()).isEqualTo(ErrorCode.SENDER_IN_USE);
                        assertThat(e.getArgs()).containsExactly("CP01, CP02, CP03, CP04, CP05 (+2)");
                    });
            verify(repo, never()).delete(any());
        }

        @Test
        @DisplayName("không tồn tại → 404")
        void notFound() {
            when(repo.findById(99L)).thenReturn(Optional.empty());
            assertThatThrownBy(() -> service.delete(99, "superadmin"))
                    .isInstanceOfSatisfying(UniCampaignException.class, e -> assertThat(e.getCode()).isEqualTo(ErrorCode.NOT_FOUND));
        }
    }

    @Nested
    @DisplayName("Kiểm tra kết nối / đầu số dùng được")
    class TestAndAvailable {

        @Test
        @DisplayName("chưa cấu hình kết nối → 400 VALIDATION_ERROR, không gọi ra mạng")
        void notConfigured() {
            when(repo.findById(1L)).thenReturn(Optional.of(existing(1, "UNITEL")));
            assertThatThrownBy(() -> service.testConnection(1, "a"))
                    .satisfies(e -> assertThat(fields(e)).containsExactly("gateway.protocol"));
            verify(probe, never()).probe(any());
        }

        @Test
        @DisplayName("gọi probe với mật khẩu đã giải mã và lưu kết quả vào đầu số")
        void probesWithDecryptedPassword() {
            SenderNumber s = existing(1, "118");
            s.setGwProtocol(GatewayProtocol.SMPP);
            s.setGwHost("smsc.local");
            s.setGwPort(2775);
            s.setGwUsername("unicamp");
            s.setGwPasswordEnc(cipher.encrypt("secret"));
            when(repo.findById(1L)).thenReturn(Optional.of(s));
            when(probe.probe(any())).thenReturn(new ConnectionProbe.Result(ConnectionTestCode.AUTH_FAILED, "Sai mật khẩu", 12L));

            var out = service.testConnection(1, "a");

            ArgumentCaptor<ConnectionProbe.Target> target = ArgumentCaptor.forClass(ConnectionProbe.Target.class);
            verify(probe).probe(target.capture());
            assertThat(target.getValue().password()).isEqualTo("secret");
            assertThat(target.getValue().toString()).doesNotContain("secret");
            assertThat(out.ok()).isFalse();
            assertThat(s.getGwTestCode()).isEqualTo(ConnectionTestCode.AUTH_FAILED);
            assertThat(s.getGwTestOk()).isFalse();
            assertThat(s.getGwTestLatencyMs()).isEqualTo(12L);
            verify(repo).save(s);
        }

        @Test
        @DisplayName("USSD không có kết nối → 400 ussdNoConnection, không gọi ra mạng")
        void ussdHasNoConnection() {
            SenderNumber s = existing(5, "1555");
            s.setChannel(Channel.USSD);
            when(repo.findById(5L)).thenReturn(Optional.of(s));
            assertThatThrownBy(() -> service.testConnection(5, "a"))
                    .satisfies(e -> assertThat(keys(e)).containsExactly("error.validation.ussdNoConnection"));
            verify(probe, never()).probe(any());
            verify(whatsAppProbe, never()).probe(any());
        }

        @Test
        @DisplayName("available: chỉ đầu số đang bật, trong phạm vi workspace và đúng kênh")
        void available() {
            SenderNumber sms = existing(1, "118");
            SenderNumber off = existing(2, "209");
            off.setEnabled(false);
            SenderNumber ussd = existing(3, "118");
            ussd.setChannel(Channel.USSD);
            SenderNumber scoped = existing(4, "BRAND");
            scoped.setAllWorkspaces(false);
            scoped.setWorkspaceIds(new java.util.HashSet<>(Set.of(2L)));
            when(repo.findAllByOrderByIdAsc()).thenReturn(List.of(sms, off, ussd, scoped));

            assertThat(service.available(1, Channel.SMS)).extracting(SenderNumber::getId).containsExactly(1L);
            assertThat(service.available(1, Channel.USSD)).extracting(SenderNumber::getId).containsExactly(3L);
            assertThat(service.available(2, null)).extracting(SenderNumber::getId).containsExactly(1L, 3L, 4L);
        }
    }

    @Nested
    @DisplayName("Gửi tin thử")
    class TestSend {

        private SenderNumber soapSender() {
            SenderNumber s = existing(7, "Unitel");
            s.setGwProtocol(GatewayProtocol.SOAP);
            s.setGwUrl("http://gw.local/vasp/Service.asmx");
            s.setGwUsername("unicamp");
            s.setGwServiceId("camp");
            s.setGwPasswordEnc(cipher.encrypt("secret"));
            return s;
        }

        @Test
        @DisplayName("đầu số không dùng SOAP → 400 field gateway.protocol, không gọi gateway")
        void soapOnly() {
            SenderNumber s = existing(1, "118");
            s.setGwProtocol(GatewayProtocol.SMPP);
            when(repo.findById(1L)).thenReturn(Optional.of(s));
            assertThatThrownBy(() -> service.testSend(1, "2055551234", "xin chào", "a"))
                    .satisfies(e -> assertThat(keys(e)).containsExactly("error.validation.testSendSoapOnly"));
            verify(mtGateway, never()).sendMt(any(), any(), any(), any());
        }

        @Test
        @DisplayName("số thuê bao sai / nội dung trống / quá 459 ký tự → 400")
        void badInput() {
            when(repo.findById(7L)).thenReturn(Optional.of(soapSender()));
            assertThatThrownBy(() -> service.testSend(7, "abc", "  ", "a"))
                    .satisfies(e -> assertThat(fields(e)).containsExactlyInAnyOrder("isdn", "content"));
            assertThatThrownBy(() -> service.testSend(7, "2055551234", "x".repeat(460), "a"))
                    .satisfies(e -> assertThat(fields(e)).containsExactly("content"));
            verify(mtGateway, never()).sendMt(any(), any(), any(), any());
        }

        @Test
        @DisplayName("gọi sendMT với mật khẩu đã giải mã, nguồn gửi = mã đầu số (giữ hoa thường), số chuẩn hoá 856…")
        void sends() {
            when(repo.findById(7L)).thenReturn(Optional.of(soapSender()));
            when(mtGateway.sendMt(any(), any(), any(), any()))
                    .thenReturn(new MtGateway.SendResult(ConnectionTestCode.OK, "Gateway đã nhận yêu cầu, sendMTResult=1", 42L));

            var out = service.testSend(7, "020 5555 1234", " Xin chào ", "superadmin");

            ArgumentCaptor<MtGateway.SoapTarget> target = ArgumentCaptor.forClass(MtGateway.SoapTarget.class);
            verify(mtGateway).sendMt(target.capture(), org.mockito.ArgumentMatchers.eq("Unitel"),
                    org.mockito.ArgumentMatchers.eq("8562055551234"), org.mockito.ArgumentMatchers.eq("Xin chào"));
            assertThat(target.getValue().password()).isEqualTo("secret");
            assertThat(target.getValue().serviceId()).isEqualTo("camp");
            assertThat(target.getValue().sessionId()).as("chưa lưu → mặc định").isEqualTo("0");
            assertThat(target.getValue().status()).isEqualTo("1");
            assertThat(target.getValue().toString()).doesNotContain("secret");
            assertThat(out.ok()).isTrue();
            assertThat(out.receiver()).isEqualTo("8562055551234");
            assertThat(out.latencyMs()).isEqualTo(42L);
            verify(repo, never()).save(any());
        }

        @Test
        @DisplayName("smsRoute (bắn thử chiến dịch): tra theo mã không phân biệt hoa thường, đúng kênh SMS, đang bật, trong workspace; dựng sẵn kết nối SOAP")
        void smsRoute() {
            SenderNumber soap = soapSender();
            SenderNumber off = existing(8, "Tat");
            off.setEnabled(false);
            SenderNumber ussd = existing(9, "Unitel");
            ussd.setChannel(Channel.USSD);
            SenderNumber scoped = existing(10, "Rieng");
            scoped.setAllWorkspaces(false);
            scoped.setWorkspaceIds(new java.util.HashSet<>(Set.of(2L)));
            SenderNumber smpp = existing(11, "118");
            smpp.setGwProtocol(GatewayProtocol.SMPP);
            when(repo.findAllByOrderByIdAsc()).thenReturn(List.of(ussd, soap, off, scoped, smpp));

            var ok = service.smsRoute(1, " UNITEL ");
            assertThat(ok.ok()).isTrue();
            assertThat(ok.code()).as("nguồn gửi = mã đã lưu").isEqualTo("Unitel");
            assertThat(ok.target().password()).isEqualTo("secret");
            assertThat(ok.target().serviceId()).isEqualTo("camp");
            assertThat(ok.target().sessionId()).isEqualTo("0");

            assertThat(service.smsRoute(1, "tat").problem()).contains("đang tắt");
            assertThat(service.smsRoute(1, "Rieng").problem()).contains("không dùng được cho workspace này");
            assertThat(service.smsRoute(2, "Rieng").problem()).contains("chưa kết nối gateway SOAP");
            assertThat(service.smsRoute(1, "118").problem()).contains("chưa kết nối gateway SOAP");
            assertThat(service.smsRoute(1, "khong-co").ok()).isFalse();
            verify(mtGateway, never()).sendMt(any(), any(), any(), any());
        }

        @Test
        @DisplayName("smsRoute: mật khẩu gateway không giải mã được → báo nhập lại, không lộ dữ liệu mã hoá")
        void smsRouteBadPassword() {
            SenderNumber s = soapSender();
            s.setGwPasswordEnc("v1:hong");
            when(repo.findAllByOrderByIdAsc()).thenReturn(List.of(s));
            assertThat(service.smsRoute(1, "Unitel").problem()).contains("nhập lại mật khẩu").doesNotContain("v1:");
        }
    }

    @Test
    @DisplayName("Số tin gửi hôm nay: đếm từ 00:00 giờ Lào, khoá theo kênh + mã chữ thường")
    void sentTodayCountsFromLaoMidnight() {
        when(sends.sentBySenderSince(any())).thenReturn(Map.of("SMS:unitel", 7L));

        Map<String, Long> today = service.sentToday();

        assertThat(today.get(SenderNumberService.sentKey(Channel.SMS, "Unitel"))).isEqualTo(7L);
        assertThat(today.get(SenderNumberService.sentKey(Channel.USSD, "Unitel"))).isNull();
        ArgumentCaptor<Instant> from = ArgumentCaptor.forClass(Instant.class);
        verify(sends).sentBySenderSince(from.capture());
        java.time.ZonedDateTime z = from.getValue().atZone(java.time.ZoneId.of("Asia/Vientiane"));
        assertThat(z.toLocalTime()).isEqualTo(java.time.LocalTime.MIDNIGHT);
    }

    @Nested
    @DisplayName("WhatsApp — gửi tin qua ADA (V31)")
    class WhatsAppSending {

        private SenderNumber waBrand(long id, String code) {
            SenderNumber s = existing(id, code);
            s.setChannel(Channel.WHATSAPP);
            s.setKind(SenderKind.BRANDNAME);
            s.setAllWorkspaces(true);
            s.setWaApiUrl("http://ada.local/prod");
            s.setWaEmail("ops@example.com");
            s.setWaPasswordEnc(cipher.encrypt("ada-pw"));
            s.setWaFromNumber("8562099990000");
            return s;
        }

        private WhatsAppGateway.Template template(String name, String status) {
            return new WhatsAppGateway.Template("id-" + name, name, "lo", status, "MARKETING", null, null, "Hi {{1}}", null,
                    1, 0, List.of(), List.of());
        }

        @Test
        @DisplayName("tạo brand WhatsApp sinh khoá webhook 32 ký tự hex; sửa giữ nguyên khoá")
        void webhookToken() {
            SenderNumber s = service.create(whatsapp("UnitelWA", WhatsAppInput.NONE), "a");
            assertThat(s.getWaWebhookToken()).matches("^[0-9a-f]{32}$");
            String token = s.getWaWebhookToken();
            s.setId(5L);
            when(repo.findById(5L)).thenReturn(java.util.Optional.of(s));
            service.update(5L, whatsapp("UnitelWA", WhatsAppInput.NONE), "a");
            assertThat(s.getWaWebhookToken()).isEqualTo(token);
            assertThat(service.create(input("118", SenderKind.SHORTCODE, "SMS", GatewayInput.NONE, PolicyInput.INHERIT), "a")
                    .getWaWebhookToken()).as("SMS không có webhook").isNull();
        }

        @Test
        @DisplayName("waRoute: đúng kênh WhatsApp, đang bật, trong workspace; dựng kết nối ADA với mật khẩu đã giải mã")
        void waRoute() {
            SenderNumber ok = waBrand(1, "UnitelWA");
            SenderNumber noConn = waBrand(2, "ChuaCauHinh");
            noConn.setWaEmail(null);
            SenderNumber sms = existing(3, "UnitelWA");
            sms.setChannel(Channel.SMS);
            when(repo.findAllByOrderByIdAsc()).thenReturn(List.of(sms, ok, noConn));

            var r = service.waRoute(1, " unitelwa ");
            assertThat(r.ok()).isTrue();
            assertThat(r.code()).isEqualTo("UnitelWA");
            assertThat(r.target()).isEqualTo(new WhatsAppGateway.Target("http://ada.local/prod", "ops@example.com", "ada-pw",
                    "8562099990000"));
            assertThat(service.waRoute(1, "ChuaCauHinh").problem()).contains("chưa cấu hình kết nối ADA");
            assertThat(service.waRoute(1, "khong-co").problem()).contains("không có");
        }

        @Test
        @DisplayName("template cho wizard: đọc hết các trang, chỉ giữ APPROVED; ADA lỗi ở trang đầu → trả lỗi đó")
        void templatesForWizard() {
            when(repo.findAllByOrderByIdAsc()).thenReturn(List.of(waBrand(1, "UnitelWA")));
            when(whatsApp.templates(any(), org.mockito.ArgumentMatchers.eq(1))).thenReturn(new WhatsAppGateway.TemplatePage(
                    ConnectionTestCode.OK, "", List.of(template("a", "APPROVED"), template("b", "PENDING")), 1, 2));
            when(whatsApp.templates(any(), org.mockito.ArgumentMatchers.eq(2))).thenReturn(new WhatsAppGateway.TemplatePage(
                    ConnectionTestCode.OK, "", List.of(template("c", "APPROVED")), 2, 2));

            var page = service.whatsappTemplatesFor(1, "UnitelWA");
            assertThat(page.ok()).isTrue();
            assertThat(page.templates()).extracting(WhatsAppGateway.Template::name).containsExactly("a", "c");

            when(whatsApp.templates(any(), org.mockito.ArgumentMatchers.eq(1))).thenReturn(new WhatsAppGateway.TemplatePage(
                    ConnectionTestCode.AUTH_FAILED, "Đăng nhập ADA lỗi", List.of(), 1, 0));
            assertThat(service.whatsappTemplatesFor(1, "UnitelWA").code()).isEqualTo(ConnectionTestCode.AUTH_FAILED);

            assertThatThrownBy(() -> service.whatsappTemplatesFor(1, "khong-co"))
                    .satisfies(e -> assertThat(keys(e)).containsExactly("error.validation.whatsappSender"));
        }

        @Test
        @DisplayName("gửi thử WhatsApp: chuẩn hoá số, kiểm template / ngôn ngữ, gửi qua ADA và trả mã tin")
        void testSend() {
            SenderNumber b = waBrand(1, "UnitelWA");
            when(repo.findById(1L)).thenReturn(java.util.Optional.of(b));
            when(whatsApp.sendTemplate(any(), any())).thenReturn(new WhatsAppGateway.SendResult(ConnectionTestCode.OK,
                    "ADA đã nhận gửi, mã tin m-1", 20L, "m-1", 0));

            var r = service.testSendWhatsApp(1L, SenderNumberService.WaTestSendInput.template("020 5555 1234", "promo", "lo",
                    List.of(" Anna "), "IMAGE", "https://cdn.la/a.png", null), "sa");
            assertThat(r.ok()).isTrue();
            assertThat(r.messageId()).isEqualTo("m-1");
            verify(whatsApp).sendTemplate(new WhatsAppGateway.Target("http://ada.local/prod", "ops@example.com", "ada-pw",
                    "8562099990000"), new WhatsAppGateway.TemplateMessage("8562055551234", "promo", "lo", List.of("Anna"),
                    "IMAGE", "https://cdn.la/a.png", List.of()));

            assertThatThrownBy(() -> service.testSendWhatsApp(1L, SenderNumberService.WaTestSendInput.template("abc", " ", null,
                    null, null, null, null), "sa"))
                    .satisfies(e -> assertThat(fields(e)).containsExactly("isdn", "templateName", "templateLang"));
        }

        @Test
        @DisplayName("gửi thử WhatsApp tin văn bản: gửi type=text qua ADA, không cần template; thiếu / quá dài / loại lạ → lỗi theo trường")
        void testSendText() {
            SenderNumber b = waBrand(1, "UnitelWA");
            when(repo.findById(1L)).thenReturn(java.util.Optional.of(b));
            when(whatsApp.sendText(any(), any())).thenReturn(new WhatsAppGateway.SendResult(ConnectionTestCode.OK,
                    "ADA đã nhận gửi, mã tin m-2", 15L, "m-2", 0));

            var r = service.testSendWhatsApp(1L, SenderNumberService.WaTestSendInput.text("02055551234", "  Xin chào\nUnitel  "), "sa");
            assertThat(r.ok()).isTrue();
            assertThat(r.messageId()).isEqualTo("m-2");
            verify(whatsApp).sendText(new WhatsAppGateway.Target("http://ada.local/prod", "ops@example.com", "ada-pw",
                    "8562099990000"), new WhatsAppGateway.TextMessage("8562055551234", "Xin chào\nUnitel"));
            verify(whatsApp, org.mockito.Mockito.never()).sendTemplate(any(), any());

            assertThatThrownBy(() -> service.testSendWhatsApp(1L, SenderNumberService.WaTestSendInput.text("02055551234", "  "), "sa"))
                    .satisfies(e -> assertThat(fields(e)).containsExactly("text"));
            assertThatThrownBy(() -> service.testSendWhatsApp(1L, SenderNumberService.WaTestSendInput.text("02055551234",
                    "a".repeat(SenderNumberService.WA_TEXT_MAX + 1)), "sa"))
                    .satisfies(e -> assertThat(keys(e)).containsExactly("error.validation.maxLength"));
            assertThatThrownBy(() -> service.testSendWhatsApp(1L, new SenderNumberService.WaTestSendInput("02055551234", "MEDIA",
                    null, null, null, null, null, null, "x"), "sa"))
                    .satisfies(e -> assertThat(fields(e)).containsExactly("type"));
        }
    }
}
