package com.unitel.unicampaign.api.notification;

import com.unitel.unicampaign.domain.notification.NotificationPush;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Kênh đẩy tức thời (SSE) của chuông thông báo (SRS BR-23.4). Mỗi người dùng có thể mở nhiều kết nối (nhiều tab); sự kiện
 * chỉ báo "có thay đổi" kèm workspace, FE tự tải lại. Giữ trong bộ nhớ của một BE — chạy nhiều bản BE thì cần thêm kênh
 * phát chung (chưa cần: triển khai hiện tại một container).
 * <p>
 * Kết nối tự đóng sau {@link #TIMEOUT} để trình duyệt mở lại bằng access token mới (khoá tài khoản / hết phiên có hiệu
 * lực trong tối đa chừng ấy). Nhịp giữ kết nối mỗi 25 giây để proxy (nginx 300 s) không cắt.
 */
@Component
@Slf4j
public class NotificationStreams implements NotificationPush {

    static final Duration TIMEOUT = Duration.ofMinutes(30);
    /** Tối đa kết nối đồng thời mỗi người dùng; vượt thì đóng kết nối cũ nhất. */
    static final int MAX_PER_USER = 8;

    private final Map<Long, List<SseEmitter>> byUser = new ConcurrentHashMap<>();

    public SseEmitter open(long userId) {
        SseEmitter emitter = new SseEmitter(TIMEOUT.toMillis());
        List<SseEmitter> list = byUser.computeIfAbsent(userId, k -> new CopyOnWriteArrayList<>());
        list.add(emitter);
        while (list.size() > MAX_PER_USER) {
            SseEmitter oldest = list.remove(0);
            oldest.complete();
        }
        Runnable drop = () -> remove(userId, emitter);
        emitter.onCompletion(drop);
        emitter.onTimeout(() -> {
            drop.run();
            emitter.complete();
        });
        emitter.onError(e -> drop.run());
        try {
            emitter.send(SseEmitter.event().name("ready").data("{}", MediaType.APPLICATION_JSON).reconnectTime(5000));
        } catch (IOException e) {
            drop.run();
        }
        return emitter;
    }

    @Override
    public void changed(long userId, long workspaceId, String kind) {
        List<SseEmitter> list = byUser.get(userId);
        if (list == null || list.isEmpty()) {
            return;
        }
        String json = "{\"workspaceId\":" + workspaceId + ",\"kind\":\"" + kind + "\"}";
        for (SseEmitter e : list) {
            try {
                e.send(SseEmitter.event().name("notification").data(json, MediaType.APPLICATION_JSON));
            } catch (IOException | IllegalStateException ex) {
                remove(userId, e);
            }
        }
    }

    @Scheduled(fixedDelay = 25_000, initialDelay = 25_000)
    void heartbeat() {
        byUser.forEach((userId, list) -> {
            for (SseEmitter e : list) {
                try {
                    e.send(SseEmitter.event().comment("ping"));
                } catch (IOException | IllegalStateException ex) {
                    remove(userId, e);
                }
            }
        });
    }

    int openCount(long userId) {
        List<SseEmitter> list = byUser.get(userId);
        return list == null ? 0 : list.size();
    }

    private void remove(long userId, SseEmitter e) {
        byUser.computeIfPresent(userId, (k, list) -> {
            list.remove(e);
            return list.isEmpty() ? null : list;
        });
    }
}
