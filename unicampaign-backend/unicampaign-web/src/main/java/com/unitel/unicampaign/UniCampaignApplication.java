package com.unitel.unicampaign;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/** Không dùng UserDetailsService (JWT tự dựng principal) → tắt auto-config sinh mật khẩu mặc định. */
@SpringBootApplication(scanBasePackages = "com.unitel.unicampaign", exclude = UserDetailsServiceAutoConfiguration.class)
@EntityScan(basePackages = "com.unitel.unicampaign.domain")
@EnableJpaRepositories(basePackages = "com.unitel.unicampaign.domain")
public class UniCampaignApplication {

    public static void main(String[] args) {
        SpringApplication.run(UniCampaignApplication.class, args);
    }
}
