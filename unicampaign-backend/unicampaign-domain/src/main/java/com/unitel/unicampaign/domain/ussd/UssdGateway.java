package com.unitel.unicampaign.domain.ussd;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Port gọi USSD Push API ("Đặc tả API USSD Push" v1.2, 28/12/2026) — cài đặt thật ở unicampaign-infra. Basic Auth,
 * JSON UTF-8, chỉ GET / POST. Đợt 1 chỉ dùng các API đọc kịch bản (01, 02), danh mục Webservice (06, chỉ để dò quyền),
 * gửi lô thuê bao (09) và báo cáo (10). Gọi ra mạng — không gọi trong transaction. Lỗi → {@link UssdException}.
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

    /** Một dòng của API 06 — chỉ dùng để dò quyền ở đợt 1. */
    record WebserviceSummary(long webserviceId, String name, int status) {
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
}
