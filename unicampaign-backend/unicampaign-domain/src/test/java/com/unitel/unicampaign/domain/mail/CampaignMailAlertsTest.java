package com.unitel.unicampaign.domain.mail;

import com.unitel.unicampaign.domain.campaign.Campaign;
import com.unitel.unicampaign.domain.campaign.CampaignJson.HistoryEntry;
import com.unitel.unicampaign.domain.campaign.CampaignRepository;
import com.unitel.unicampaign.domain.campaign.CampaignSendStore;
import com.unitel.unicampaign.domain.campaign.CampaignSendStore.Counts;
import com.unitel.unicampaign.domain.campaign.CampaignSendStore.FailureReason;
import com.unitel.unicampaign.domain.common.SecretCipher;
import com.unitel.unicampaign.domain.notification.CampaignNotice;
import com.unitel.unicampaign.domain.notification.NotificationType;
import com.unitel.unicampaign.domain.settings.ConnectionTestCode;
import com.unitel.unicampaign.domain.user.AppUser;
import com.unitel.unicampaign.domain.user.AppUserRepository;
import com.unitel.unicampaign.domain.user.UserStatus;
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
import org.springframework.context.support.StaticMessageSource;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CampaignMailAlertsTest {

    static final Locale VI = Locale.forLanguageTag("vi");
    static final Instant NOW = Instant.parse("2026-12-21T03:00:00Z");

    @Mock
    MailSettingRepository settingRepo;
    @Mock
    MailOutboxRepository outbox;
    @Mock
    MailTransport transport;
    @Mock
    CampaignRepository campaigns;
    @Mock
    CampaignSendStore sends;
    @Mock
    AppUserRepository users;
    @Mock
    WorkspaceRepository workspaces;
    @Mock
    PlatformTransactionManager txManager;

    final SecretCipher cipher = new SecretCipher("test-secrets-key-0123456789abcdef", "");
    final StaticMessageSource messages = new StaticMessageSource();
    MailSetting setting;
    Campaign campaign;
    final List<MailOutbox> saved = new ArrayList<>();
    CampaignMailAlerts alerts;

    @BeforeEach
    void setUp() {
        messages.addMessage("mail.failed.subject", VI, "{0} – {1}: {2} tin lỗi");
        messages.addMessage("mail.failed.reason", VI, "- {0} tin: {1}");
        messages.addMessage("mail.completed.subject", VI, "{0} – {1}: hết giờ");
        messages.addMessage("mail.link", VI, "Xem: {0}");

        setting = new MailSetting();
        setting.setId(MailSetting.SINGLETON_ID);
        setting.setHost("smtp.local");
        setting.setPort(25);
        setting.setSecurity(MailSecurity.NONE);
        setting.setFromAddress("noreply@unitel.com.la");
        setting.setLanguage("VI");
        setting.setTimeoutSeconds(10);
        setting.setEnabled(true);
        setting.setAlertFailure(true);
        setting.setAlertCompleted(true);
        setting.setFailureIntervalMinutes(60);
        setting.setAppUrl("https://uc.unitel.la");
        when(settingRepo.findById(MailSetting.SINGLETON_ID)).thenAnswer(inv -> Optional.ofNullable(setting));

        campaign = new Campaign();
        campaign.setId(24L);
        campaign.setCode("CP00024");
        campaign.setName("Test 3");
        campaign.setWorkspaceId(7L);
        campaign.setCreatedBy("member_bsd");
        campaign.setHistory(new ArrayList<>(List.of(
                new HistoryEntry("2026-12-20T01:00:00Z", "member_bsd", "SUBMIT", null),
                new HistoryEntry("2026-12-20T02:00:00Z", "admin_bsd", "APPROVE", null))));
        when(campaigns.findById(24L)).thenAnswer(inv -> Optional.of(campaign));
        Workspace w = new Workspace();
        w.setCode("BSD");
        when(workspaces.findById(7L)).thenReturn(Optional.of(w));
        user("member_bsd", "member@unitel.com.la", UserStatus.ACTIVE);
        user("admin_bsd", "admin@unitel.com.la", UserStatus.ACTIVE);
        when(sends.counts(24L)).thenReturn(new Counts(120, 5, 30, 2));
        when(outbox.save(any())).thenAnswer(inv -> {
            MailOutbox m = inv.getArgument(0);
            if (!saved.contains(m)) {
                saved.add(m);
            }
            return m;
        });

        MailSettingService settingService = new MailSettingService(settingRepo, outbox, cipher, transport, messages);
        alerts = new CampaignMailAlerts(settingRepo, outbox, settingService, transport, campaigns, sends, users, workspaces,
                messages, txManager);
    }

    private void user(String username, String email, UserStatus status) {
        AppUser u = new AppUser();
        u.setUsername(username);
        u.setEmail(email);
        u.setStatus(status);
        when(users.findByUsername(username)).thenReturn(Optional.of(u));
    }

    @Test
    @DisplayName("người duyệt = người APPROVE gần nhất trong lịch sử")
    void lastApprover() {
        assertThat(CampaignMailAlerts.lastApprover(List.of(
                new HistoryEntry("1", "a", "APPROVE", null),
                new HistoryEntry("2", "b", "REJECT", null),
                new HistoryEntry("3", "c", "APPROVE", null),
                new HistoryEntry("4", "system", "START", null)))).isEqualTo("c");
        assertThat(CampaignMailAlerts.lastApprover(List.of())).isNull();
        assertThat(CampaignMailAlerts.lastApprover(null)).isNull();
    }

    @Nested
    @DisplayName("Hết thời gian chạy")
    class Completed {

        @Test
        @DisplayName("xếp một thư PENDING cho người tạo + người duyệt, kèm kết quả gửi và liên kết chiến dịch")
        void enqueues() {
            assertThat(alerts.enqueueCompleted(24L, NOW)).isTrue();

            assertThat(saved).hasSize(1);
            MailOutbox m = saved.get(0);
            assertThat(m.getKind()).isEqualTo(MailKind.CAMPAIGN_COMPLETED);
            assertThat(m.getStatus()).isEqualTo(MailStatus.PENDING);
            assertThat(m.getRecipients()).isEqualTo("member@unitel.com.la,admin@unitel.com.la");
            assertThat(m.getSubject()).isEqualTo("CP00024 – Test 3: hết giờ");
            assertThat(m.getBody()).contains("Xem: https://uc.unitel.la/campaigns/24");
            assertThat(m.getNextAt()).isEqualTo(NOW);
        }

        @Test
        @DisplayName("chỉ xử lý sự kiện CAMPAIGN_COMPLETED")
        void onlyCompleted() {
            alerts.onCampaignNotice(new CampaignNotice(campaign, NotificationType.CAMPAIGN_STARTED, "system", null));
            verify(outbox, never()).save(any());
        }

        @Test
        @DisplayName("đang tắt / tắt loại thư này / đã gửi rồi → không xếp")
        void skipsWhenNotWanted() {
            setting.setAlertCompleted(false);
            assertThat(alerts.enqueueCompleted(24L, NOW)).isFalse();
            setting.setAlertCompleted(true);
            setting.setEnabled(false);
            assertThat(alerts.enqueueCompleted(24L, NOW)).isFalse();
            setting.setEnabled(true);
            when(outbox.existsByCampaignIdAndKind(24L, MailKind.CAMPAIGN_COMPLETED)).thenReturn(true);
            assertThat(alerts.enqueueCompleted(24L, NOW)).isFalse();
            verify(outbox, never()).save(any());
        }

        @Test
        @DisplayName("email trùng (khác hoa thường) gửi một lần; tài khoản khoá / email sai bị bỏ; không còn ai → SKIPPED")
        void recipients() {
            user("admin_bsd", "MEMBER@unitel.com.la", UserStatus.ACTIVE);
            assertThat(alerts.recipientsOf(campaign)).containsExactly("member@unitel.com.la");

            user("member_bsd", "member@unitel.com.la", UserStatus.LOCKED);
            user("admin_bsd", "khong-phai-email", UserStatus.ACTIVE);
            alerts.enqueueCompleted(24L, NOW);
            assertThat(saved.get(0).getStatus()).isEqualTo(MailStatus.SKIPPED);
            assertThat(saved.get(0).getRecipients()).isNull();
        }
    }

    @Nested
    @DisplayName("Tin gửi lỗi")
    class Failures {

        @Test
        @DisplayName("lần đầu: gom lỗi 24 giờ qua thành một thư, ghi khoảng và số tin lỗi, liệt kê nguyên nhân")
        void firstAlert() {
            when(sends.campaignsWithFailures(NOW.minus(Duration.ofHours(24)), NOW)).thenReturn(List.of(24L));
            when(sends.failedBetween(24L, NOW.minus(Duration.ofHours(24)), NOW)).thenReturn(1234L);
            when(sends.topFailureReasons(eq(24L), any(), any(), anyInt())).thenReturn(List.of(
                    new FailureReason("Gateway trả sendMTResult=5", 1000), new FailureReason("TIMEOUT", 234)));

            assertThat(alerts.collectFailures(NOW)).isEqualTo(1);

            MailOutbox m = saved.get(0);
            assertThat(m.getKind()).isEqualTo(MailKind.CAMPAIGN_SEND_FAILED);
            assertThat(m.getPeriodFrom()).isEqualTo(NOW.minus(Duration.ofHours(24)));
            assertThat(m.getPeriodTo()).isEqualTo(NOW);
            assertThat(m.getFailedCount()).isEqualTo(1234L);
            assertThat(m.getSubject()).isEqualTo("CP00024 – Test 3: 1.234 tin lỗi");
            assertThat(m.getBody()).contains("- 1.000 tin: Gateway trả sendMTResult=5").contains("- 234 tin: TIMEOUT");
        }

        @Test
        @DisplayName("thư trước chưa đủ khoảng gom (60 phút) → chưa gửi; đủ khoảng → tính tiếp từ cuối khoảng trước")
        void respectsInterval() {
            MailOutbox last = new MailOutbox();
            last.setCreatedAt(NOW.minus(Duration.ofMinutes(30)));
            last.setPeriodTo(NOW.minus(Duration.ofMinutes(30)));
            when(sends.campaignsWithFailures(any(), any())).thenReturn(List.of(24L));
            when(outbox.findFirstByCampaignIdAndKindOrderByCreatedAtDescIdDesc(24L, MailKind.CAMPAIGN_SEND_FAILED))
                    .thenReturn(Optional.of(last));
            when(sends.failedBetween(anyLong(), any(), any())).thenReturn(3L);

            assertThat(alerts.collectFailures(NOW)).isZero();
            verify(sends, never()).failedBetween(anyLong(), any(), any());

            last.setCreatedAt(NOW.minus(Duration.ofMinutes(61)));
            last.setPeriodTo(NOW.minus(Duration.ofMinutes(61)));
            assertThat(alerts.collectFailures(NOW)).isEqualTo(1);
            verify(sends).failedBetween(24L, NOW.minus(Duration.ofMinutes(61)), NOW);
            assertThat(saved.get(0).getPeriodFrom()).isEqualTo(NOW.minus(Duration.ofMinutes(61)));
        }

        @Test
        @DisplayName("không có lỗi mới trong khoảng → không xếp thư")
        void nothingNew() {
            when(sends.campaignsWithFailures(any(), any())).thenReturn(List.of(24L));
            when(sends.failedBetween(anyLong(), any(), any())).thenReturn(0L);
            assertThat(alerts.collectFailures(NOW)).isZero();
            verify(outbox, never()).save(any());
        }

        @Test
        @DisplayName("tắt cảnh báo lỗi → không đọc danh sách gửi")
        void disabled() {
            setting.setAlertFailure(false);
            assertThat(alerts.collectFailures(NOW)).isZero();
            verify(sends, never()).campaignsWithFailures(any(), any());
        }
    }

    @Nested
    @DisplayName("Gửi thư trong hàng đợi")
    class Deliver {

        MailOutbox pending() {
            MailOutbox m = new MailOutbox();
            m.setId(1L);
            m.setKind(MailKind.CAMPAIGN_COMPLETED);
            m.setRecipients("a@unitel.la,b@unitel.la");
            m.setSubject("s");
            m.setBody("b");
            m.setStatus(MailStatus.PENDING);
            m.setNextAt(NOW);
            m.setCreatedAt(NOW);
            when(outbox.findTop20ByStatusAndNextAtLessThanEqualOrderByNextAtAscIdAsc(MailStatus.PENDING, NOW))
                    .thenReturn(List.of(m));
            return m;
        }

        @Test
        @DisplayName("gửi được → SENT, gửi tới mọi người nhận")
        void sends() {
            MailOutbox m = pending();
            when(transport.send(any(), any())).thenReturn(new MailTransport.Result(ConnectionTestCode.OK, "ok", 3L));

            assertThat(alerts.deliverDue(NOW)).isEqualTo(1);

            ArgumentCaptor<MailTransport.Message> msg = ArgumentCaptor.forClass(MailTransport.Message.class);
            verify(transport).send(any(), msg.capture());
            assertThat(msg.getValue().to()).containsExactly("a@unitel.la", "b@unitel.la");
            assertThat(m.getStatus()).isEqualTo(MailStatus.SENT);
            assertThat(m.getSentAt()).isNotNull();
            assertThat(m.getAttempts()).isEqualTo(1);
        }

        @Test
        @DisplayName("lỗi → thử lại sau 5 rồi 10 phút; lần thứ 3 vẫn lỗi → FAILED kèm lỗi cuối")
        void retriesThenFails() {
            MailOutbox m = pending();
            when(transport.send(any(), any())).thenReturn(new MailTransport.Result(ConnectionTestCode.REFUSED, "Connection refused", 1L));

            alerts.deliverDue(NOW);
            assertThat(m.getStatus()).isEqualTo(MailStatus.PENDING);
            assertThat(m.getAttempts()).isEqualTo(1);
            assertThat(Duration.between(NOW, m.getNextAt())).isGreaterThanOrEqualTo(Duration.ofMinutes(5));

            alerts.deliverDue(NOW);
            alerts.deliverDue(NOW);
            assertThat(m.getStatus()).isEqualTo(MailStatus.FAILED);
            assertThat(m.getAttempts()).isEqualTo(3);
            assertThat(m.getLastError()).isEqualTo("REFUSED: Connection refused");
            verify(transport, times(3)).send(any(), any());
        }

        @Test
        @DisplayName("đã tắt gửi mail → thư chờ thành SKIPPED, không gọi máy chủ mail")
        void disabledSkips() {
            MailOutbox m = pending();
            setting.setEnabled(false);
            alerts.deliverDue(NOW);
            assertThat(m.getStatus()).isEqualTo(MailStatus.SKIPPED);
            verify(transport, never()).send(any(), any());
        }
    }
}
