package com.unitel.unicampaign.domain.sync;

import java.util.Locale;
import java.util.Set;

/** Các enum của đồng bộ dữ liệu (chuyển từ BOC, nơi chúng là chuỗi tự do). */
public final class SyncEnums {

    private SyncEnums() {
    }

    /** Loại CSDL nguồn. Mỗi loại chỉ nhận URL JDBC có tiền tố tương ứng (xem {@link #urlPrefixes()}). */
    public enum SourceType {
        ORACLE(Set.of("jdbc:oracle:")),
        HIVE(Set.of("jdbc:hive2:")),
        POSTGRES(Set.of("jdbc:postgresql:")),
        /** BCCS3. Dùng driver MariaDB — URL jdbc:mysql:// được engine tự thêm permitMysqlScheme. */
        MYSQL(Set.of("jdbc:mysql:", "jdbc:mariadb:")),
        MARIADB(Set.of("jdbc:mariadb:", "jdbc:mysql:"));

        private final Set<String> urlPrefixes;

        SourceType(Set<String> urlPrefixes) {
            this.urlPrefixes = urlPrefixes;
        }

        public Set<String> urlPrefixes() {
            return urlPrefixes;
        }

        public boolean accepts(String url) {
            String u = url == null ? "" : url.trim().toLowerCase(Locale.ROOT);
            return urlPrefixes.stream().anyMatch(u::startsWith);
        }
    }

    /**
     * Cách nạp vào bảng đích — mọi bước xoá + INSERT nằm trong một transaction trên bảng đích.
     * <ul>
     *   <li>TRUNCATE_LOAD: xoá toàn bộ rồi nạp lại (bảng ảnh chụp hiện tại, vd LADS_SUBSCRIBER_PROFILE).</li>
     *   <li>APPEND_SNAPSHOT: xoá các dòng SNAPSHOT_DATE = ngày chạy rồi nạp (giữ lịch sử theo ngày, chạy lại
     *       cùng ngày không trùng). Bảng đích cần cột SNAPSHOT_DATE.</li>
     *   <li>APPEND_ALL: nạp thêm (luỹ kế); dọn dữ liệu của các lần chạy lỗi trước qua cột RUN_ID nếu bảng có.</li>
     *   <li>DAY_PARTITION: chỉ cho bảng ảnh chụp thuê bao LADS_SUBSCRIBER_SNAPSHOT — mỗi ngày (cột {@code day} của nguồn)
     *       có trong dữ liệu được thay toàn bộ, partition ngày mới tự tạo, giữ N ngày mới nhất (xem
     *       {@code SubscriberSnapshotService}). Cột nguồn không có trong bảng (thông tin định danh) bị bỏ qua.</li>
     * </ul>
     */
    public enum LoadStrategy { TRUNCATE_LOAD, APPEND_SNAPSHOT, APPEND_ALL, DAY_PARTITION }

    /** BLOCKED: không chạy vì tiến trình phụ thuộc chưa SUCCESS trong khoảng lookback. */
    public enum RunStatus { RUNNING, SUCCESS, FAILED, BLOCKED }

    public enum RunBy { SCHEDULER, MANUAL }

    public enum TestStatus { OK, FAILED }
}
