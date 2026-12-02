package com.unitel.unicampaign.domain.sync;

import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.SecretCipher;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.sync.SyncEnums.SourceType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Mở kết nối JDBC tới CSDL nguồn: giải mã mật khẩu, đặt timeout kết nối theo từng driver, và chuyển lỗi nguồn
 * thành thông báo dễ hiểu (BOC chỉ nhận mã lỗi Oracle; ở đây theo cả SQLState chuẩn cho PostgreSQL / MySQL / Hive).
 * Driver được nạp qua {@link DriverManager} nên chỉ cần có trong classpath lúc chạy (unicampaign-infra).
 */
@Component
@RequiredArgsConstructor
public class SourceConnector {

    static final int CONNECT_TIMEOUT_SECONDS = 15;

    /**
     * Tham số URL cho phép driver nạp class / file tuỳ ý hoặc giải tuần tự dữ liệu từ máy chủ — trỏ tới máy chủ
     * độc hại là chạy được mã trên BE. Chỉ SUPER_ADMIN cấu hình được nguồn, nhưng vẫn chặn cho chắc.
     */
    private static final Map<SourceType, Set<String>> FORBIDDEN_PARAMS = Map.of(
            SourceType.MYSQL, mysqlForbidden(),
            SourceType.MARIADB, mysqlForbidden(),
            SourceType.POSTGRES, Set.of("socketfactory", "socketfactoryarg", "sslfactory", "sslfactoryarg",
                    "sslhostnameverifier", "sslpasswordcallback", "authenticationpluginclassname", "loggerfile",
                    "loggerlevel"),
            SourceType.ORACLE, Set.of(),
            SourceType.HIVE, Set.of());

    private final SecretCipher cipher;

    private static Set<String> mysqlForbidden() {
        return Set.of("allowloadlocalinfile", "allowlocalinfile", "allowurlinlocalinfile", "allowloadlocalinfileinpath",
                "autodeserialize", "queryinterceptors", "statementinterceptors", "exceptioninterceptors",
                "connectionlifecycleinterceptors", "socketfactory", "credentialtype");
    }

    /** Tham số bị cấm có trong URL (chữ thường); rỗng = hợp lệ. */
    public static List<String> forbiddenParams(SourceType type, String url) {
        List<String> found = new ArrayList<>();
        if (type == null || url == null) {
            return found;
        }
        for (String p : FORBIDDEN_PARAMS.getOrDefault(type, Set.of())) {
            if (Pattern.compile("[?&;]\\s*" + Pattern.quote(p) + "\\s*=", Pattern.CASE_INSENSITIVE).matcher(url).find()) {
                found.add(p);
            }
        }
        return found;
    }

    /** MySQL dùng driver MariaDB: driver này chỉ nhận {@code jdbc:mysql:} khi URL có {@code permitMysqlScheme}. */
    static String effectiveUrl(SourceType type, String url) {
        String u = url.trim();
        boolean mysqlScheme = u.toLowerCase(Locale.ROOT).startsWith("jdbc:mysql:");
        if ((type == SourceType.MYSQL || type == SourceType.MARIADB) && mysqlScheme
                && !u.toLowerCase(Locale.ROOT).contains("permitmysqlscheme")) {
            return u + (u.contains("?") ? "&" : "?") + "permitMysqlScheme";
        }
        return u;
    }

    static Properties properties(SourceType type, String username, String password) {
        Properties p = new Properties();
        if (username != null && !username.isBlank()) {
            p.setProperty("user", username);
        }
        if (password != null) {
            p.setProperty("password", password);
        }
        switch (type) {
            case ORACLE -> p.setProperty("oracle.net.CONNECT_TIMEOUT", String.valueOf(CONNECT_TIMEOUT_SECONDS * 1000));
            case POSTGRES -> {
                p.setProperty("connectTimeout", String.valueOf(CONNECT_TIMEOUT_SECONDS));
                p.setProperty("loginTimeout", String.valueOf(CONNECT_TIMEOUT_SECONDS));
                p.setProperty("ApplicationName", "UniCampaign sync");
            }
            case MYSQL, MARIADB -> p.setProperty("connectTimeout", String.valueOf(CONNECT_TIMEOUT_SECONDS * 1000));
            case HIVE -> { /* Hive nhận cấu hình qua URL (;key=value) */ }
        }
        return p;
    }

    /** Mở kết nối; mật khẩu đã lưu không giải mã được (đổi khoá) → 400 SYNC_SOURCE_ERROR. */
    public Connection open(DbConnection db) throws SQLException {
        String password;
        try {
            password = cipher.decrypt(db.getPasswordEnc());
        } catch (IllegalStateException e) {
            throw UniCampaignException.withKey(ErrorCode.SYNC_SOURCE_ERROR, "error.SYNC_SOURCE_ERROR.decrypt",
                    "Không giải mã được mật khẩu đã lưu của CSDL nguồn — nhập lại mật khẩu");
        }
        return DriverManager.getConnection(effectiveUrl(db.getSourceType(), db.getConnectionUrl()),
                properties(db.getSourceType(), db.getUsername(), password));
    }

    // ───── Lỗi nguồn ─────

    enum Failure { CONNECT, AUTH, TABLE, QUERY }

    static Failure classify(SQLException e) {
        int code = e.getErrorCode();
        String state = e.getSQLState() == null ? "" : e.getSQLState();
        String msg = e.getMessage() == null ? "" : e.getMessage().toLowerCase(Locale.ROOT);
        if (code == 1017 || code == 28000 || code == 1045 || state.startsWith("28")) {
            return Failure.AUTH;                                   // Oracle ORA-01017/28000, MySQL 1045
        }
        if (code == 942 || code == 1146 || state.equals("42P01") || state.equals("42S02")
                || msg.contains("table not found") || msg.contains("table_or_view_not_found")) {
            return Failure.TABLE;                                  // ORA-00942, MySQL 1146, PG 42P01, Hive
        }
        // 3D000 / 3F000: database / schema trong URL không tồn tại — lỗi cấu hình kết nối, không phải lỗi câu SQL
        if (code == 12541 || code == 12545 || code == 12514 || code == 12505 || code == 17002 || code == 1049
                || state.startsWith("08") || state.equals("3D000") || state.equals("3F000")
                || msg.contains("no suitable driver") || msg.contains("connection refused") || msg.contains("timed out")) {
            return Failure.CONNECT;
        }
        return Failure.QUERY;
    }

    /** Lỗi nguồn → 400 SYNC_SOURCE_ERROR với thông báo theo loại (dùng cho xem trước / tạo bảng). */
    static UniCampaignException translate(SQLException e) {
        String raw = abbreviate(e.getMessage());
        return switch (classify(e)) {
            case CONNECT -> UniCampaignException.withKey(ErrorCode.SYNC_SOURCE_ERROR, "error.SYNC_SOURCE_ERROR.connect",
                    "Không kết nối được CSDL nguồn (kiểm tra host, cổng, VPN): " + raw, raw);
            case AUTH -> UniCampaignException.withKey(ErrorCode.SYNC_SOURCE_ERROR, "error.SYNC_SOURCE_ERROR.auth",
                    "Sai tài khoản hoặc mật khẩu CSDL nguồn: " + raw, raw);
            case TABLE -> UniCampaignException.withKey(ErrorCode.SYNC_SOURCE_ERROR, "error.SYNC_SOURCE_ERROR.table",
                    "Bảng/view không tồn tại hoặc tài khoản chưa có quyền SELECT: " + raw, raw);
            case QUERY -> UniCampaignException.withKey(ErrorCode.SYNC_SOURCE_ERROR, "error.SYNC_SOURCE_ERROR.query",
                    "Câu SQL lỗi trên CSDL nguồn: " + raw, raw);
        };
    }

    /** Thông báo tiếng Việt ghi vào lịch sử chạy (không theo ngôn ngữ giao diện, như tóm tắt nhật ký). */
    static String describe(SQLException e) {
        String raw = abbreviate(e.getMessage());
        return switch (classify(e)) {
            case CONNECT -> "Không kết nối được CSDL nguồn (kiểm tra host, cổng, VPN): " + raw;
            case AUTH -> "Sai tài khoản hoặc mật khẩu CSDL nguồn: " + raw;
            case TABLE -> "Bảng/view nguồn không tồn tại hoặc tài khoản chưa có quyền SELECT: " + raw;
            case QUERY -> "Câu SQL lỗi trên CSDL nguồn: " + raw;
        };
    }

    static String abbreviate(String s) {
        if (s == null) {
            return "?";
        }
        String one = s.strip();
        return one.length() > 1000 ? one.substring(0, 1000) + "…" : one;
    }
}
