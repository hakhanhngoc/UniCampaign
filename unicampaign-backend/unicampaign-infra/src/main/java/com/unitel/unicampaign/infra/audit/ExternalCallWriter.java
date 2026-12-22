package com.unitel.unicampaign.infra.audit;

import com.unitel.unicampaign.domain.audit.external.ExternalCallRecord;
import com.unitel.unicampaign.domain.audit.external.ExternalCallSink;
import com.unitel.unicampaign.domain.audit.external.ExternalCallSource;
import com.unitel.unicampaign.infra.bootstrap.DatabaseBootstrap;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.Types;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Ghi LADS_EXTERNAL_CALL bất đồng bộ theo lô: lần gọi ngoài chỉ đưa bản ghi vào hàng đợi (không chờ DB); một luồng nền
 * lấy ra tối đa {@value #BATCH} bản ghi mỗi lần và INSERT một lô. Hàng đợi đầy (DB chậm / hỏng) → bỏ bản ghi, cảnh báo
 * kèm số đã bỏ — không bao giờ làm chậm việc gửi tin.
 * <p>
 * Thân request / response dài hơn {@code max-body-chars} bị cắt; REQUEST_LENGTH / RESPONSE_LENGTH giữ độ dài thật.
 * Ký tự NUL (PostgreSQL TEXT không chứa được) được ghi thành 6 ký tự "\\u0000".
 */
@Component
@Slf4j
public class ExternalCallWriter implements ExternalCallSink {

    static final int BATCH = 200;
    static final int QUEUE = 10_000;

    private static final String INSERT = "INSERT INTO LADS_EXTERNAL_CALL (ID, SYSTEM, OPERATION, METHOD, URL, "
            + "REQUEST_HEADERS, REQUEST_BODY, REQUEST_LENGTH, RESPONSE_STATUS, RESPONSE_HEADERS, RESPONSE_BODY, "
            + "RESPONSE_LENGTH, ERROR, DURATION_MS, STARTED_AT, SOURCE, REQUEST_ID, ACTOR_ID, WORKSPACE_ID) "
            + "VALUES (nextval('LADS_EXTERNAL_CALL_SEQ'), ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

    private final JdbcTemplate jdbc;
    private final DatabaseBootstrap bootstrap;
    private final boolean enabled;
    private final boolean engine;
    private final int maxBody;
    private final BlockingQueue<ExternalCallRecord> queue = new ArrayBlockingQueue<>(QUEUE);
    private final AtomicLong dropped = new AtomicLong();
    private volatile boolean running = true;
    private Thread worker;

    public ExternalCallWriter(JdbcTemplate jdbc, DatabaseBootstrap bootstrap,
                              @Value("${unicampaign.audit.external-log.enabled:true}") boolean enabled,
                              @Value("${unicampaign.audit.external-log.engine:true}") boolean engine,
                              @Value("${unicampaign.audit.external-log.max-body-chars:1000000}") int maxBody) {
        this.jdbc = jdbc;
        this.bootstrap = bootstrap;
        this.enabled = enabled;
        this.engine = engine;
        this.maxBody = Math.max(1000, maxBody);
    }

    @PostConstruct
    void startWorker() {
        log.info("[EXT-LOG] Nhật ký gọi hệ thống ngoài: {}{}", enabled ? "bật" : "TẮT",
                enabled && !engine ? " (không ghi lần gọi của bộ máy chạy nền)" : "");
        worker = new Thread(this::loop, "external-call-writer");
        worker.setDaemon(true);
        worker.start();
    }

    @PreDestroy
    void stop() throws InterruptedException {
        running = false;
        if (worker != null) {
            worker.interrupt();
            worker.join(5000);
        }
        flush(); // phần còn lại trong hàng đợi
    }

    @Override
    public void record(ExternalCallRecord r) {
        if (!enabled || r == null || (!engine && r.source() == ExternalCallSource.ENGINE)) {
            return;
        }
        if (!queue.offer(r)) {
            long n = dropped.incrementAndGet();
            if (n == 1 || n % 1000 == 0) {
                log.warn("[EXT-LOG] Hàng đợi nhật ký gọi ngoài đầy — đã bỏ {} bản ghi", n);
            }
        }
    }

    private void loop() {
        while (running) {
            try {
                ExternalCallRecord first = queue.poll(1, TimeUnit.SECONDS);
                if (first != null) {
                    List<ExternalCallRecord> batch = new ArrayList<>(BATCH);
                    batch.add(first);
                    queue.drainTo(batch, BATCH - 1);
                    write(batch);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            } catch (RuntimeException e) {
                log.warn("[EXT-LOG] Lỗi luồng ghi nhật ký gọi ngoài: {}", e.getMessage());
            }
        }
    }

    /** Ghi hết những gì đang chờ (khi tắt ứng dụng; test). */
    void flush() {
        while (true) {
            List<ExternalCallRecord> batch = new ArrayList<>(BATCH);
            if (queue.drainTo(batch, BATCH) == 0) {
                return;
            }
            write(batch);
        }
    }

    void write(List<ExternalCallRecord> batch) {
        if (!bootstrap.isMigrated()) {
            return; // DB chưa sẵn sàng / chưa có bảng: bỏ, không spam cảnh báo
        }
        try {
            jdbc.batchUpdate(INSERT, batch, batch.size(), (ps, r) -> {
                ps.setString(1, r.system().name());
                ps.setString(2, cut(r.operation(), 64));
                ps.setString(3, cut(r.method(), 16));
                ps.setString(4, text(r.url()));
                ps.setString(5, text(r.requestHeaders()));
                ps.setString(6, text(r.requestBody()));
                setLong(ps, 7, r.requestBody() == null ? null : (long) r.requestBody().length());
                if (r.responseStatus() == null) {
                    ps.setNull(8, Types.INTEGER);
                } else {
                    ps.setInt(8, r.responseStatus());
                }
                ps.setString(9, text(r.responseHeaders()));
                ps.setString(10, text(r.responseBody()));
                setLong(ps, 11, r.responseLength() != null ? r.responseLength()
                        : r.responseBody() == null ? null : (long) r.responseBody().length());
                ps.setString(12, text(r.error()));
                ps.setLong(13, r.durationMs());
                ps.setObject(14, OffsetDateTime.ofInstant(r.startedAt(), ZoneOffset.UTC));
                ps.setString(15, r.source().name());
                ps.setString(16, cut(r.requestId(), 64));
                setLong(ps, 17, r.actorId());
                setLong(ps, 18, r.workspaceId());
            });
        } catch (RuntimeException e) {
            log.warn("[EXT-LOG] Ghi {} bản ghi nhật ký gọi ngoài thất bại: {}", batch.size(), e.getMessage());
        }
    }

    private String text(String s) {
        if (s == null) {
            return null;
        }
        String t = s.length() > maxBody ? s.substring(0, maxBody) : s;
        return t.indexOf('\u0000') >= 0 ? t.replace("\u0000", "\\u0000") : t;
    }

    private static String cut(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max);
    }

    private static void setLong(java.sql.PreparedStatement ps, int i, Long v) throws java.sql.SQLException {
        if (v == null) {
            ps.setNull(i, Types.BIGINT);
        } else {
            ps.setLong(i, v);
        }
    }
}
