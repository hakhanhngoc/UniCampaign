package com.unitel.unicampaign.infra;

import com.unitel.unicampaign.domain.audit.AuditLogRepository;
import com.unitel.unicampaign.domain.auth.RefreshTokenRepository;
import com.unitel.unicampaign.domain.permission.RolePermissionRepository;
import com.unitel.unicampaign.domain.pricing.PriceQuoteRepository;
import com.unitel.unicampaign.domain.user.AppUserRepository;
import com.unitel.unicampaign.domain.workspace.WorkspaceMemberRepository;
import com.unitel.unicampaign.domain.workspace.WorkspaceRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.jpa.HibernatePersistenceProvider;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Không cần DB: dựng metamodel Hibernate (PostgreSQLDialect, tắt truy cập JDBC metadata) rồi tạo từng
 * repository — Spring Data sẽ parse/validate mọi JPQL {@code @Query} (+ countQuery) và tên derived query.
 * Lý do: profile chạy {@code repositories.bootstrap-mode: lazy} nên lỗi JPQL chỉ lộ ở request đầu tiên.
 */
class RepositoryQueryValidationTest {

    static LocalContainerEntityManagerFactoryBean factoryBean;
    static EntityManagerFactory emf;

    @BeforeAll
    static void boot() {
        factoryBean = new LocalContainerEntityManagerFactoryBean();
        factoryBean.setPackagesToScan("com.unitel.unicampaign.domain");
        factoryBean.setPersistenceProvider(new HibernatePersistenceProvider());
        factoryBean.setJpaPropertyMap(Map.of(
                "hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect",
                "hibernate.boot.allow_jdbc_metadata_access", "false",
                "hibernate.hbm2ddl.auto", "none",
                "jakarta.persistence.validation.mode", "none"));
        factoryBean.afterPropertiesSet();
        emf = factoryBean.getObject();
    }

    @AfterAll
    static void close() {
        factoryBean.destroy();
    }

    @ParameterizedTest
    @ValueSource(classes = {
            AppUserRepository.class,
            RefreshTokenRepository.class,
            WorkspaceRepository.class,
            WorkspaceMemberRepository.class,
            RolePermissionRepository.class,
            PriceQuoteRepository.class,
            AuditLogRepository.class,
            com.unitel.unicampaign.domain.audit.external.ExternalCallRepository.class,
            com.unitel.unicampaign.domain.settings.SenderNumberRepository.class,
            com.unitel.unicampaign.domain.settings.TestWhitelistRepository.class,
            com.unitel.unicampaign.domain.settings.GoalCategoryRepository.class,
            com.unitel.unicampaign.domain.notification.NotificationRepository.class,
            com.unitel.unicampaign.domain.settings.NotificationSettingRepository.class,
            com.unitel.unicampaign.domain.charging.ChargingGatewaySettingRepository.class,
            com.unitel.unicampaign.domain.wallet.UMoneyGatewaySettingRepository.class,
            com.unitel.unicampaign.domain.ussd.UssdGatewaySettingRepository.class,
            com.unitel.unicampaign.domain.audience.Bccs3SourceSettingRepository.class,
            com.unitel.unicampaign.domain.mail.MailSettingRepository.class,
            com.unitel.unicampaign.domain.mail.MailOutboxRepository.class,
            com.unitel.unicampaign.domain.segment.SegmentRepository.class,
            com.unitel.unicampaign.domain.campaign.CampaignGroupRepository.class,
            com.unitel.unicampaign.domain.campaign.CampaignRepository.class,
            com.unitel.unicampaign.domain.sync.DbConnectionRepository.class,
            com.unitel.unicampaign.domain.sync.SyncProcessRepository.class,
            com.unitel.unicampaign.domain.sync.SyncRunHistoryRepository.class,
            com.unitel.unicampaign.domain.sync.SyncDependencyRepository.class
    })
    void repositoryQueriesAreValid(Class<?> repositoryInterface) {
        EntityManager em = SharedEntityManagerCreator.createSharedEntityManager(emf);
        Object repo = new JpaRepositoryFactory(em).getRepository(repositoryInterface);
        assertThat(repo).isInstanceOf(repositoryInterface);
    }
}
