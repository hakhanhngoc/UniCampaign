package com.unitel.unicampaign.domain.campaign;

import com.unitel.unicampaign.domain.campaign.CampaignDispatcher.Mode;
import com.unitel.unicampaign.domain.pricing.PriceQuoteService;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignMode;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.CampaignStatus;
import com.unitel.unicampaign.domain.campaign.CampaignEnums.GroupMode;
import com.unitel.unicampaign.domain.campaign.CampaignJson.ActionGroup;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignAction;
import com.unitel.unicampaign.domain.campaign.CampaignJson.CampaignSchedule;
import com.unitel.unicampaign.domain.campaign.CampaignJson.SilentHours;
import com.unitel.unicampaign.domain.campaign.CampaignJson.TrackingLink;
import com.unitel.unicampaign.domain.campaign.CampaignSendStore.SendRow;
import com.unitel.unicampaign.domain.common.Times;
import com.unitel.unicampaign.domain.pricing.ActionType;
import com.unitel.unicampaign.domain.pricing.PriceQuote;
import com.unitel.unicampaign.domain.pricing.PriceQuoteItem;
import java.math.BigDecimal;
import com.unitel.unicampaign.domain.segment.Segment;
import com.unitel.unicampaign.domain.settings.ConnectionTestCode;
import com.unitel.unicampaign.domain.settings.MtGateway;
import com.unitel.unicampaign.domain.settings.WhatsAppGateway;
import com.unitel.unicampaign.domain.settings.SenderNumberService.WaRoute;
import com.unitel.unicampaign.domain.campaign.CampaignJson.WhatsAppMessage;
import com.unitel.unicampaign.domain.settings.NotificationSetting;
import com.unitel.unicampaign.domain.settings.NotificationSettingService;
import com.unitel.unicampaign.domain.settings.SenderNumberService;
import com.unitel.unicampaign.domain.settings.SenderNumberService.SenderPolicy;
import com.unitel.unicampaign.domain.settings.SenderNumberService.SmsRoute;
import com.unitel.unicampaign.domain.ussd.UssdException;
import com.unitel.unicampaign.domain.ussd.UssdGateway;
import com.unitel.unicampaign.domain.ussd.UssdGatewayService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CampaignDispatcherTest {

    static final String ISDN = "8562055510001";
    static final Instant NOW = Instant.parse("2026-12-19T03:00:00Z");

    @Mock CampaignRepository campaigns;
    @Mock CampaignSendStore store;
    @Mock SenderNumberService senders;
    @Mock NotificationSettingService settings;
    @Mock MtGateway mtGateway;
    @Mock WhatsAppGateway whatsApp;
    @Mock PriceQuoteService priceQuotes;
    @Mock CampaignService campaignService;
    @Mock com.unitel.unicampaign.domain.contact.ContactGuard guard;
    @Mock com.unitel.unicampaign.domain.charging.ChargingGatewayService charging;
    @Mock UssdGatewayService ussdService;
    @Mock UssdGateway ussd;

    /** Chạy callback ngay, không cần transaction manager. */
    static final TransactionTemplate TX = new TransactionTemplate() {
        @Override
        public <T> T execute(TransactionCallback<T> action) {
            return action.doInTransaction(null);
        }
    };

    CampaignDispatcher dispatcher(Mode mode) {
        return new CampaignDispatcher(campaigns, store, senders, settings, mtGateway, whatsApp, priceQuotes, campaignService, guard, charging,
                ussdService, ussd, TX, mode,
                50, 1000, ms -> { });
    }

    static CampaignAction sms(String id, int delay, String sender, String content, List<TrackingLink> links) {
        return new CampaignAction(id, ActionType.NOTIFICATION_SMS, delay, sender, null, content, null, null, null, null, null, links);
    }

    static CampaignAction other(String id, ActionType type, int delay) {
        return new CampaignAction(id, type, delay, null, null, "x", null, null, null, null, null, null);
    }

    static CampaignAction wa(String id, int delay, String sender, String template) {
        return new CampaignAction(id, ActionType.NOTIFICATION_WHATSAPP, delay, sender, null, null, template, null, null, null,
                null, null, new WhatsAppMessage("lo", List.of("Anna"), null, null, List.of()));
    }

    static final WhatsAppGateway.Target WA_TARGET = new WhatsAppGateway.Target("http://ada/prod", "ops@x.la", "pw", "8562099990000");

    Campaign waCampaign() {
        return campaign(List.of(new ActionGroup("gA", "Nhóm A", 100, false, GroupMode.SEQUENTIAL,
                List.of(wa("a1", 0, "unitelwa", "promo_v1")))), null);
    }

    @Test
    @DisplayName("WhatsApp: ADA nhận gửi → SENT, lưu mã tin của ADA (khớp webhook trạng thái giao tin)")
    void whatsAppSent() {
        oneDueRow(0);
        when(campaigns.findById(7L)).thenReturn(Optional.of(waCampaign()));
        when(store.whitelisted(ISDN)).thenReturn(true);
        when(senders.waRoute(1L, "unitelwa")).thenReturn(new WaRoute("UnitelWA", WA_TARGET, null, SenderPolicy.NONE));
        when(whatsApp.sendTemplate(eq(WA_TARGET), any())).thenReturn(
                new WhatsAppGateway.SendResult(ConnectionTestCode.OK, "ADA đã nhận gửi, mã tin m-9", 30L, "m-9", 0));

        dispatcher(Mode.WHITELIST).dispatchDue(NOW);

        verify(whatsApp).sendTemplate(WA_TARGET, new WhatsAppGateway.TemplateMessage(ISDN, "promo_v1", "lo", List.of("Anna"),
                null, null, List.of()));
        verify(store).finish(eq(100L), eq("SENT"), eq(1), eq("UnitelWA"), eq("0"), contains("m-9"), any(), eq("m-9"), any());
        verify(mtGateway, never()).sendMt(any(), any(), any(), any());
    }

    @Test
    @DisplayName("WhatsApp: ADA từ chối (template chưa duyệt) → FAILED với mã lỗi ADA, không gửi lại; lỗi kết nối → gửi lại")
    void whatsAppRejectedAndRetry() {
        oneDueRow(0);
        when(campaigns.findById(7L)).thenReturn(Optional.of(waCampaign()));
        when(store.whitelisted(ISDN)).thenReturn(true);
        when(senders.waRoute(1L, "unitelwa")).thenReturn(new WaRoute("UnitelWA", WA_TARGET, null, SenderPolicy.NONE));
        when(whatsApp.sendTemplate(any(), any())).thenReturn(new WhatsAppGateway.SendResult(ConnectionTestCode.REJECTED,
                "HTTP 400, errorCode=11201: Template not exist", 30L, null, 11201));

        dispatcher(Mode.WHITELIST).dispatchDue(NOW);
        verify(store).finish(eq(100L), eq("FAILED"), eq(1), eq("UnitelWA"), eq("11201"), contains("Template not exist"), isNull(), any());

        when(whatsApp.sendTemplate(any(), any())).thenReturn(new WhatsAppGateway.SendResult(ConnectionTestCode.REFUSED,
                "Connection refused", 3L, null, null));
        dispatcher(Mode.WHITELIST).dispatchDue(NOW);
        verify(store).reschedule(eq(100L), any(), eq(1), eq("UnitelWA"), eq("REFUSED"), contains("gửi lại"), any());
    }

    @Test
    @DisplayName("WhatsApp: brand không dùng được → FAILED kèm lý do, không gọi ADA")
    void whatsAppRouteProblem() {
        oneDueRow(0);
        when(campaigns.findById(7L)).thenReturn(Optional.of(waCampaign()));
        when(store.whitelisted(ISDN)).thenReturn(true);
        when(senders.waRoute(1L, "unitelwa")).thenReturn(new WaRoute("unitelwa", null, "Brand WhatsApp unitelwa chưa cấu hình kết nối ADA",
                SenderPolicy.NONE));

        dispatcher(Mode.WHITELIST).dispatchDue(NOW);

        verify(store).finish(eq(100L), eq("FAILED"), eq(0), eq("unitelwa"), isNull(), contains("chưa cấu hình"), isNull(), any());
        verify(whatsApp, never()).sendTemplate(any(), any());
    }

    // ── USSD Push (API 09) ─────────────────────────────────────────────────────────────────────────────────────

    static CampaignAction ussdAction(String id, int delay, String programId) {
        return new CampaignAction(id, ActionType.NOTIFICATION_USSD, delay, null, null, null, programId, null, null, null,
                null, null);
    }

    static final UssdGateway.Target USSD_TARGET = new UssdGateway.Target("http://ussd/ussd-push-api", "campaign", "pw",
            Duration.ofSeconds(15));
    static final UssdGatewayService.EngineTarget USSD_OK = new UssdGatewayService.EngineTarget(USSD_TARGET, null);

    Campaign ussdCampaign(String programId) {
        return campaign(List.of(new ActionGroup("gA", "Nhóm A", 100, false, GroupMode.SEQUENTIAL,
                List.of(ussdAction("a1", 0, programId)))), null);
    }

    static UssdGateway.PushResult pushed(String result) {
        return new UssdGateway.PushResult("CP00007", 42, "UC-100", 1, "INSERTED".equals(result) ? 1 : 0,
                "DUPLICATE".equals(result) ? 1 : 0, List.of(new UssdGateway.PushItem(0, 9001L, result)));
    }

    @Test
    @DisplayName("USSD: gọi API 09 một số, campaignId = mã chiến dịch, batchId = UC-<id dòng>, hạn gửi = ngày kết thúc; INSERTED → SENT, tính phí")
    void ussdSent() {
        oneDueRow(0);
        Campaign c = ussdCampaign("42");
        // bộ máy so với giờ thật lúc gửi, không phải NOW của lượt
        Instant end = Instant.now().plus(Duration.ofDays(3)).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        c.setEndAt(end);
        when(campaigns.findById(7L)).thenReturn(Optional.of(c));
        when(store.whitelisted(ISDN)).thenReturn(true);
        when(ussdService.engineTarget()).thenReturn(USSD_OK);
        when(ussd.push(any(), any(), anyLong(), any(), any(), any())).thenReturn(pushed("INSERTED"));

        dispatcher(Mode.WHITELIST).dispatchDue(NOW);

        verify(ussd).push(USSD_TARGET, "CP00007", 42L, "UC-100", end.atZone(Times.ZONE).toOffsetDateTime(), List.of(ISDN));
        verify(store).finish(eq(100L), eq("SENT"), eq(1), eq("P42"), eq("INSERTED"), contains("queueId 9001"), any(), any());
        verify(store).charge(eq(100L), any(), eq(1), any());
        verify(mtGateway, never()).sendMt(any(), any(), any(), any());
    }

    @Test
    @DisplayName("USSD: lô đã gửi từ trước (DUPLICATE) vẫn là SENT; không có ngày kết thúc → hạn gửi sau 24 giờ")
    void ussdDuplicateAndDefaultExpiry() {
        Campaign c = ussdCampaign("42");
        assertThat(CampaignDispatcher.ussdExpiresAt(c, NOW).toInstant()).isEqualTo(NOW.plus(Duration.ofHours(24)));
        assertThat(CampaignDispatcher.ussdExpiresAt(c, NOW).getOffset().getTotalSeconds()).isEqualTo(7 * 3600);
        c.setEndAt(NOW.minusSeconds(10));
        assertThat(CampaignDispatcher.ussdExpiresAt(c, NOW).toInstant()).isEqualTo(NOW.plus(Duration.ofHours(24)));

        oneDueRow(1);
        when(campaigns.findById(7L)).thenReturn(Optional.of(c));
        when(store.whitelisted(ISDN)).thenReturn(true);
        when(ussdService.engineTarget()).thenReturn(USSD_OK);
        when(ussd.push(any(), any(), anyLong(), any(), any(), any())).thenReturn(pushed("DUPLICATE"));

        dispatcher(Mode.WHITELIST).dispatchDue(NOW);

        verify(store).finish(eq(100L), eq("SENT"), eq(2), eq("P42"), eq("DUPLICATE"), contains("đã gửi từ trước"), any(), any());
    }

    @Test
    @DisplayName("USSD: USSD từ chối (409 SCRIPT_INACTIVE) → FAILED, không gửi lại; hết thời gian chờ / 5xx → gửi lại cùng batchId")
    void ussdRejectedAndRetry() {
        oneDueRow(0);
        when(campaigns.findById(7L)).thenReturn(Optional.of(ussdCampaign("42")));
        when(store.whitelisted(ISDN)).thenReturn(true);
        when(ussdService.engineTarget()).thenReturn(USSD_OK);
        when(ussd.push(any(), any(), anyLong(), any(), any(), any())).thenThrow(new UssdException(UssdException.Kind.REJECTED,
                409, "SCRIPT_INACTIVE", "Script is disabled", "programId", "rid-1"));

        dispatcher(Mode.WHITELIST).dispatchDue(NOW);
        verify(store).finish(eq(100L), eq("FAILED"), eq(1), eq("P42"), eq("SCRIPT_INACTIVE"), contains("rid-1"), isNull(), any());

        reset(ussd);
        when(ussd.push(any(), any(), anyLong(), any(), any(), any())).thenThrow(new UssdException(UssdException.Kind.TIMEOUT,
                "Quá 15 giây không phản hồi"));
        dispatcher(Mode.WHITELIST).dispatchDue(NOW);
        verify(store).reschedule(eq(100L), any(), eq(1), eq("P42"), eq("TIMEOUT"), contains("gửi lại"), any());
    }

    @Test
    @DisplayName("USSD: kết nối chưa cấu hình / đang tắt hoặc hành động chưa chọn kịch bản → FAILED kèm lý do, không gọi USSD")
    void ussdNotConfiguredOrNoScript() {
        oneDueRow(0);
        when(campaigns.findById(7L)).thenReturn(Optional.of(ussdCampaign("42")));
        when(store.whitelisted(ISDN)).thenReturn(true);
        when(ussdService.engineTarget()).thenReturn(new UssdGatewayService.EngineTarget(null, "Kết nối USSD Push đang tắt"));

        dispatcher(Mode.WHITELIST).dispatchDue(NOW);
        verify(store).finish(eq(100L), eq("FAILED"), eq(0), isNull(), isNull(), eq("Kết nối USSD Push đang tắt"), isNull(), any());

        when(campaigns.findById(7L)).thenReturn(Optional.of(ussdCampaign(null)));
        dispatcher(Mode.WHITELIST).dispatchDue(NOW);
        verify(store).finish(eq(100L), eq("FAILED"), eq(0), isNull(), isNull(), contains("chưa chọn kịch bản"), isNull(), any());
        verify(ussd, never()).push(any(), any(), anyLong(), any(), any(), any());
    }

    @Test
    @DisplayName("USSD: lỗi gửi lại được chỉ gồm hết thời gian chờ, không kết nối được và USSD lỗi 5xx")
    void ussdRetryableKinds() {
        for (UssdException.Kind k : UssdException.Kind.values()) {
            boolean expected = k == UssdException.Kind.TIMEOUT || k == UssdException.Kind.UNREACHABLE
                    || k == UssdException.Kind.SERVER_ERROR;
            assertThat(CampaignDispatcher.ussdRetryable(new UssdException(k, "x"))).as(k.name()).isEqualTo(expected);
        }
    }

    // ── Cộng tài nguyên qua CGGW ───────────────────────────────────────────────────────────────────────────────

    static final com.unitel.unicampaign.domain.charging.ChargingGateway.Target CG_TARGET =
            new com.unitel.unicampaign.domain.charging.ChargingGateway.Target("http://cggw/vcgw", "Unitel_Campaign", "pw",
                    "unitel", "Unitel_Campaign", Duration.ofSeconds(10), Duration.ofSeconds(10));
    static final com.unitel.unicampaign.domain.charging.ChargingGatewayService.EngineTarget CG_OK =
            new com.unitel.unicampaign.domain.charging.ChargingGatewayService.EngineTarget(CG_TARGET, "ModifyBalReturnAllBal", null);

    static CampaignAction gift(String id, ActionType type, String amount, Integer validityDays) {
        return new CampaignAction(id, type, 0, null, null, null, null, amount == null ? null : new BigDecimal(amount), null,
                validityDays, null, null);
    }

    Campaign giftCampaign(CampaignAction... actions) {
        return campaign(List.of(new ActionGroup("gA", "Nhóm A", 100, false, GroupMode.SEQUENTIAL, List.of(actions))), null);
    }

    static com.unitel.unicampaign.domain.charging.ChargingGateway.Result cgResult(ConnectionTestCode code, String ret, String err,
                                                                                  String detail) {
        return new com.unitel.unicampaign.domain.charging.ChargingGateway.Result(code, detail, 40L, ret, err, null);
    }

    @Test
    @DisplayName("CGGW: Cộng data khuyến mại → processCharging BalTypeID 19, AddDays = hạn dùng, contents đủ 5 trường; ErrorCode 0|… → SENT, tính phí")
    void giftSent() {
        oneDueRow(0);
        when(campaigns.findById(7L)).thenReturn(Optional.of(giftCampaign(gift("a1", ActionType.ADD_DATA, "500", 30))));
        when(store.whitelisted(ISDN)).thenReturn(true);
        when(charging.engineTarget()).thenReturn(CG_OK);
        when(charging.engineCharge(eq(CG_OK), eq(ISDN), eq(19), eq(500L), eq(30), any(), any(), any()))
                .thenReturn(cgResult(ConnectionTestCode.OK, "0", "0|15000", "CGGW chấp nhận: ErrorCode=0|15000"));

        dispatcher(Mode.WHITELIST).dispatchDue(NOW);

        org.mockito.ArgumentCaptor<String> contents = org.mockito.ArgumentCaptor.forClass(String.class);
        org.mockito.ArgumentCaptor<String> requestId = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(charging).engineCharge(eq(CG_OK), eq(ISDN), eq(19), eq(500L), eq(30), contents.capture(), requestId.capture(), any());
        assertThat(contents.getValue()).isEqualTo("GIFT;WEB;UNICAMPAIGN;CP00007;ADD_DATA");
        assertThat(requestId.getValue()).startsWith(ISDN + "_").endsWith("_100");
        verify(store).finish(eq(100L), eq("SENT"), eq(1), isNull(), eq("0|15000"), contains("BalTypeID 19"), any(), any());
        verify(store).charge(eq(100L), any(), eq(1), any());
        // quà không bị giới hạn tần suất: dùng bản skipReason bỏ Frequency Cap
        verify(guard).skipReason(eq(ISDN), any(), any(), eq(false));
        verify(mtGateway, never()).sendMt(any(), any(), any(), any());
    }

    @Test
    @DisplayName("CGGW: Cộng tiền tài khoản chính → BalTypeID 1, AddDays 0; không nhập hạn dùng → AddDays mặc định 7")
    void giftBalTypeAndAddDays() {
        when(store.claimDue(any(), eq(50))).thenReturn(List.of(new SendRow(100L, 7L, 1L, "a1", ISDN, 0),
                new SendRow(101L, 7L, 1L, "a2", "8562055510002", 0)));
        when(settings.get()).thenReturn(global());
        when(campaigns.findById(7L)).thenReturn(Optional.of(giftCampaign(gift("a1", ActionType.ADD_MONEY, "10000", null),
                gift("a2", ActionType.ADD_CALL_MINUTES, "30", null))));
        when(store.whitelisted(any())).thenReturn(true);
        when(charging.engineTarget()).thenReturn(CG_OK);
        when(charging.engineCharge(any(), any(), anyInt(), anyLong(), anyInt(), any(), any(), any()))
                .thenReturn(cgResult(ConnectionTestCode.OK, "0", "0", "CGGW chấp nhận: ErrorCode=0"));

        dispatcher(Mode.WHITELIST).dispatchDue(NOW);

        verify(charging).engineCharge(eq(CG_OK), eq(ISDN), eq(1), eq(10000L), eq(0), eq("GIFT;WEB;UNICAMPAIGN;CP00007;ADD_MONEY"), any(), any());
        verify(charging).engineCharge(eq(CG_OK), eq("8562055510002"), eq(14), eq(30L), eq(7), any(), any(), any());
        verify(charging, org.mockito.Mockito.times(1)).engineTarget();
    }

    @Test
    @DisplayName("CGGW: hai lượt cộng liên tiếp cho cùng một số → lượt sau chờ sang giây kế tiếp (CGGW từ chối reqTime trùng)")
    void giftSameIsdnWaitsNextSecond() {
        when(store.claimDue(any(), eq(50))).thenReturn(List.of(new SendRow(100L, 7L, 1L, "a1", ISDN, 0),
                new SendRow(101L, 7L, 1L, "a2", ISDN, 0)));
        when(settings.get()).thenReturn(global());
        when(campaigns.findById(7L)).thenReturn(Optional.of(giftCampaign(gift("a1", ActionType.ADD_DATA, "100", null),
                gift("a2", ActionType.ADD_SMS, "100", null))));
        when(store.whitelisted(ISDN)).thenReturn(true);
        when(charging.engineTarget()).thenReturn(CG_OK);
        when(charging.engineCharge(any(), any(), anyInt(), anyLong(), anyInt(), any(), any(), any()))
                .thenReturn(cgResult(ConnectionTestCode.OK, "0", "0", "ok"));
        List<Long> sleeps = new java.util.ArrayList<>();
        CampaignDispatcher d = new CampaignDispatcher(campaigns, store, senders, settings, mtGateway, whatsApp, priceQuotes,
                campaignService, guard, charging, ussdService, ussd, TX, Mode.WHITELIST, 50, 1000, sleeps::add);

        d.dispatchDue(NOW);

        org.mockito.ArgumentCaptor<Instant> at = org.mockito.ArgumentCaptor.forClass(Instant.class);
        verify(charging, org.mockito.Mockito.times(2)).engineCharge(any(), eq(ISDN), anyInt(), anyLong(), anyInt(), any(), any(), at.capture());
        assertThat(at.getAllValues().get(1).getEpochSecond()).isGreaterThan(at.getAllValues().get(0).getEpochSecond());
    }

    @Test
    @DisplayName("CGGW: chưa cấu hình / đang tắt → FAILED kèm lý do, không gọi, không tính phí")
    void giftGatewayOff() {
        oneDueRow(0);
        when(campaigns.findById(7L)).thenReturn(Optional.of(giftCampaign(gift("a1", ActionType.ADD_SMS, "10", null))));
        when(store.whitelisted(ISDN)).thenReturn(true);
        when(charging.engineTarget()).thenReturn(new com.unitel.unicampaign.domain.charging.ChargingGatewayService.EngineTarget(
                null, null, "Kết nối CGGW đang tắt (Cho phép engine gọi CGGW)"));

        dispatcher(Mode.WHITELIST).dispatchDue(NOW);

        verify(store).finish(eq(100L), eq("FAILED"), eq(0), isNull(), isNull(), contains("đang tắt"), isNull(), any());
        verify(charging, never()).engineCharge(any(), any(), anyInt(), anyLong(), anyInt(), any(), any(), any());
        verify(store, never()).charge(anyLong(), any(), anyInt(), any());
    }

    @Test
    @DisplayName("CGGW: từ chối (mã trong return, ErrorCode rỗng) → FAILED mã 203, không gửi lại; từ chối kết nối → gửi lại")
    void giftRejectedAndRetry() {
        oneDueRow(0);
        when(campaigns.findById(7L)).thenReturn(Optional.of(giftCampaign(gift("a1", ActionType.ADD_PROMOTION, "5000", 7))));
        when(store.whitelisted(ISDN)).thenReturn(true);
        when(charging.engineTarget()).thenReturn(CG_OK);
        when(charging.engineCharge(any(), any(), anyInt(), anyLong(), anyInt(), any(), any(), any())).thenReturn(
                cgResult(ConnectionTestCode.REJECTED, "203", "", "CGGW không chấp nhận: return=203, ErrorCode=(rỗng)"));

        dispatcher(Mode.WHITELIST).dispatchDue(NOW);
        verify(charging).engineCharge(eq(CG_OK), eq(ISDN), eq(24), eq(5000L), eq(7), any(), any(), any());
        verify(store).finish(eq(100L), eq("FAILED"), eq(1), isNull(), eq("203"), contains("return=203"), isNull(), any());

        when(charging.engineCharge(any(), any(), anyInt(), anyLong(), anyInt(), any(), any(), any())).thenReturn(
                cgResult(ConnectionTestCode.REFUSED, null, null, "Connection refused"));
        dispatcher(Mode.WHITELIST).dispatchDue(NOW);
        verify(store).reschedule(eq(100L), any(), eq(1), isNull(), eq("REFUSED"), contains("gửi lại"), any());
    }

    @Test
    @DisplayName("CGGW: số lượng lẻ / ngoài 1..999999 → FAILED, không gọi CGGW; ngoài whitelist → SKIPPED")
    void giftInvalidAmountAndWhitelist() {
        oneDueRow(0);
        when(campaigns.findById(7L)).thenReturn(Optional.of(giftCampaign(gift("a1", ActionType.ADD_DATA, "1.5", null))));

        dispatcher(Mode.WHITELIST).dispatchDue(NOW);
        verify(store).finish(eq(100L), eq("FAILED"), eq(0), isNull(), isNull(), contains("số nguyên"), isNull(), any());

        when(campaigns.findById(7L)).thenReturn(Optional.of(giftCampaign(gift("a1", ActionType.ADD_DATA, "100", null))));
        when(store.whitelisted(ISDN)).thenReturn(false);
        dispatcher(Mode.WHITELIST).dispatchDue(NOW);
        verify(store).finish(eq(100L), eq("SKIPPED"), eq(0), isNull(), isNull(), contains("whitelist"), isNull(), any());
        verify(charging, never()).engineCharge(any(), any(), anyInt(), anyLong(), anyInt(), any(), any(), any());
    }

    @Test
    @DisplayName("Số lượng quà: số nguyên 1..999999 hợp lệ; 0, số lẻ, 1 000 000, trống → không hợp lệ")
    void giftAmountRule() {
        assertThat(CampaignDispatcher.giftAmount(gift("a", ActionType.ADD_DATA, "1", null))).isEqualTo(1L);
        assertThat(CampaignDispatcher.giftAmount(gift("a", ActionType.ADD_DATA, "999999.00", null))).isEqualTo(999_999L);
        assertThat(CampaignDispatcher.giftAmount(gift("a", ActionType.ADD_DATA, "0", null))).isNull();
        assertThat(CampaignDispatcher.giftAmount(gift("a", ActionType.ADD_DATA, "2.5", null))).isNull();
        assertThat(CampaignDispatcher.giftAmount(gift("a", ActionType.ADD_DATA, "1000000", null))).isNull();
        assertThat(CampaignDispatcher.giftAmount(gift("a", ActionType.ADD_DATA, null, null))).isNull();
    }

    static Campaign campaign(List<ActionGroup> groups, SilentHours silent) {
        Campaign c = new Campaign();
        c.setId(7L);
        c.setCode("CP00007");
        c.setWorkspaceId(1L);
        c.setStatus(CampaignStatus.RUNNING);
        c.setMode(CampaignMode.OFFICIAL);
        Segment s = new Segment();
        s.setId(17L);
        c.setSegment(s);
        c.setActionGroups(groups);
        c.setSchedule(new CampaignSchedule(CampaignEnums.ScheduleType.NOW, null, null, null, null, null, null, silent, null, null));
        return c;
    }

    static Campaign smsCampaign() {
        return campaign(List.of(new ActionGroup("gA", "Nhóm A", 100, false, GroupMode.SEQUENTIAL,
                List.of(sms("a1", 0, "unitel", "Ưu đãi data {{tại đây}}", List.of(new TrackingLink("tại đây", "https://u.la/x")))))), null);
    }

    static NotificationSetting global() {
        NotificationSetting g = new NotificationSetting();
        g.setRetryMaxAttempts(2);
        g.setRetryIntervalMinutes(5);
        g.setSilentHoursEnabled(false);
        return g;
    }

    static final MtGateway.SoapTarget TARGET = new MtGateway.SoapTarget("http://gw/Service.asmx", "u", "p", "svc", "0", "1");

    void route(SenderPolicy policy) {
        when(senders.smsRoute(1L, "unitel")).thenReturn(new SmsRoute("Unitel", TARGET, null, policy));
    }

    void oneDueRow(int attempts) {
        when(store.claimDue(any(), eq(50))).thenReturn(List.of(new SendRow(100L, 7L, 1L, "a1", ISDN, attempts)));
        when(settings.get()).thenReturn(global());
    }

    // ── Lập danh sách gửi ──────────────────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("Lập danh sách: chia nhóm theo %, bỏ nhóm đối chứng và hành động bộ máy chưa xử lý (nạp tiền U-Money); USSD vào kênh USSD, cộng tài nguyên vào kênh CGGW; tuần tự cộng dồn thời gian chờ, song song tính riêng")
    void planSplitsGroupsAndDelays() {
        Campaign c = campaign(List.of(
                new ActionGroup("gA", "Nhóm A", 60, false, GroupMode.SEQUENTIAL, List.of(
                        sms("a1", 0, "Unitel", "tin 1", null), other("a2", ActionType.ADD_DATA, 30), sms("a3", 60, "Unitel", "tin 3", null))),
                new ActionGroup("gB", "Nhóm B", 30, false, GroupMode.PARALLEL, List.of(
                        sms("b1", 10, "Unitel", "tin B", null), other("b2", ActionType.TOP_UP, 0),
                        wa("b3", 5, "UnitelWA", "promo_v1"), ussdAction("b4", 0, "42"))),
                new ActionGroup("gC", "Đối chứng", 10, true, GroupMode.SEQUENTIAL, List.of(sms("c1", 0, "Unitel", "không gửi", null)))), null);
        c.setMode(CampaignMode.TEST);
        c.setTestLimit(5);
        when(store.campaignsToPlan()).thenReturn(List.of(7L));
        when(campaigns.findById(7L)).thenReturn(Optional.of(c));

        dispatcher(Mode.WHITELIST).planDue(NOW);

        verify(store).plan(7L, 1L, 17L, 5L, 0, 60, "gA", "a1", 1, "SMS", NOW, NOW);
        verify(store).plan(7L, 1L, 17L, 5L, 0, 60, "gA", "a3", 3, "SMS", NOW.plus(Duration.ofMinutes(90)), NOW);
        verify(store).plan(7L, 1L, 17L, 5L, 60, 90, "gB", "b1", 1, "SMS", NOW.plus(Duration.ofMinutes(10)), NOW);
        verify(store).plan(7L, 1L, 17L, 5L, 60, 90, "gB", "b3", 3, "WHATSAPP", NOW.plus(Duration.ofMinutes(5)), NOW);
        verify(store).plan(7L, 1L, 17L, 5L, 0, 60, "gA", "a2", 2, "CGGW", NOW.plus(Duration.ofMinutes(30)), NOW);
        verify(store).plan(7L, 1L, 17L, 5L, 60, 90, "gB", "b4", 4, "USSD", NOW, NOW);
        verify(store, never()).plan(anyLong(), anyLong(), anyLong(), any(), anyInt(), anyInt(), anyString(), eq("b2"), anyInt(), anyString(), any(), any());
        verify(store, never()).plan(anyLong(), anyLong(), anyLong(), any(), anyInt(), anyInt(), eq("gC"), anyString(), anyInt(), anyString(), any(), any());
        verify(store).markPlanned(7L, NOW);
    }

    @Test
    @DisplayName("Chế độ OFF: không lập danh sách, không gửi")
    void offDoesNothing() {
        CampaignDispatcher d = dispatcher(Mode.OFF);
        assertThat(d.planDue(NOW)).isZero();
        assertThat(d.dispatchDue(NOW)).isZero();
        verify(store, never()).campaignsToPlan();
        verify(store, never()).claimDue(any(), anyInt());
    }

    @Test
    @DisplayName("parseMode: không phân biệt hoa thường; giá trị lạ → WHITELIST (an toàn)")
    void parseMode() {
        assertThat(CampaignDispatcher.parseMode("all")).isEqualTo(Mode.ALL);
        assertThat(CampaignDispatcher.parseMode(" off ")).isEqualTo(Mode.OFF);
        assertThat(CampaignDispatcher.parseMode("everyone")).isEqualTo(Mode.WHITELIST);
        assertThat(CampaignDispatcher.parseMode(null)).isEqualTo(Mode.WHITELIST);
    }

    // ── Gửi ─────────────────────────────────────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("Gửi: nguồn = mã đầu số đã lưu, link thành \"chữ URL\"; sendMTResult=0 → SENT")
    void sendsAndRecordsSent() {
        oneDueRow(0);
        when(campaigns.findById(7L)).thenReturn(Optional.of(smsCampaign()));
        when(store.whitelisted(ISDN)).thenReturn(true);
        route(SenderPolicy.NONE);
        when(mtGateway.sendMt(TARGET, "Unitel", ISDN, "Ưu đãi data tại đây https://u.la/x"))
                .thenReturn(new MtGateway.SendResult(ConnectionTestCode.OK, "Gateway đã nhận yêu cầu, sendMTResult=0", 20L, "0"));

        assertThat(dispatcher(Mode.WHITELIST).dispatchDue(NOW)).isEqualTo(1);

        verify(store).skipFinished(NOW);
        verify(store).finish(eq(100L), eq("SENT"), eq(1), eq("Unitel"), eq("0"), contains("sendMTResult=0"), any(), any());
    }

    @Test
    @DisplayName("WHITELIST: số không có trong whitelist bắn thử → SKIPPED, không gọi gateway")
    void whitelistGate() {
        oneDueRow(0);
        when(campaigns.findById(7L)).thenReturn(Optional.of(smsCampaign()));
        when(store.whitelisted(ISDN)).thenReturn(false);

        dispatcher(Mode.WHITELIST).dispatchDue(NOW);

        verify(store).finish(eq(100L), eq("SKIPPED"), eq(0), isNull(), isNull(), contains("whitelist"), isNull(), any());
        verify(mtGateway, never()).sendMt(any(), any(), any(), any());
    }

    @Test
    @DisplayName("ALL: không kiểm whitelist; thuộc tệp chiến dịch loại trừ đang chạy → SKIPPED")
    void allModeAndExclusion() {
        oneDueRow(0);
        Campaign c = smsCampaign();
        c.setExcludeCampaignIds(List.of(3L));
        when(campaigns.findById(7L)).thenReturn(Optional.of(c));
        when(store.excludedBy(ISDN, List.of(3L))).thenReturn("CP00003");

        dispatcher(Mode.ALL).dispatchDue(NOW);

        verify(store, never()).whitelisted(any());
        verify(store).finish(eq(100L), eq("SKIPPED"), eq(0), isNull(), isNull(), contains("CP00003"), isNull(), any());
        verify(mtGateway, never()).sendMt(any(), any(), any(), any());
    }

    @Test
    @DisplayName("Chống làm phiền (BR-06.18): ContactGuard trả lý do → SKIPPED kèm lý do, không gọi gateway, không tính phí")
    void contactGuardSkips() {
        oneDueRow(0);
        when(campaigns.findById(7L)).thenReturn(Optional.of(smsCampaign()));
        com.unitel.unicampaign.domain.contact.ContactPolicy p = new com.unitel.unicampaign.domain.contact.ContactPolicy(
                2, null, List.of(), List.of(), null, null);
        when(guard.policy()).thenReturn(p);
        when(guard.skipReason(eq(ISDN), eq(p), any())).thenReturn("Đã nhận đủ 2 tin trong ngày (giới hạn tần suất)");

        dispatcher(Mode.ALL).dispatchDue(NOW);

        verify(store).finish(eq(100L), eq("SKIPPED"), eq(0), isNull(), isNull(), contains("giới hạn tần suất"), isNull(), any());
        verify(mtGateway, never()).sendMt(any(), any(), any(), any());
        verify(store, never()).charge(anyLong(), any(), anyInt(), any());
    }

    @Test
    @DisplayName("Đầu số không dùng được / nội dung lỗi → FAILED kèm lý do")
    void routeAndContentProblems() {
        oneDueRow(0);
        when(campaigns.findById(7L)).thenReturn(Optional.of(smsCampaign()));
        when(store.whitelisted(ISDN)).thenReturn(true);
        when(senders.smsRoute(1L, "unitel")).thenReturn(new SmsRoute("unitel", null, "Đầu số unitel không có, đang tắt"));

        dispatcher(Mode.WHITELIST).dispatchDue(NOW);
        verify(store).finish(eq(100L), eq("FAILED"), eq(0), eq("unitel"), isNull(), contains("đang tắt"), isNull(), any());

        when(campaigns.findById(7L)).thenReturn(Optional.of(campaign(List.of(new ActionGroup("gA", "A", 100, false,
                GroupMode.SEQUENTIAL, List.of(sms("a1", 0, "", "nội dung", null)))), null)));
        dispatcher(Mode.WHITELIST).dispatchDue(NOW);
        verify(store).finish(eq(100L), eq("FAILED"), eq(0), isNull(), isNull(), contains("chưa chọn đầu số"), isNull(), any());
    }

    @Test
    @DisplayName("Khung giờ không gửi của chiến dịch đang hiệu lực → dời lịch, không gửi")
    void silentHoursPostpone() {
        oneDueRow(0);
        LocalTime cur = Instant.now().atZone(Times.ZONE).toLocalTime();
        DateTimeFormatter f = DateTimeFormatter.ofPattern("HH:mm");
        Campaign c = campaign(smsCampaign().getActionGroups(),
                new SilentHours(true, cur.minusHours(1).format(f), cur.plusHours(1).format(f)));
        when(campaigns.findById(7L)).thenReturn(Optional.of(c));
        when(store.whitelisted(ISDN)).thenReturn(true);
        route(SenderPolicy.NONE);

        dispatcher(Mode.WHITELIST).dispatchDue(NOW);

        verify(store).reschedule(eq(100L), any(), eq(0), eq("Unitel"), isNull(), contains("Khung giờ không gửi"), any());
        verify(mtGateway, never()).sendMt(any(), any(), any(), any());
    }

    @Test
    @DisplayName("Đầu số đã đạt hạn mức ngày → dời sang 00:00 hôm sau (giờ Lào)")
    void dailyLimitPostpone() {
        oneDueRow(0);
        when(campaigns.findById(7L)).thenReturn(Optional.of(smsCampaign()));
        when(store.whitelisted(ISDN)).thenReturn(true);
        route(new SenderPolicy(null, null, null, null, null, 3L, null));
        when(store.sentBySenderSince(eq("SMS"), eq("Unitel"), any())).thenReturn(3L);

        dispatcher(Mode.WHITELIST).dispatchDue(NOW);

        Instant tomorrow = LocalDate.now(Times.ZONE).plusDays(1).atStartOfDay(Times.ZONE).toInstant();
        verify(store).reschedule(eq(100L), eq(tomorrow), eq(0), eq("Unitel"), isNull(), contains("hạn mức 3 tin/ngày"), any());
        verify(mtGateway, never()).sendMt(any(), any(), any(), any());
    }

    @Test
    @DisplayName("Không kết nối được gateway → gửi lại theo cấu hình (2 lần, cách 5 phút); hết lượt → FAILED")
    void retryThenFail() {
        oneDueRow(0);
        when(campaigns.findById(7L)).thenReturn(Optional.of(smsCampaign()));
        when(store.whitelisted(ISDN)).thenReturn(true);
        route(SenderPolicy.NONE);
        when(mtGateway.sendMt(any(), any(), any(), any()))
                .thenReturn(new MtGateway.SendResult(ConnectionTestCode.REFUSED, "Gateway từ chối kết nối", 3L));

        dispatcher(Mode.WHITELIST).dispatchDue(NOW);
        verify(store).reschedule(eq(100L), any(), eq(1), eq("Unitel"), eq("REFUSED"), contains("gửi lại lúc"), any());

        when(store.claimDue(any(), eq(50))).thenReturn(List.of(new SendRow(100L, 7L, 1L, "a1", ISDN, 2)));
        dispatcher(Mode.WHITELIST).dispatchDue(NOW);
        verify(store).finish(eq(100L), eq("FAILED"), eq(3), eq("Unitel"), eq("REFUSED"), contains("từ chối"), isNull(), any());
    }

    @Test
    @DisplayName("Hết giờ chờ (có thể đã tới gateway) và sendMTResult khác 0 → FAILED, không gửi lại")
    void timeoutAndNonZeroResultNotRetried() {
        oneDueRow(0);
        when(campaigns.findById(7L)).thenReturn(Optional.of(smsCampaign()));
        when(store.whitelisted(ISDN)).thenReturn(true);
        route(SenderPolicy.NONE);
        when(mtGateway.sendMt(any(), any(), any(), any()))
                .thenReturn(new MtGateway.SendResult(ConnectionTestCode.TIMEOUT, "Hết thời gian chờ 15 giây", 15000L));

        dispatcher(Mode.WHITELIST).dispatchDue(NOW);
        verify(store).finish(eq(100L), eq("FAILED"), eq(1), eq("Unitel"), eq("TIMEOUT"), contains("Hết thời gian"), isNull(), any());

        when(mtGateway.sendMt(any(), any(), any(), any()))
                .thenReturn(new MtGateway.SendResult(ConnectionTestCode.OK, "Gateway đã nhận yêu cầu, sendMTResult=5", 20L, "5"));
        dispatcher(Mode.WHITELIST).dispatchDue(NOW);
        verify(store).finish(eq(100L), eq("FAILED"), eq(1), eq("Unitel"), eq("5"), contains("sendMTResult=5"), isNull(), any());
        verify(store, never()).reschedule(anyLong(), any(), anyInt(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("Hành động không còn trong chiến dịch → SKIPPED")
    void missingAction() {
        when(store.claimDue(any(), eq(50))).thenReturn(List.of(new SendRow(100L, 7L, 1L, "khong-co", ISDN, 0)));
        when(settings.get()).thenReturn(global());
        when(campaigns.findById(7L)).thenReturn(Optional.of(smsCampaign()));

        dispatcher(Mode.WHITELIST).dispatchDue(NOW);

        verify(store).finish(eq(100L), eq("SKIPPED"), eq(0), isNull(), isNull(), contains("không còn"), isNull(), any());
    }

    @Test
    @DisplayName("silentUntil: khung qua nửa đêm và khung trong ngày (giờ Lào)")
    void silentUntil() {
        ZonedDateTime night = ZonedDateTime.of(2026, 12, 19, 22, 30, 0, 0, Times.ZONE);
        assertThat(CampaignDispatcher.silentUntil(night.toInstant(), "21:00", "07:00"))
                .isEqualTo(ZonedDateTime.of(2026, 12, 20, 7, 0, 0, 0, Times.ZONE).toInstant());
        ZonedDateTime early = ZonedDateTime.of(2026, 12, 19, 6, 0, 0, 0, Times.ZONE);
        assertThat(CampaignDispatcher.silentUntil(early.toInstant(), "21:00", "07:00"))
                .isEqualTo(ZonedDateTime.of(2026, 12, 19, 7, 0, 0, 0, Times.ZONE).toInstant());
        ZonedDateTime noon = ZonedDateTime.of(2026, 12, 19, 12, 0, 0, 0, Times.ZONE);
        assertThat(CampaignDispatcher.silentUntil(noon.toInstant(), "21:00", "07:00")).isNull();
        assertThat(CampaignDispatcher.silentUntil(noon.toInstant(), "08:00", "17:30"))
                .isEqualTo(ZonedDateTime.of(2026, 12, 19, 17, 30, 0, 0, Times.ZONE).toInstant());
        assertThat(CampaignDispatcher.silentUntil(noon.toInstant(), "", "07:00")).isNull();
        assertThat(CampaignDispatcher.silentUntil(noon.toInstant(), new SilentHours(false, "08:00", "17:30"))).isNull();
    }

    // ── Đã chi & tự dừng khi chạm ngân sách (V34, BR-06.16) ─────────────────────────────────────────────────────

    static Optional<PriceQuote> smsPrice(long unit) {
        PriceQuote q = new PriceQuote();
        q.setId(3L);
        q.setName("Bảng giá 2026");
        PriceQuoteItem it = new PriceQuoteItem();
        it.setActionType(ActionType.NOTIFICATION_SMS);
        it.setUnitPrice(BigDecimal.valueOf(unit));
        q.getItems().add(it);
        return Optional.of(q);
    }

    static final MtGateway.SendResult MT_OK = new MtGateway.SendResult(ConnectionTestCode.OK, "sendMTResult=0", 20L, "0");

    @Test
    @DisplayName("Đã chi: gửi thành công ghi đơn giá × số tin SMS ghép theo bảng giá đang áp dụng")
    void chargesSentMessage() {
        oneDueRow(0);
        when(campaigns.findById(7L)).thenReturn(Optional.of(smsCampaign()));
        when(store.whitelisted(ISDN)).thenReturn(true);
        route(SenderPolicy.NONE);
        when(priceQuotes.active()).thenReturn(smsPrice(100));
        when(mtGateway.sendMt(any(), any(), any(), any())).thenReturn(MT_OK);

        dispatcher(Mode.WHITELIST).dispatchDue(NOW);

        verify(store).charge(100L, BigDecimal.valueOf(100), 1, BigDecimal.valueOf(100));
        verify(campaignService, never()).stopOnBudget(anyLong(), any(), any());
    }

    @Test
    @DisplayName("Đã chi: lỗi sau khi hết lượt gửi lại tính 0 khi bật Hoàn tài nguyên, tính đủ khi tắt; còn gửi lại thì chưa tính")
    void chargesFailedByRefundPolicy() {
        oneDueRow(2);                                   // đã gửi 2 lần, retryMax = 2 → lần này là lần cuối
        NotificationSetting g = global();
        g.setRefundOnFailure(true);
        when(settings.get()).thenReturn(g);
        when(campaigns.findById(7L)).thenReturn(Optional.of(smsCampaign()));
        when(store.whitelisted(ISDN)).thenReturn(true);
        route(SenderPolicy.NONE);
        when(priceQuotes.active()).thenReturn(smsPrice(100));
        when(mtGateway.sendMt(any(), any(), any(), any()))
                .thenReturn(new MtGateway.SendResult(ConnectionTestCode.REFUSED, "Connection refused", 3L, null));

        dispatcher(Mode.WHITELIST).dispatchDue(NOW);
        verify(store).charge(100L, BigDecimal.valueOf(100), 1, BigDecimal.ZERO);

        g.setRefundOnFailure(false);
        dispatcher(Mode.WHITELIST).dispatchDue(NOW);
        verify(store).charge(100L, BigDecimal.valueOf(100), 1, BigDecimal.valueOf(100));

        reset(store);
        when(store.claimDue(any(), eq(50))).thenReturn(List.of(new SendRow(100L, 7L, 1L, "a1", ISDN, 0)));
        when(store.whitelisted(ISDN)).thenReturn(true);
        dispatcher(Mode.WHITELIST).dispatchDue(NOW);  // lần đầu lỗi kết nối → dời gửi lại, chưa phát sinh chi phí
        verify(store).reschedule(eq(100L), any(), eq(1), any(), any(), contains("gửi lại"), any());
        verify(store, never()).charge(anyLong(), any(), anyInt(), any());
    }

    @Test
    @DisplayName("Tự dừng: Đã chi + tin này vượt Ngân sách tối đa → dừng chiến dịch, bỏ qua tin, không gọi gateway; tin sau cùng lượt cũng bị bỏ qua")
    void stopsWhenBudgetWouldBeExceeded() {
        Campaign c = smsCampaign();
        c.setBudgetMax(BigDecimal.valueOf(1000));
        when(store.claimDue(any(), eq(50))).thenReturn(List.of(new SendRow(100L, 7L, 1L, "a1", ISDN, 0),
                new SendRow(101L, 7L, 1L, "a1", "8562055510002", 0)));
        when(settings.get()).thenReturn(global());
        when(campaigns.findById(7L)).thenReturn(Optional.of(c));
        when(store.whitelisted(any())).thenReturn(true);
        when(priceQuotes.active()).thenReturn(smsPrice(100));
        when(store.spent(7L)).thenReturn(BigDecimal.valueOf(950));

        dispatcher(Mode.WHITELIST).dispatchDue(NOW);

        verify(campaignService, times(1)).stopOnBudget(7L, BigDecimal.valueOf(950), BigDecimal.valueOf(1000));
        verify(store).finish(eq(100L), eq("SKIPPED"), eq(0), isNull(), isNull(), contains("chạm ngân sách tối đa"), isNull(), any());
        verify(store).finish(eq(101L), eq("SKIPPED"), eq(0), isNull(), isNull(), contains("chạm ngân sách tối đa"), isNull(), any());
        verify(mtGateway, never()).sendMt(any(), any(), any(), any());
    }

    @Test
    @DisplayName("Ngân sách: tin vừa đủ chạm đúng ngân sách vẫn gửi; tin kế tiếp thì chiến dịch tự dừng")
    void sendsUpToBudgetThenStops() {
        Campaign c = smsCampaign();
        c.setBudgetMax(BigDecimal.valueOf(1000));
        when(store.claimDue(any(), eq(50))).thenReturn(List.of(new SendRow(100L, 7L, 1L, "a1", ISDN, 0),
                new SendRow(101L, 7L, 1L, "a1", "8562055510002", 0)));
        when(settings.get()).thenReturn(global());
        when(campaigns.findById(7L)).thenReturn(Optional.of(c));
        when(store.whitelisted(any())).thenReturn(true);
        route(SenderPolicy.NONE);
        when(priceQuotes.active()).thenReturn(smsPrice(100));
        when(store.spent(7L)).thenReturn(BigDecimal.valueOf(900));
        when(mtGateway.sendMt(any(), any(), any(), any())).thenReturn(MT_OK);

        dispatcher(Mode.WHITELIST).dispatchDue(NOW);

        verify(mtGateway, times(1)).sendMt(any(), any(), eq(ISDN), any());
        verify(store).charge(100L, BigDecimal.valueOf(100), 1, BigDecimal.valueOf(100));
        verify(campaignService).stopOnBudget(7L, BigDecimal.valueOf(1000), BigDecimal.valueOf(1000));
        verify(store).finish(eq(101L), eq("SKIPPED"), eq(0), isNull(), isNull(), contains("chạm ngân sách tối đa"), isNull(), any());
    }

    @Test
    @DisplayName("Ngân sách trống / 0 = không giới hạn: không đọc Đã chi, không tự dừng")
    void noBudgetNoStop() {
        oneDueRow(0);
        when(campaigns.findById(7L)).thenReturn(Optional.of(smsCampaign()));
        when(store.whitelisted(ISDN)).thenReturn(true);
        route(SenderPolicy.NONE);
        when(priceQuotes.active()).thenReturn(smsPrice(100));
        when(mtGateway.sendMt(any(), any(), any(), any())).thenReturn(MT_OK);

        dispatcher(Mode.WHITELIST).dispatchDue(NOW);

        verify(store, never()).spent(anyLong());
        verify(campaignService, never()).stopOnBudget(anyLong(), any(), any());
    }

    @Test
    @DisplayName("Câu ghi chú tự dừng nêu Đã chi và ngân sách, số có dấu chấm nghìn")
    void budgetNote() {
        assertThat(CampaignService.budgetStopNote(new BigDecimal("1250000.0000"), BigDecimal.valueOf(1200000)))
                .isEqualTo("Tự dừng do chạm ngân sách tối đa: Đã chi 1.250.000 ₭, ngân sách tối đa 1.200.000 ₭");
    }
}
