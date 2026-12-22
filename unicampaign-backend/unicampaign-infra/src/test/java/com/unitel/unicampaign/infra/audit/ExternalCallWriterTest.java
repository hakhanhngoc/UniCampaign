package com.unitel.unicampaign.infra.audit;

import com.unitel.unicampaign.domain.audit.external.ExternalCallRecord;
import com.unitel.unicampaign.domain.audit.external.ExternalCallSource;
import com.unitel.unicampaign.domain.audit.external.ExternalSystem;
import com.unitel.unicampaign.infra.bootstrap.DatabaseBootstrap;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ParameterizedPreparedStatementSetter;

import java.sql.PreparedStatement;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ExternalCallWriterTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final DatabaseBootstrap bootstrap = mock(DatabaseBootstrap.class);

    private static ExternalCallRecord rec(ExternalCallSource source, String body) {
        return new ExternalCallRecord(ExternalSystem.UMONEY, "token", "POST", "http://u/token", "A: 1", body,
                200, "content-type: x", "{\"ok\":1}", null, null, 12, Instant.parse("2026-12-22T03:00:00Z"),
                source, source == ExternalCallSource.USER ? "req-1" : null, 7L, null);
    }

    @Test
    @DisplayName("ghi theo lô; thân dài hơn max-body-chars bị cắt nhưng REQUEST_LENGTH giữ độ dài thật; NUL → \\\\u0000")
    @SuppressWarnings("unchecked")
    void writesTruncatedBatch() throws Exception {
        when(bootstrap.isMigrated()).thenReturn(true);
        ExternalCallWriter w = new ExternalCallWriter(jdbc, bootstrap, true, true, 1000);
        String longBody = "x".repeat(1500);
        w.record(rec(ExternalCallSource.USER, longBody));
        w.record(rec(ExternalCallSource.ENGINE, "a\u0000b"));
        w.flush();

        ArgumentCaptor<List<ExternalCallRecord>> batch = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<ParameterizedPreparedStatementSetter<ExternalCallRecord>> setter =
                ArgumentCaptor.forClass(ParameterizedPreparedStatementSetter.class);
        verify(jdbc).batchUpdate(anyString(), batch.capture(), anyInt(), setter.capture());
        assertThat(batch.getValue()).hasSize(2);

        PreparedStatement ps = mock(PreparedStatement.class);
        setter.getValue().setValues(ps, batch.getValue().get(0));
        verify(ps).setString(6, "x".repeat(1000));
        verify(ps).setLong(7, 1500L);
        verify(ps).setString(15, "USER");
        verify(ps).setString(16, "req-1");

        PreparedStatement ps2 = mock(PreparedStatement.class);
        setter.getValue().setValues(ps2, batch.getValue().get(1));
        verify(ps2).setString(6, "a\\u0000b");
        verify(ps2).setString(15, "ENGINE");
    }

    @Test
    @DisplayName("engine=false: bỏ lần gọi của bộ máy chạy nền; enabled=false: không ghi gì")
    void filters() {
        when(bootstrap.isMigrated()).thenReturn(true);
        ExternalCallWriter noEngine = new ExternalCallWriter(jdbc, bootstrap, true, false, 1000);
        noEngine.record(rec(ExternalCallSource.ENGINE, "b"));
        noEngine.flush();
        ExternalCallWriter off = new ExternalCallWriter(jdbc, bootstrap, false, true, 1000);
        off.record(rec(ExternalCallSource.USER, "b"));
        off.flush();
        verify(jdbc, never()).batchUpdate(anyString(), any(List.class), anyInt(), any(ParameterizedPreparedStatementSetter.class));
    }

    @Test
    @DisplayName("DB chưa migrate xong → bỏ qua, không gọi JDBC")
    void skipsBeforeMigration() {
        when(bootstrap.isMigrated()).thenReturn(false);
        ExternalCallWriter w = new ExternalCallWriter(jdbc, bootstrap, true, true, 1000);
        w.record(rec(ExternalCallSource.USER, "b"));
        w.flush();
        verify(jdbc, never()).batchUpdate(anyString(), any(List.class), anyInt(), any(ParameterizedPreparedStatementSetter.class));
    }
}
