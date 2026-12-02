package com.unitel.unicampaign.domain.sync;

import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.FieldViolation;
import com.unitel.unicampaign.domain.common.Times;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.sync.SyncEnums.RunStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Phụ thuộc giữa các tiến trình (BOC SyncDependencyService). "Thoả" = tiến trình thượng nguồn có lần chạy SUCCESS
 * bắt đầu trong {@code lookbackHours} giờ gần nhất. Chống vòng lặp bằng BFS (đồ thị nhỏ, vài chục tiến trình).
 */
@Service
@RequiredArgsConstructor
public class SyncDependencyService {

    public static final int DEFAULT_LOOKBACK_HOURS = 24;
    static final int MAX_LOOKBACK_HOURS = 720;
    private static final DateTimeFormatter AT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(Times.ZONE);

    private final SyncDependencyRepository depRepo;
    private final SyncProcessRepository processRepo;
    private final SyncRunHistoryRepository historyRepo;

    public record CheckResult(boolean satisfied, String reason) {
        static CheckResult ok() {
            return new CheckResult(true, null);
        }
    }

    @Transactional(readOnly = true)
    public List<SyncDependency> upstream(long processId) {
        return depRepo.findByProcessIdOrderByIdAsc(processId);
    }

    @Transactional(readOnly = true)
    public List<SyncDependency> downstream(long processId) {
        return depRepo.findByDependsOnIdOrderByIdAsc(processId);
    }

    @Transactional
    public SyncDependency add(long processId, Long dependsOnId, Integer lookbackHours, String actor) {
        if (dependsOnId == null) {
            throw UniCampaignException.validation(List.of(new FieldViolation("dependsOnId",
                    "error.validation.required", "Không được để trống")));
        }
        if (dependsOnId == processId) {
            throw UniCampaignException.withKey(ErrorCode.SYNC_DEPENDENCY_INVALID, "error.SYNC_DEPENDENCY_INVALID.self",
                    "Tiến trình không thể phụ thuộc chính nó");
        }
        requireProcess(processId);
        requireProcess(dependsOnId);
        if (depRepo.existsByProcessIdAndDependsOnId(processId, dependsOnId)) {
            throw UniCampaignException.withKey(ErrorCode.SYNC_DEPENDENCY_INVALID,
                    "error.SYNC_DEPENDENCY_INVALID.duplicate", "Phụ thuộc này đã có");
        }
        if (createsCycle(processId, dependsOnId)) {
            throw UniCampaignException.withKey(ErrorCode.SYNC_DEPENDENCY_INVALID, "error.SYNC_DEPENDENCY_INVALID.cycle",
                    "Thêm phụ thuộc này sẽ tạo vòng lặp giữa các tiến trình");
        }
        SyncDependency d = new SyncDependency();
        d.setProcessId(processId);
        d.setDependsOnId(dependsOnId);
        d.setLookbackHours(lookback(lookbackHours));
        d.setCreatedAt(Instant.now());
        d.setCreatedBy(actor);
        return depRepo.save(d);
    }

    @Transactional
    public SyncDependency updateLookback(long processId, long depId, Integer lookbackHours) {
        SyncDependency d = depRepo.findByIdAndProcessId(depId, processId).orElseThrow(() -> notFound(depId));
        d.setLookbackHours(lookback(lookbackHours));
        return d;
    }

    @Transactional
    public void remove(long processId, long depId) {
        depRepo.delete(depRepo.findByIdAndProcessId(depId, processId).orElseThrow(() -> notFound(depId)));
    }

    /** Thoả hết → ok; ngược lại lý do (ghi vào BLOCKED_REASON) liệt kê từng tiến trình chưa đạt. */
    @Transactional(readOnly = true)
    public CheckResult check(long processId) {
        List<SyncDependency> deps = depRepo.findByProcessIdOrderByIdAsc(processId);
        if (deps.isEmpty()) {
            return CheckResult.ok();
        }
        List<String> failed = new ArrayList<>();
        Instant now = Instant.now();
        for (SyncDependency d : deps) {
            String name = processRepo.findById(d.getDependsOnId()).map(SyncProcess::getName)
                    .orElse("#" + d.getDependsOnId());
            Optional<SyncRunHistory> last = historyRepo
                    .findFirstByProcessIdAndStatusOrderByStartedAtDescIdDesc(d.getDependsOnId(), RunStatus.SUCCESS);
            if (last.isEmpty()) {
                failed.add(name + ": chưa có lần chạy thành công nào");
            } else if (last.get().getStartedAt().isBefore(now.minus(Duration.ofHours(d.getLookbackHours())))) {
                failed.add(name + ": lần thành công gần nhất (" + AT.format(last.get().getStartedAt()) + ") đã quá "
                        + d.getLookbackHours() + " giờ");
            }
        }
        if (failed.isEmpty()) {
            return CheckResult.ok();
        }
        String reason = String.join(" | ", failed);
        return new CheckResult(false, reason.length() > 2000 ? reason.substring(0, 2000) : reason);
    }

    /** BFS từ {@code dependsOnId} theo các cạnh "phụ thuộc": tới được {@code processId} = cạnh mới tạo vòng lặp. */
    boolean createsCycle(long processId, long dependsOnId) {
        Set<Long> visited = new HashSet<>();
        Deque<Long> queue = new ArrayDeque<>();
        queue.add(dependsOnId);
        while (!queue.isEmpty()) {
            Long cur = queue.poll();
            if (cur == processId) {
                return true;
            }
            if (visited.add(cur)) {
                depRepo.findByProcessIdOrderByIdAsc(cur).forEach(d -> queue.add(d.getDependsOnId()));
            }
        }
        return false;
    }

    static int lookback(Integer requested) {
        int v = requested == null ? DEFAULT_LOOKBACK_HOURS : requested;
        if (v < 1 || v > MAX_LOOKBACK_HOURS) {
            throw UniCampaignException.validation(List.of(new FieldViolation("lookbackHours",
                    "error.validation.lookbackHours", "Số giờ phải từ 1 đến 720")));
        }
        return v;
    }

    private void requireProcess(long id) {
        if (!processRepo.existsById(id)) {
            throw UniCampaignException.notFound("error.notFound.syncProcess",
                    "Không tìm thấy tiến trình đồng bộ (id=" + id + ")", id);
        }
    }

    private static UniCampaignException notFound(long depId) {
        return UniCampaignException.notFound("error.notFound.syncDependency",
                "Không tìm thấy phụ thuộc (id=" + depId + ")", depId);
    }
}
