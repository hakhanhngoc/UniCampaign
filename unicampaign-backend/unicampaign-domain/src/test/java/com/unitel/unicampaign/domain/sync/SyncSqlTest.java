package com.unitel.unicampaign.domain.sync;

import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.sync.SyncEnums.LoadStrategy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.sql.Types;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SyncSqlTest {

    @Test
    @DisplayName("Bảng đích: đưa về chữ thường; sai cú pháp hoặc bảng hệ thống lads_* → 400 SYNC_TARGET_INVALID")
    void targetTable() {
        assertThat(SyncSql.normalizeTarget("  STG_All_Report ")).isEqualTo("stg_all_report");
        assertThat(SyncSql.normalizeTarget("LADS_SUBSCRIBER_SNAPSHOT")).isEqualTo("lads_subscriber_snapshot");
        assertThat(SyncSql.normalizeTarget("lads_stg_ocs")).isEqualTo("lads_stg_ocs");
        // bảng hồ sơ cũ (V3) không còn là đích; bảng con theo ngày của ảnh chụp cũng được bảo vệ
        for (String bad : new String[]{"lads_user", "LADS_FLYWAY_HISTORY", "lads_sync_process", "lads_subscriber_profile",
                "lads_subscriber_snapshot_d20260701", "lads_subscriber_snapshot_day"}) {
            assertThatThrownBy(() -> SyncSql.normalizeTarget(bad))
                    .isInstanceOfSatisfying(UniCampaignException.class, e -> {
                        assertThat(e.getCode()).isEqualTo(ErrorCode.SYNC_TARGET_INVALID);
                        assertThat(e.getMessageKey()).isEqualTo("error.SYNC_TARGET_INVALID.protected");
                    });
        }
        for (String bad : new String[]{"x; DROP TABLE y", "1abc", "public.t", "", "a".repeat(64)}) {
            assertThatThrownBy(() -> SyncSql.normalizeTarget(bad))
                    .isInstanceOfSatisfying(UniCampaignException.class,
                            e -> assertThat(e.getMessageKey()).isEqualTo("error.SYNC_TARGET_INVALID.identifier"));
        }
    }

    @Test
    @DisplayName("Cột nguồn: bỏ tiền tố bảng của Hive, chữ thường; biểu thức chưa đặt alias → 400")
    void sourceColumn() {
        assertThat(SyncSql.normalizeColumn("all_report_stl_new.ISDN")).isEqualTo("isdn");
        assertThat(SyncSql.normalizeColumn("G_VOLUME")).isEqualTo("g_volume");
        assertThat(SyncSql.isMeta("snapshot_date")).isTrue();
        assertThatThrownBy(() -> SyncSql.normalizeColumn("COUNT(*)"))
                .isInstanceOfSatisfying(UniCampaignException.class,
                        e -> assertThat(e.getMessageKey()).isEqualTo("error.SYNC_TARGET_INVALID.sourceColumn"));
    }

    @Test
    @DisplayName("Câu nguồn chỉ nhận SELECT / WITH (bỏ qua chú thích đầu câu), bỏ dấu ; ở cuối")
    void readQueryOnly() {
        assertThat(SyncSql.isReadQuery("select isdn from all_report_stl_new")).isTrue();
        assertThat(SyncSql.isReadQuery("-- OCS hằng ngày\n/* ghi chú */\n  WITH x AS (SELECT 1) SELECT * FROM x")).isTrue();
        assertThat(SyncSql.isReadQuery("(SELECT 1)")).isTrue();
        assertThat(SyncSql.isReadQuery("DELETE FROM all_report_stl_new")).isFalse();
        assertThat(SyncSql.isReadQuery("-- SELECT\nUPDATE t SET a = 1")).isFalse();
        assertThat(SyncSql.isReadQuery("")).isFalse();
        assertThat(SyncSql.normalizeSourceSql("  SELECT 1 FROM dual ; ;  ")).isEqualTo("SELECT 1 FROM dual");
        assertThat(SyncSql.normalizeSourceSql(" ; ")).isNull();
    }

    @Test
    @DisplayName("Câu INSERT thêm run_id / snapshot_date khi bảng đích có; câu dọn theo từng cách nạp")
    void insertAndCleanup() {
        assertThat(SyncSql.insertSql("t", List.of("isdn", "g_volume"), true, true))
                .isEqualTo("INSERT INTO t (isdn, g_volume, run_id, snapshot_date) VALUES (?, ?, ?, ?)");
        assertThat(SyncSql.insertSql("t", List.of("isdn"), false, false)).isEqualTo("INSERT INTO t (isdn) VALUES (?)");

        LocalDate d = LocalDate.of(2026, 12, 2);
        assertThat(SyncSql.cleanupSql("t", LoadStrategy.TRUNCATE_LOAD, d, false, List.of())).isEqualTo("DELETE FROM t");
        assertThat(SyncSql.cleanupSql("t", LoadStrategy.APPEND_SNAPSHOT, d, true, List.of()))
                .isEqualTo("DELETE FROM t WHERE snapshot_date = DATE '2026-12-02'");
        assertThat(SyncSql.cleanupSql("t", LoadStrategy.APPEND_ALL, d, true, List.of(7L, 9L)))
                .isEqualTo("DELETE FROM t WHERE run_id IN (7, 9)");
        assertThat(SyncSql.cleanupSql("t", LoadStrategy.APPEND_ALL, d, true, List.of())).startsWith("-- ");
        assertThat(SyncSql.cleanupSql("t", LoadStrategy.APPEND_ALL, d, false, List.of(7L))).startsWith("-- ");
        assertThat(SyncSql.cleanupSql("t", LoadStrategy.DAY_PARTITION, null, false, List.of())).startsWith("DELETE FROM t WHERE day = ?");
    }

    @Test
    @DisplayName("Kiểu JDBC nguồn → kiểu PostgreSQL cho DDL tạo bảng đích (Oracle, Hive, MySQL)")
    void pgTypes() {
        assertThat(SyncSql.pgType(Types.VARCHAR, "VARCHAR2", 50, 0)).isEqualTo("VARCHAR(50)");
        assertThat(SyncSql.pgType(Types.VARCHAR, "STRING", Integer.MAX_VALUE, 0)).isEqualTo("TEXT");     // Hive
        assertThat(SyncSql.pgType(Types.NUMERIC, "NUMBER", 0, -127)).isEqualTo("NUMERIC");               // Oracle NUMBER
        assertThat(SyncSql.pgType(Types.NUMERIC, "NUMBER", 14, 2)).isEqualTo("NUMERIC(14,2)");
        assertThat(SyncSql.pgType(Types.DECIMAL, "DECIMAL", 10, 0)).isEqualTo("NUMERIC(10)");
        assertThat(SyncSql.pgType(Types.INTEGER, "INT", 10, 0)).isEqualTo("INTEGER");
        assertThat(SyncSql.pgType(Types.TIMESTAMP, "DATE", 0, 0)).isEqualTo("TIMESTAMP");                // Oracle DATE
        assertThat(SyncSql.pgType(-101, "TIMESTAMP WITH TIME ZONE", 0, 0)).isEqualTo("TIMESTAMPTZ");
        assertThat(SyncSql.pgType(Types.BLOB, "BLOB", 0, 0)).isEqualTo("BYTEA");
        assertThat(SyncSql.pgType(Types.OTHER, "MAP<STRING,STRING>", 0, 0)).isEqualTo("TEXT");
        assertThat(SyncSql.typeLabel("VARCHAR2", 50, 0)).isEqualTo("VARCHAR2(50)");
        assertThat(SyncSql.typeLabel("NUMBER", 14, 2)).isEqualTo("NUMBER(14,2)");
        assertThat(SyncSql.createTableDdl("stg_ocs", List.of("isdn", "g_volume"), List.of("VARCHAR(20)", "NUMERIC")))
                .isEqualTo("CREATE TABLE stg_ocs (\n  isdn VARCHAR(20),\n  g_volume NUMERIC,\n  run_id BIGINT,\n  snapshot_date DATE\n)");
    }
}
