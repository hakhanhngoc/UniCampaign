package com.unitel.unicampaign.domain.mail;

import com.unitel.unicampaign.domain.common.FieldViolation;
import com.unitel.unicampaign.domain.common.SecretCipher;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.mail.MailSettingService.MailInput;
import com.unitel.unicampaign.domain.mail.MailSettingService.TestOutcome;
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
import org.springframework.context.support.StaticMessageSource;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class MailSettingServiceTest {

    @Mock
    MailSettingRepository repo;
    @Mock
    MailOutboxRepository outbox;
    @Mock
    MailTransport transport;

    final SecretCipher cipher = new SecretCipher("test-secrets-key-0123456789abcdef", "");
    final StaticMessageSource messages = new StaticMessageSource();
    MailSettingService service;
    /** "Bảng" một dòng giả lập. */
    MailSetting stored;

    @BeforeEach
    void setUp() {
        messages.addMessage("mail.test.subject", Locale.forLanguageTag("en"), "[UniCampaign] Test email");
        messages.addMessage("mail.test.body", Locale.forLanguageTag("en"), "Sent at {0} by {1}.");
        service = new MailSettingService(repo, outbox, cipher, transport, messages);
        stored = null;
        when(repo.findById(MailSetting.SINGLETON_ID)).thenAnswer(inv -> Optional.ofNullable(stored));
        when(repo.save(any())).thenAnswer(inv -> {
            stored = inv.getArgument(0);
            return stored;
        });
    }

    private static MailInput input(String username, String password, boolean enabled) {
        return new MailInput(" smtp.unitel.local ", 587, MailSecurity.STARTTLS, username, password, false,
                " noreply@unitel.com.la ", "UniCampaign", "https://campaign.unitel.com.la//", "en", null, enabled, true,
                true, null);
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
        @DisplayName("lần đầu: cắt khoảng trắng, bỏ / cuối URL, ngôn ngữ in hoa, timeout 10 giây, gom lỗi 60 phút; mật khẩu mã hoá")
        void createsWithDefaults() {
            MailSetting s = service.save(input("mailer", "p@ss word", true), "sa");

            assertThat(s.getId()).isEqualTo(MailSetting.SINGLETON_ID);
            assertThat(s.getHost()).isEqualTo("smtp.unitel.local");
            assertThat(s.getFromAddress()).isEqualTo("noreply@unitel.com.la");
            assertThat(s.getAppUrl()).isEqualTo("https://campaign.unitel.com.la");
            assertThat(s.getLanguage()).isEqualTo("EN");
            assertThat(s.getTimeoutSeconds()).isEqualTo(10);
            assertThat(s.getFailureIntervalMinutes()).isEqualTo(60);
            assertThat(s.getPasswordEnc()).startsWith("v1:").doesNotContain("p@ss");
            assertThat(cipher.decrypt(s.getPasswordEnc())).isEqualTo("p@ss word");
            assertThat(s.getUpdatedBy()).isEqualTo("sa");
        }

        @Test
        @DisplayName("thiếu máy chủ / cổng / người gửi, email sai, cổng ngoài 1–65535 → 400 theo từng trường")
        void validates() {
            MailInput bad = new MailInput(" ", null, null, null, null, false, "not-an-email", null, "ftp://x", "fr", 0,
                    true, true, true, 1);
            assertThatThrownBy(() -> service.save(bad, "sa"))
                    .satisfies(e -> assertThat(fields(e)).containsExactlyInAnyOrder("host", "port", "fromAddress", "appUrl",
                            "language", "timeoutSeconds", "failureIntervalMinutes"));
            MailInput badPort = new MailInput("smtp", 70000, MailSecurity.NONE, null, null, false, "a@b.la", null, null,
                    null, null, true, true, true, null);
            assertThatThrownBy(() -> service.save(badPort, "sa"))
                    .satisfies(e -> assertThat(keys(e)).containsExactly("error.validation.range"));
        }

        @Test
        @DisplayName("người gửi có ký tự xuống dòng (chèn header) → email không hợp lệ")
        void rejectsHeaderInjection() {
            MailInput in = new MailInput("smtp", 25, MailSecurity.NONE, null, null, false, "a@b.la\r\nBcc: x@y.la", null,
                    null, null, null, true, true, true, null);
            assertThatThrownBy(() -> service.save(in, "sa"))
                    .satisfies(e -> assertThat(keys(e)).containsExactly("error.validation.email"));
        }

        @Test
        @DisplayName("có tài khoản mà lần đầu không nhập mật khẩu → bắt buộc mật khẩu")
        void requiresPasswordWithUsername() {
            assertThatThrownBy(() -> service.save(input("mailer", "", true), "sa"))
                    .satisfies(e -> assertThat(fields(e)).containsExactly("password"));
        }

        @Test
        @DisplayName("mật khẩu trống khi sửa = giữ mật khẩu cũ; bỏ tài khoản = xoá mật khẩu")
        void keepsOrClearsPassword() {
            service.save(input("mailer", "secret", true), "sa");
            String enc = stored.getPasswordEnc();

            service.save(input("mailer", null, true), "sa");
            assertThat(stored.getPasswordEnc()).isEqualTo(enc);

            service.save(input(" ", null, true), "sa");
            assertThat(stored.getUsername()).isNull();
            assertThat(stored.getPasswordEnc()).isNull();
        }

        @Test
        @DisplayName("đổi máy chủ → xoá kết quả kiểm tra cũ; chỉ đổi tuỳ chọn cảnh báo → giữ")
        void clearsTestOnEndpointChange() {
            service.save(input(null, null, true), "sa");
            stored.setTestAt(Instant.now());
            stored.setTestOk(true);

            MailInput alertsOnly = new MailInput("smtp.unitel.local", 587, MailSecurity.STARTTLS, null, null, false,
                    "noreply@unitel.com.la", "UniCampaign", null, "VI", null, true, false, true, 30);
            service.save(alertsOnly, "sa");
            assertThat(stored.getTestAt()).isNotNull();

            MailInput otherHost = new MailInput("smtp2.unitel.local", 587, MailSecurity.STARTTLS, null, null, false,
                    "noreply@unitel.com.la", "UniCampaign", null, "VI", null, true, false, true, 30);
            service.save(otherHost, "sa");
            assertThat(stored.getTestAt()).isNull();
            assertThat(stored.getTestOk()).isNull();
        }

        @Test
        @DisplayName("tắt gửi mail → thư còn chờ thành SKIPPED; đang tắt mà lưu tiếp → không đụng hàng đợi")
        void disablingSkipsPending() {
            service.save(input(null, null, true), "sa");
            service.save(input(null, null, false), "sa");
            verify(outbox).skipPending(eq(MailStatus.PENDING), eq(MailStatus.SKIPPED), anyString());

            org.mockito.Mockito.clearInvocations(outbox);
            service.save(input(null, null, false), "sa");
            verify(outbox, never()).skipPending(any(), any(), anyString());
        }
    }

    @Nested
    @DisplayName("Kiểm tra / thư thử")
    class Tests {

        @Test
        @DisplayName("chưa cấu hình → 400 mailNotConfigured, không gọi máy chủ mail")
        void notConfigured() {
            assertThatThrownBy(() -> service.testConnection("sa"))
                    .satisfies(e -> assertThat(keys(e)).containsExactly("error.validation.mailNotConfigured"));
            verify(transport, never()).test(any());
        }

        @Test
        @DisplayName("kiểm tra kết nối dùng mật khẩu đã giải mã + timeout cấu hình, lưu kết quả")
        void testConnectionStoresResult() {
            service.save(input("mailer", "secret", true), "sa");
            when(transport.test(any())).thenReturn(new MailTransport.Result(ConnectionTestCode.AUTH_FAILED, "535 5.7.8", 12L));

            TestOutcome r = service.testConnection("sa");

            ArgumentCaptor<MailTransport.Server> server = ArgumentCaptor.forClass(MailTransport.Server.class);
            verify(transport).test(server.capture());
            assertThat(server.getValue().password()).isEqualTo("secret");
            assertThat(server.getValue().timeout()).isEqualTo(Duration.ofSeconds(10));
            assertThat(r.code()).isEqualTo(ConnectionTestCode.AUTH_FAILED);
            assertThat(stored.getTestOk()).isFalse();
            assertThat(stored.getTestCode()).isEqualTo(ConnectionTestCode.AUTH_FAILED);
        }

        @Test
        @DisplayName("thư thử: địa chỉ sai → 400; đúng → gửi một thư theo ngôn ngữ cấu hình, không cần đang bật")
        void sendTest() {
            service.save(input(null, null, false), "sa");
            assertThatThrownBy(() -> service.sendTest("abc", "sa"))
                    .satisfies(e -> assertThat(keys(e)).containsExactly("error.validation.email"));

            when(transport.send(any(), any())).thenReturn(new MailTransport.Result(ConnectionTestCode.OK, "sent", 5L));
            TestOutcome r = service.sendTest(" qa@unitel.com.la ", "sa");

            ArgumentCaptor<MailTransport.Message> msg = ArgumentCaptor.forClass(MailTransport.Message.class);
            verify(transport).send(any(), msg.capture());
            assertThat(r.ok()).isTrue();
            assertThat(msg.getValue().to()).containsExactly("qa@unitel.com.la");
            assertThat(msg.getValue().subject()).isEqualTo("[UniCampaign] Test email");
            assertThat(msg.getValue().text()).endsWith("by sa.");
            assertThat(msg.getValue().fromName()).isEqualTo("UniCampaign");
        }
    }
}
