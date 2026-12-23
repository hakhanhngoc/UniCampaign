package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.pricing.ActionType;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignAction;
import com.unitel.unicampaign.domain.campaign.CampaignJson.TrackingLink;
import com.unitel.unicampaign.domain.campaign.CampaignService.TestSendPlan;
import com.unitel.unicampaign.domain.campaign.CampaignService.TestSendResult;
import com.unitel.unicampaign.domain.settings.ConnectionTestCode;
import com.unitel.unicampaign.domain.settings.MtGateway;
import com.unitel.unicampaign.domain.settings.WhatsAppGateway;
import com.unitel.unicampaign.domain.campaign.CampaignJson.WhatsAppMessage;
import com.unitel.unicampaign.domain.settings.SenderNumberService.SenderPolicy;
import com.unitel.unicampaign.domain.settings.SenderNumberService.WaRoute;
import com.unitel.unicampaign.domain.settings.SenderNumberService;
import com.unitel.unicampaign.domain.settings.SenderNumberService.SmsRoute;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CampaignTestSendServiceTest {

    @Mock
    CampaignService campaigns;
    @Mock
    SenderNumberService senders;
    @Mock
    MtGateway mtGateway;
    @Mock
    WhatsAppGateway whatsApp;

    CampaignTestSendService service;

    static final MtGateway.SoapTarget TARGET = new MtGateway.SoapTarget("http://gw.local/Service.asmx", "u", "p", "svc", "0", "1");

    @BeforeEach
    void setUp() {
        service = new CampaignTestSendService(campaigns, senders, mtGateway, whatsApp);
    }

    static CampaignAction sms(String sender, String content, TrackingLink... links) {
        return new CampaignAction("a", ActionType.NOTIFICATION_SMS, 0, sender, null, content, null, null, null, null, null,
                List.of(links));
    }

    static CampaignAction of(ActionType type) {
        return new CampaignAction("a", type, 0, null, null, "nội dung", null, null, null, null, null, null);
    }

    void plan(List<String> isdns, CampaignAction... actions) {
        when(campaigns.testSendPlan(eq(5L), any(), any(), any())).thenReturn(new TestSendPlan(isdns, List.of(actions)));
    }

    @Test
    @DisplayName("SMS gửi thật qua đầu số đã lưu (nguồn gửi = mã đầu số), link tracking thành 'văn bản URL'; gateway OK → SENT")
    void sendsSmsThroughSenderGateway() {
        plan(List.of("8562055551234"), sms("unitel", "Đăng ký {{tại đây}} nhé", new TrackingLink("tại đây", "https://abc.xyz")));
        when(senders.smsRoute(5L, "unitel")).thenReturn(new SmsRoute("Unitel", TARGET, null));
        when(mtGateway.sendMt(any(), anyString(), anyString(), anyString()))
                .thenReturn(new MtGateway.SendResult(ConnectionTestCode.OK, "sendMTResult=0", 30L));

        List<TestSendResult> r = service.send(5L, null, List.of("2055551234"), List.of(), "owner");

        verify(mtGateway).sendMt(TARGET, "Unitel", "8562055551234", "Đăng ký tại đây https://abc.xyz nhé");
        assertThat(r).extracting(TestSendResult::isdn, TestSendResult::channel, TestSendResult::status)
                .containsExactly(tuple("8562055551234", "SMS", "SENT"));
        assertThat(r.get(0).detail()).isEqualTo("Đã gửi qua đầu số Unitel — sendMTResult=0");
    }

    @Test
    @DisplayName("Đầu số không dùng được (tắt / ngoài workspace / không SOAP) → FAILED kèm lý do, tra một lần cho mọi số, không gọi gateway")
    void routeProblem() {
        plan(List.of("8562055551234", "8562055551235"), sms("118", "xin chào"));
        when(senders.smsRoute(5L, "118")).thenReturn(new SmsRoute("118", null, "Đầu số 118 chưa kết nối gateway SOAP sendMT"));

        List<TestSendResult> r = service.send(5L, 1L, List.of("x", "y"), null, "owner");

        assertThat(r).extracting(TestSendResult::status).containsOnly("FAILED");
        assertThat(r).extracting(TestSendResult::detail).containsOnly("Đầu số 118 chưa kết nối gateway SOAP sendMT");
        verify(senders, times(1)).smsRoute(anyLong(), anyString());
        verify(mtGateway, never()).sendMt(any(), any(), any(), any());
    }

    @Test
    @DisplayName("Gateway báo lỗi → FAILED kèm chi tiết; nhiều tin SMS đánh số 'Tin k/n'; tin trùng (nhóm A/B giống nhau) gửi một lần")
    void gatewayErrorAndNumbering() {
        plan(List.of("8562055551234"), sms("Unitel", "tin 1"), sms("UNITEL", "tin 1"), sms("Unitel", "tin 2"));
        when(senders.smsRoute(5L, "Unitel")).thenReturn(new SmsRoute("Unitel", TARGET, null));
        when(mtGateway.sendMt(any(), anyString(), anyString(), eq("tin 1")))
                .thenReturn(new MtGateway.SendResult(ConnectionTestCode.OK, null, 10L));
        when(mtGateway.sendMt(any(), anyString(), anyString(), eq("tin 2")))
                .thenReturn(new MtGateway.SendResult(ConnectionTestCode.TIMEOUT, "Hết thời gian chờ 15 s", null));

        List<TestSendResult> r = service.send(5L, null, List.of("2055551234"), List.of(), "owner");

        assertThat(r).extracting(TestSendResult::status, TestSendResult::detail).containsExactly(
                tuple("SENT", "Tin 1/2 · Đã gửi qua đầu số Unitel"),
                tuple("FAILED", "Tin 2/2 · Gửi qua đầu số Unitel lỗi — Hết thời gian chờ 15 s"));
    }

    @Test
    @DisplayName("SMS thiếu đầu số / nội dung, WhatsApp chưa chọn brand, Email / USSD (chưa có gateway) → FAILED, không gọi gateway; quà viễn thông bỏ qua")
    void unsupportedAndIncomplete() {
        plan(List.of("8562055551234"), sms(" ", "xin chào"), sms("Unitel", "  "), of(ActionType.NOTIFICATION_EMAIL),
                of(ActionType.NOTIFICATION_WHATSAPP), of(ActionType.NOTIFICATION_USSD), of(ActionType.ADD_DATA));

        List<TestSendResult> r = service.send(5L, null, List.of("2055551234"), List.of(), "owner");

        assertThat(r).extracting(TestSendResult::channel, TestSendResult::detail).containsExactly(
                tuple("SMS", "Tin 1/2 · Hành động SMS chưa chọn đầu số"),
                tuple("SMS", "Tin 2/2 · Hành động SMS chưa có nội dung"),
                tuple("EMAIL", "Chưa kết nối gateway EMAIL — gửi thử hiện chỉ hỗ trợ SMS"),
                tuple("WHATSAPP", "Hành động WhatsApp chưa chọn brand"),
                tuple("USSD", "Chưa kết nối gateway USSD — gửi thử hiện chỉ hỗ trợ SMS"));
        assertThat(r).extracting(TestSendResult::status).containsOnly("FAILED");
        verify(senders, never()).smsRoute(anyLong(), any());
        verify(senders, never()).waRoute(anyLong(), any());
        verify(mtGateway, never()).sendMt(any(), any(), any(), any());
        verify(whatsApp, never()).sendTemplate(any(), any());
    }

    static final WhatsAppGateway.Target WA = new WhatsAppGateway.Target("http://ada.local/prod", "ops@x.la", "pw", "8562099990000");

    static CampaignAction wa(String sender, String template, WhatsAppMessage w) {
        return new CampaignAction("w", ActionType.NOTIFICATION_WHATSAPP, 0, sender, null, null, template, null, null, null,
                null, null, w);
    }

    @Test
    @DisplayName("WhatsApp gửi thật qua ADA của brand đã chọn: template + ngôn ngữ + tham số + header; ADA nhận → SENT kèm mã tin")
    void sendsWhatsAppTemplate() {
        plan(List.of("8562055551234"), wa("UnitelWA", "promo_v1",
                new WhatsAppMessage("lo", List.of("Anna", "5GB"), "IMAGE", "https://cdn.la/a.png", List.of("ABC"))));
        when(senders.waRoute(5L, "UnitelWA")).thenReturn(new WaRoute("UnitelWA", WA, null, SenderPolicy.NONE));
        when(whatsApp.sendTemplate(any(), any())).thenReturn(new WhatsAppGateway.SendResult(ConnectionTestCode.OK,
                "ADA đã nhận gửi, mã tin m-1", 40L, "m-1", 0));

        List<TestSendResult> r = service.send(5L, null, List.of("2055551234"), List.of(), "owner");

        verify(whatsApp).sendTemplate(WA, new WhatsAppGateway.TemplateMessage("8562055551234", "promo_v1", "lo",
                List.of("Anna", "5GB"), "IMAGE", "https://cdn.la/a.png", List.of("ABC")));
        assertThat(r).extracting(TestSendResult::channel, TestSendResult::status, TestSendResult::detail).containsExactly(
                tuple("WHATSAPP", "SENT", "Đã gửi template promo_v1 qua brand UnitelWA — ADA đã nhận gửi, mã tin m-1"));
    }

    @Test
    @DisplayName("WhatsApp: template có header ảnh mà chưa có link / ADA từ chối → FAILED kèm lý do")
    void whatsAppProblems() {
        plan(List.of("8562055551234"), wa("UnitelWA", "promo_v1", new WhatsAppMessage("lo", List.of(), "IMAGE", " ", List.of())));
        assertThat(service.send(5L, null, List.of("1"), List.of(), "o").get(0).detail())
                .isEqualTo("Template promo_v1 có header IMAGE — cần link tệp công khai");

        plan(List.of("8562055551234"), wa("UnitelWA", "promo_v2", new WhatsAppMessage("lo", List.of(), null, null, List.of())));
        when(senders.waRoute(5L, "UnitelWA")).thenReturn(new WaRoute("UnitelWA", WA, null, SenderPolicy.NONE));
        when(whatsApp.sendTemplate(any(), any())).thenReturn(new WhatsAppGateway.SendResult(ConnectionTestCode.REJECTED,
                "HTTP 400, errorCode=11201: Template not exist", 30L, null, 11201));
        TestSendResult r = service.send(5L, null, List.of("1"), List.of(), "o").get(0);
        assertThat(r.status()).isEqualTo("FAILED");
        assertThat(r.detail()).isEqualTo("Gửi template promo_v2 qua brand UnitelWA lỗi — HTTP 400, errorCode=11201: Template not exist");
    }

    @Test
    @DisplayName("Nội dung quá 459 ký tự sau khi chèn link → FAILED; không có hành động gửi tin → mỗi số một dòng báo")
    void tooLongAndNothingToSend() {
        plan(List.of("8562055551234"), sms("Unitel", "x".repeat(455) + " {{a}}", new TrackingLink("a", "https://abc.xyz")));
        assertThat(service.send(5L, null, List.of("1"), List.of(), "o").get(0).detail())
                .isEqualTo("Nội dung sau khi chèn link dài 473 ký tự, quá 459 ký tự");

        plan(List.of("8562055551234", "8562055551235"), of(ActionType.ADD_DATA));
        assertThat(service.send(5L, null, List.of("1"), List.of(), "o"))
                .extracting(TestSendResult::isdn, TestSendResult::detail).containsExactly(
                        tuple("8562055551234", "Chiến dịch chưa có hành động gửi tin nào để gửi thử"),
                        tuple("8562055551235", "Chiến dịch chưa có hành động gửi tin nào để gửi thử"));
        verify(mtGateway, never()).sendMt(any(), any(), any(), any());
    }
}
