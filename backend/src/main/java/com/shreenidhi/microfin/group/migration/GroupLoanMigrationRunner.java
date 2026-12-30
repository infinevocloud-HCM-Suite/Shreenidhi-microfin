package com.shreenidhi.microfin.group.migration;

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
 * Offline Spring Boot CLI runner for T-14 Part 2 ({@code 04b-group-loans-replay}), active only when
 * {@code --spring.profiles.active=migration} and {@code app.migration.scope=group}.
 */
@Slf4j
@Component
@Order(Ordered.LOWEST_PRECEDENCE)
@Profile("migration")
@ConditionalOnProperty(name = "app.migration.scope", havingValue = "group")
public class GroupLoanMigrationRunner implements ApplicationRunner {

    private final GroupLoanMigrationService migrationService;
    private final ConfigurableApplicationContext context;
    private final boolean exitJvm;

    public GroupLoanMigrationRunner(
        GroupLoanMigrationService migrationService,
        ConfigurableApplicationContext context,
        @Value("${app.migration.exit-jvm:true}") boolean exitJvm
    ) {
        this.migrationService = migrationService;
        this.context = context;
        this.exitJvm = exitJvm;
    }

    @Override
    public void run(ApplicationArguments args) {
        log.info("Starting T-14 offline group-loan migration runner");
        migrationService.migrateGroupLoans();
        if (exitJvm) {
            int code = SpringApplication.exit(context, () -> 0);
            System.exit(code);
        }
    }
}
