package com.unitel.unicampaign.domain.sync;

import com.unitel.unicampaign.domain.sync.SourceConnector.Failure;
import com.unitel.unicampaign.domain.sync.SyncEnums.SourceType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;

class SourceConnectorTest {

    @Test
    @DisplayName("URL phải đúng tiền tố của loại nguồn; MySQL nhận cả jdbc:mysql và jdbc:mariadb")
    void urlPrefix() {
        assertThat(SourceType.ORACLE.accepts("jdbc:oracle:thin:@//10.0.0.1:1521/OCS")).isTrue();
        assertThat(SourceType.HIVE.accepts(" JDBC:HIVE2://10.0.0.2:10000/default")).isTrue();
        assertThat(SourceType.MYSQL.accepts("jdbc:mariadb://bccs3:3306/sale")).isTrue();
        assertThat(SourceType.POSTGRES.accepts("jdbc:mysql://x/y")).isFalse();
    }

    @Test
    @DisplayName("Chặn tham số URL cho phép nạp class / file hoặc giải tuần tự từ máy chủ nguồn")
    void forbiddenParams() {
        assertThat(SourceConnector.forbiddenParams(SourceType.MYSQL,
                "jdbc:mysql://evil:3306/db?useSSL=false&AutoDeserialize=true&allowLoadLocalInfile=true"))
                .containsExactlyInAnyOrder("autodeserialize", "allowloadlocalinfile");
        assertThat(SourceConnector.forbiddenParams(SourceType.POSTGRES,
                "jdbc:postgresql://h/db?socketFactory=org.x.Evil&socketFactoryArg=http://evil")).hasSize(2);
        assertThat(SourceConnector.forbiddenParams(SourceType.POSTGRES, "jdbc:postgresql://h:5432/ocs?ssl=true")).isEmpty();
        assertThat(SourceConnector.forbiddenParams(SourceType.ORACLE, "jdbc:oracle:thin:@h:1521:ocs")).isEmpty();
    }

    @Test
    @DisplayName("MySQL qua driver MariaDB: URL jdbc:mysql được thêm permitMysqlScheme")
    void mysqlScheme() {
        assertThat(SourceConnector.effectiveUrl(SourceType.MYSQL, "jdbc:mysql://bccs3:3306/sale"))
                .isEqualTo("jdbc:mysql://bccs3:3306/sale?permitMysqlScheme");
        assertThat(SourceConnector.effectiveUrl(SourceType.MYSQL, "jdbc:mysql://bccs3/sale?useSSL=false"))
                .isEqualTo("jdbc:mysql://bccs3/sale?useSSL=false&permitMysqlScheme");
        assertThat(SourceConnector.effectiveUrl(SourceType.MARIADB, "jdbc:mariadb://h/db")).isEqualTo("jdbc:mariadb://h/db");
        assertThat(SourceConnector.properties(SourceType.POSTGRES, "ocs", "pw").getProperty("connectTimeout")).isEqualTo("15");
    }

    @Test
    @DisplayName("Phân loại lỗi nguồn theo mã Oracle / MySQL và SQLState chuẩn")
    void classify() {
        assertThat(SourceConnector.classify(new SQLException("ORA-00942", "42000", 942))).isEqualTo(Failure.TABLE);
        assertThat(SourceConnector.classify(new SQLException("relation x does not exist", "42P01"))).isEqualTo(Failure.TABLE);
        assertThat(SourceConnector.classify(new SQLException("Table 'sale.x' doesn't exist", "42S02", 1146))).isEqualTo(Failure.TABLE);
        assertThat(SourceConnector.classify(new SQLException("ORA-01017", "72000", 1017))).isEqualTo(Failure.AUTH);
        assertThat(SourceConnector.classify(new SQLException("password authentication failed", "28P01"))).isEqualTo(Failure.AUTH);
        assertThat(SourceConnector.classify(new SQLException("Connection refused", "08001"))).isEqualTo(Failure.CONNECT);
        assertThat(SourceConnector.classify(new SQLException("No suitable driver found for jdbc:x"))).isEqualTo(Failure.CONNECT);
        assertThat(SourceConnector.classify(new SQLException("FATAL: database \"x\" does not exist", "3D000"))).isEqualTo(Failure.CONNECT);
        assertThat(SourceConnector.classify(new SQLException("Unknown database 'sale'", "42000", 1049))).isEqualTo(Failure.CONNECT);
        assertThat(SourceConnector.classify(new SQLException("syntax error at or near FROM", "42601"))).isEqualTo(Failure.QUERY);
        assertThat(SourceConnector.translate(new SQLException("x", "08006")).getMessageKey())
                .isEqualTo("error.SYNC_SOURCE_ERROR.connect");
    }
}
