package com.shreenidhi.microfin.business.migration;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Offline Spring Boot CLI runner activated only under {@code --spring.profiles.active=migration}.
 * Runs after bootstrap runners complete and lets the non-web JVM exit cleanly (Decision E2).
 */
@Slf4j
@Component
@Order(Ordered.LOWEST_PRECEDENCE)
@Profile("migration")
@RequiredArgsConstructor
public class BusinessLoanMigrationRunner implements ApplicationRunner {

    private final BusinessLoanMigrationService migrationService;

    @Override
    public void run(ApplicationArguments args) {
        log.info("Starting T-13 offline business-loan migration runner");
        migrationService.migrateBusinessLoans();
    }
}
