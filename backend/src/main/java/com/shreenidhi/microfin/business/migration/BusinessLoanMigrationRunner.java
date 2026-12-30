package com.shreenidhi.microfin.business.migration;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Offline Spring Boot CLI runner activated only under {@code --spring.profiles.active=migration}.
 * Runs after bootstrap runners complete and exits the non-web JVM cleanly (T-45 rule 6, decision E2;
 * same exit pattern as {@code MigrationRunner}).
 */
@Slf4j
@Component
@Order(Ordered.LOWEST_PRECEDENCE)
@Profile("migration")
@ConditionalOnProperty(name = "app.migration.scope", havingValue = "business", matchIfMissing = true)
public class BusinessLoanMigrationRunner implements ApplicationRunner {

    private final BusinessLoanMigrationService migrationService;
    private final ConfigurableApplicationContext context;
    private final boolean exitJvm;

    public BusinessLoanMigrationRunner(
        BusinessLoanMigrationService migrationService,
        ConfigurableApplicationContext context,
        @Value("${app.migration.exit-jvm:true}") boolean exitJvm
    ) {
        this.migrationService = migrationService;
        this.context = context;
        this.exitJvm = exitJvm;
    }

    @Override
    public void run(ApplicationArguments args) {
        log.info("Starting T-45 Part B offline business-loan migration runner");
        migrationService.migrateBusinessLoans();
        if (exitJvm) {
            int code = SpringApplication.exit(context, () -> 0);
            System.exit(code);
        }
    }
}
