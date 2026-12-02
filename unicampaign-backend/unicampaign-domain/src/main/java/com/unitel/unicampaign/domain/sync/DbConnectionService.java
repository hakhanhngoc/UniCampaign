package com.unitel.unicampaign.domain.sync;

import com.unitel.unicampaign.domain.common.ErrorCode;
import com.unitel.unicampaign.domain.common.FieldViolation;
import com.unitel.unicampaign.domain.common.SecretCipher;
import com.unitel.unicampaign.domain.common.Texts;
import com.unitel.unicampaign.domain.common.UniCampaignException;
import com.unitel.unicampaign.domain.sync.SyncEnums.SourceType;
import com.unitel.unicampaign.domain.sync.SyncEnums.TestStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * CSDL nguồn cho đồng bộ dữ liệu (BOC DbConnectionService). Thêm so với BOC: mật khẩu mã hoá, kiểm tra tiền tố URL
 * theo loại nguồn, chặn tham số URL nguy hiểm, kiểm tra kết nối ngoài transaction (không giữ kết nối DB trong lúc
 * chờ nguồn), đổi URL / tài khoản / mật khẩu thì xoá kết quả kiểm tra cũ.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class DbConnectionService {

    static final int MAX_NAME = 255;
    static final int MAX_URL = 2000;
    static final int MAX_USERNAME = 255;
    static final int MAX_DESCRIPTION = 1000;

    private final DbConnectionRepository repo;
    private final SyncProcessRepository processRepo;
    private final SourceConnector sources;
    private final SecretCipher cipher;

    /** password: null/rỗng = giữ mật khẩu đã lưu (khi sửa); clearPassword = xoá. */
    public record DbConnectionInput(String name, SourceType sourceType, String connectionUrl, String username,
                                    String password, boolean clearPassword, String description, Boolean enabled) {
    }

    public record TestOutcome(boolean ok, String message, Instant testedAt) {
    }

    public record Usage(long total, long active) {
    }

    @Transactional(readOnly = true)
    public List<DbConnection> list(boolean includeArchived) {
        return includeArchived ? repo.findAllByOrderByIdAsc() : repo.findByArchivedOrderByIdAsc(false);
    }

    @Transactional(readOnly = true)
    public DbConnection get(long id) {
        return repo.findById(id).orElseThrow(() -> notFound(id));
    }

    @Transactional(readOnly = true)
    public Usage usage(long id) {
        return new Usage(processRepo.countByDatabaseId(id), processRepo.countByDatabaseIdAndArchivedFalse(id));
    }

    @Transactional
    public DbConnection create(DbConnectionInput in, String actor) {
        DbConnection db = new DbConnection();
        apply(db, in, true);
        db.setArchived(false);
        db.setCreatedAt(Instant.now());
        db.setCreatedBy(actor);
        DbConnection saved = repo.save(db);
        log.info("[SYNC] {} thêm CSDL nguồn #{} '{}' ({})", actor, saved.getId(), saved.getName(), saved.getSourceType());
        return saved;
    }

    @Transactional
    public DbConnection update(long id, DbConnectionInput in, String actor) {
        DbConnection db = get(id);
        if (db.isArchived()) {
            throw archived(db.getName());
        }
        String oldUrl = db.getConnectionUrl();
        String oldUser = db.getUsername();
        String oldPassword = db.getPasswordEnc();
        apply(db, in, false);
        if (!Objects.equals(oldUrl, db.getConnectionUrl()) || !Objects.equals(oldUser, db.getUsername())
                || !Objects.equals(oldPassword, db.getPasswordEnc())) {
            db.setLastTestAt(null);
            db.setLastTestStatus(null);
            db.setLastTestMessage(null);
        }
        db.setUpdatedAt(Instant.now());
        db.setUpdatedBy(actor);
        return db;
    }

    /** Lưu trữ (xoá mềm): ẩn khỏi danh sách, tắt; tiến trình đang gắn vẫn chạy được. */
    @Transactional
    public DbConnection archive(long id, String actor) {
        DbConnection db = get(id);
        if (db.isArchived()) {
            throw UniCampaignException.withKey(ErrorCode.SYNC_ARCHIVED, "error.SYNC_ARCHIVED.already", "Đã lưu trữ rồi");
        }
        db.setArchived(true);
        db.setEnabled(false);
        db.setArchivedAt(Instant.now());
        db.setArchivedBy(actor);
        return db;
    }

    @Transactional
    public DbConnection unarchive(long id, String actor) {
        DbConnection db = get(id);
        if (!db.isArchived()) {
            throw UniCampaignException.withKey(ErrorCode.SYNC_ARCHIVED, "error.SYNC_ARCHIVED.notArchived",
                    "Đang hoạt động, không cần khôi phục");
        }
        db.setArchived(false);
        db.setArchivedAt(null);
        db.setArchivedBy(null);
        db.setUpdatedAt(Instant.now());
        db.setUpdatedBy(actor);
        return db;
    }

    /**
     * Mở thử kết nối và lưu kết quả. Không chạy trong transaction: chờ nguồn có thể tới {@value
     * SourceConnector#CONNECT_TIMEOUT_SECONDS} giây, không giữ kết nối DB trong lúc đó.
     */
    public TestOutcome testConnection(long id, String actor) {
        DbConnection db = repo.findById(id).orElseThrow(() -> notFound(id));
        boolean ok;
        String message;
        long t0 = System.nanoTime();
        try (Connection ignored = sources.open(db)) {
            ok = true;
            message = "Kết nối " + db.getSourceType() + " thành công (" + (System.nanoTime() - t0) / 1_000_000 + " ms)";
        } catch (SQLException e) {
            ok = false;
            message = SourceConnector.describe(e);
        } catch (UniCampaignException e) {
            ok = false;
            message = e.getMessage();
        } catch (RuntimeException e) {
            ok = false;
            message = "Kết nối thất bại: " + SourceConnector.abbreviate(e.getMessage());
        }
        Instant now = Instant.now();
        db.setLastTestAt(now);
        db.setLastTestStatus(ok ? TestStatus.OK : TestStatus.FAILED);
        db.setLastTestMessage(message.length() > 2000 ? message.substring(0, 2000) : message);
        repo.save(db);
        log.info("[SYNC] {} kiểm tra kết nối CSDL nguồn '{}': {}", actor, db.getName(), message);
        return new TestOutcome(ok, message, now);
    }

    // ───── Kiểm tra + áp dụng đầu vào ─────

    private void apply(DbConnection db, DbConnectionInput in, boolean creating) {
        List<FieldViolation> errors = new ArrayList<>();
        String name = Texts.trimToNull(in.name());
        if (name == null) {
            errors.add(required("name"));
        } else if (name.length() > MAX_NAME) {
            errors.add(maxLength("name", MAX_NAME));
        }
        if (in.sourceType() == null) {
            errors.add(required("sourceType"));
        }
        String url = Texts.trimToNull(in.connectionUrl());
        if (url == null) {
            errors.add(required("connectionUrl"));
        } else if (url.length() > MAX_URL) {
            errors.add(maxLength("connectionUrl", MAX_URL));
        } else if (in.sourceType() != null) {
            if (!in.sourceType().accepts(url)) {
                String prefixes = in.sourceType().urlPrefixes().stream().sorted().collect(Collectors.joining(" / "));
                errors.add(new FieldViolation("connectionUrl", "error.validation.jdbcUrlPrefix",
                        "URL JDBC của " + in.sourceType() + " phải bắt đầu bằng " + prefixes, prefixes));
            }
            List<String> forbidden = SourceConnector.forbiddenParams(in.sourceType(), url);
            if (!forbidden.isEmpty()) {
                String list = String.join(", ", forbidden);
                errors.add(new FieldViolation("connectionUrl", "error.validation.jdbcUrlParam",
                        "URL JDBC không được chứa tham số " + list, list));
            }
        }
        String username = Texts.trimToNull(in.username());
        if (username != null && username.length() > MAX_USERNAME) {
            errors.add(maxLength("username", MAX_USERNAME));
        }
        String description = Texts.trimToNull(in.description());
        if (description != null && description.length() > MAX_DESCRIPTION) {
            errors.add(maxLength("description", MAX_DESCRIPTION));
        }
        if (!errors.isEmpty()) {
            throw UniCampaignException.validation(errors);
        }
        boolean duplicate = creating ? repo.existsByNameIgnoreCase(name) : repo.existsByNameIgnoreCaseAndIdNot(name, db.getId());
        if (duplicate) {
            throw UniCampaignException.withKey(ErrorCode.SYNC_NAME_DUPLICATE, "error.SYNC_NAME_DUPLICATE",
                    "Tên '" + name + "' đã được dùng", name);
        }
        db.setName(name);
        db.setSourceType(in.sourceType());
        db.setConnectionUrl(url);
        db.setUsername(username);
        db.setDescription(description);
        if (in.enabled() != null) {
            db.setEnabled(in.enabled());
        }
        if (in.clearPassword()) {
            db.setPasswordEnc(null);
        } else if (in.password() != null && !in.password().isEmpty()) {
            db.setPasswordEnc(cipher.encrypt(in.password()));
        }
    }

    static UniCampaignException archived(String name) {
        return UniCampaignException.withKey(ErrorCode.SYNC_ARCHIVED, "error.SYNC_ARCHIVED.database",
                "CSDL nguồn '" + name + "' đã lưu trữ — khôi phục trước khi dùng", name);
    }

    private static FieldViolation required(String field) {
        return new FieldViolation(field, "error.validation.required", "Không được để trống");
    }

    private static FieldViolation maxLength(String field, int max) {
        return new FieldViolation(field, "error.validation.maxLength", "Tối đa " + max + " ký tự", max);
    }

    static UniCampaignException notFound(long id) {
        return UniCampaignException.notFound("error.notFound.dbConnection", "Không tìm thấy CSDL nguồn (id=" + id + ")", id);
    }
}
