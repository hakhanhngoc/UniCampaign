package com.unitel.unicampaign.domain.ussd;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Port gọi USSD Push API ("Đặc tả API USSD Push" v1.2, 28/12/2026) — cài đặt thật ở unicampaign-infra. Basic Auth,
 * JSON UTF-8, chỉ GET / POST. Đợt 1: đọc kịch bản (01, 02), gửi lô thuê bao (09), báo cáo (10). Đợt 2: thêm / sửa /
 * bật tắt kịch bản (03, 04) và Webservice (06, 07, 08). Gọi ra mạng — không gọi trong transaction. Lỗi →
 * {@link UssdException}.
 */
public interface UssdGateway {

    /** Cấu hình đã lưu, mật khẩu đã giải mã. {@code baseUrl} gồm cả {@code /ussd-push-api}, không có "/" cuối. */
    record Target(String baseUrl, String username, String password, Duration timeout) {

        @Override
        public String toString() {
            // không để lộ mật khẩu vào log
            return "UssdTarget[" + baseUrl + ", user=" + username + "]";
        }
    }

    /** Một dòng của API 01. pushType 1 thông báo một chiều, 2 có menu; status 0 tắt, 1 bật. */
    record ScriptSummary(long programId, String name, int pushType, int status) {
    }

    /** Kết quả API 01 — {@code page} bắt đầu từ 1 như USSD. */
    record ScriptPage(int page, int size, long total, List<ScriptSummary> items) {
    }

    record Window(String from, String to, int status) {
    }

    /** Một bước: type 0 mở đầu, 1 kết thúc, 2 menu con, 3 gọi Webservice. */
    record State(long stateId, String name, int type, Integer charSet, String content, Long webserviceId,
                 Long defaultNextStep) {
    }

    record Transition(long fromStateId, String input, long toStateId) {
    }

    /**
     * Kết quả API 02. Tài khoản SCRIPT_ADMIN nhận đủ {@code states} / {@code transitions}; CAMPAIGN_RUN chỉ nhận bản xem
     * trước ({@code content} = tin mở đầu, {@code windows} đang bật, states / transitions rỗng).
     */
    record ScriptDetail(long programId, String name, int pushType, int status, String content, List<Window> windows,
                        List<State> states, List<Transition> transitions) {
    }

    /** Một dòng của API 06 (không bao giờ có tài khoản dịch vụ). webserviceType 1 SOAP, 2 REST; responseType 1 JSON, 2 chuỗi. */
    record WebserviceSummary(long webserviceId, String name, int status, String url, Integer webserviceType,
                             Integer responseType, String errorCodeTag, Integer timeout, String template, String header) {
    }

    // ───── Ghi (đợt 2) ─────

    /** Một bước gửi lên API 03 / 04: stateId âm = bước mới, dương = bước cũ (chỉ API 04). Trường null không được gửi. */
    record StateInput(long stateId, String name, int type, Integer charSet, String content, Long webserviceId,
                      Long defaultNextStep) {
    }

    /** Body đầy đủ của API 03 / API 04 dạng 2. */
    record ScriptInput(String name, int pushType, int status, List<Window> windows, List<StateInput> states,
                       List<Transition> transitions) {
    }

    record StateIdMap(long tempId, long stateId) {
    }

    /** Kết quả API 03 / 04. skippedCount: số thuê bao đang chờ bị bỏ khi tắt (0 khi tạo). */
    record ScriptSaveResult(long programId, int status, int skippedCount, List<StateIdMap> stateIdMap) {
    }

    /** Tài khoản dịch vụ khi gửi API 07 / 08: KEEP bỏ cả hai trường, SET gửi cả hai (bản đã mã hoá), CLEAR gửi cả hai = null. */
    enum Credentials { KEEP, SET, CLEAR }

    /** Body đầy đủ của API 07 / API 08 dạng 2. */
    record WebserviceInput(String name, int status, String url, int webserviceType, Integer responseType,
                           String errorCodeTag, int timeout, String template, String header, Credentials credentials,
                           String username, String password) {

        @Override
        public String toString() {
            return "WebserviceInput[" + name + ", " + url + ", credentials=" + credentials + "]";
        }
    }

    record WebserviceSaveResult(long webserviceId, int status) {
    }

    record PushItem(int index, Long queueId, String result) {
    }

    /** Kết quả API 09: {@code result} của từng số là INSERTED (nhận mới) hoặc DUPLICATE (đã có từ trước). */
    record PushResult(String campaignId, long programId, String batchId, int receivedCount, int insertedCount,
                      int duplicateCount, List<PushItem> items) {
    }

    record Choice(String input, String nextStateName, long totalSubscribers) {
    }

    record Menu(long stateId, String stateName, List<Choice> choices) {
    }

    record ProgramReport(long programId, String programName, List<Menu> menus) {
    }

    /** Kết quả API 10 — mọi số đếm là số thuê bao khác nhau. */
    record Report(String campaignId, long totalPushed, long totalResponded, long totalRegisterSuccess,
                  long totalRegisterFailed, long totalRegisterUnknown, List<ProgramReport> programs) {
    }

    /**
     * API 01 {@code GET /v1/scripts}.
     *
     * @param status   null = cả hai; tài khoản chỉ có CAMPAIGN_RUN truyền 0 sẽ bị từ chối
     * @param pushType null = cả hai
     * @param page     từ 1
     * @param size     1..100
     */
    ScriptPage listScripts(Target target, String keyword, Integer status, Integer pushType, int page, int size);

    /** API 02 {@code GET /v1/scripts/{id}}. */
    ScriptDetail getScript(Target target, long programId);

    /** API 06 {@code GET /v1/webservices}. */
    List<WebserviceSummary> listWebservices(Target target);

    /**
     * API 09 {@code POST /v1/ussd/requests}: đưa tối đa 500 số vào hàng chờ. Gửi lại cùng {@code batchId} không gửi thêm
     * (trả DUPLICATE với queueId cũ). HTTP 200 chỉ có nghĩa là đã vào hàng chờ.
     */
    PushResult push(Target target, String campaignId, long programId, String batchId, OffsetDateTime expiresAt,
                    List<String> isdns);

    /** API 10 {@code GET /v1/ussd/reports?campaignId=}. */
    Report report(Target target, String campaignId);

    /** API 03 {@code POST /v1/scripts}. Mất kết nối trước khi có phản hồi → có thể đã tạo, kiểm tra bằng API 01 trước khi gửi lại. */
    ScriptSaveResult createScript(Target target, ScriptInput input);

    /** API 04 dạng 2 — thay toàn bộ nội dung; kịch bản phải đang tắt. */
    ScriptSaveResult updateScript(Target target, long programId, ScriptInput input);

    /** API 04 dạng 1 — chỉ {@code status}. Tắt bỏ mọi thuê bao đang chờ, không khôi phục. */
    ScriptSaveResult setScriptStatus(Target target, long programId, int status);

    /** API 07 {@code POST /v1/webservices}. */
    WebserviceSaveResult createWebservice(Target target, WebserviceInput input);

    /** API 08 dạng 2. */
    WebserviceSaveResult updateWebservice(Target target, long webserviceId, WebserviceInput input);

    /** API 08 dạng 1. */
    WebserviceSaveResult setWebserviceStatus(Target target, long webserviceId, int status);
}
