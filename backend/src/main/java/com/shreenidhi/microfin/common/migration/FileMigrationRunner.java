package com.shreenidhi.microfin.common.migration;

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
 * Offline Spring Boot CLI runner for T-29 Part B ({@code 06-files}), active when
 * {@code --spring.profiles.active=migration} and {@code app.migration.scope=files}.
 */
@Slf4j
@Component
@Order(Ordered.LOWEST_PRECEDENCE)
@Profile("migration")
@ConditionalOnProperty(name = "app.migration.scope", havingValue = "files")
public class FileMigrationRunner implements ApplicationRunner {

    private final FileMigrationCoordinator coordinator;
    private final ConfigurableApplicationContext context;
    private final boolean exitJvm;

    public FileMigrationRunner(
        FileMigrationCoordinator coordinator,
        ConfigurableApplicationContext context,
        @Value("${app.migration.exit-jvm:true}") boolean exitJvm
    ) {
        this.coordinator = coordinator;
        this.context = context;
        this.exitJvm = exitJvm;
    }

    @Override
    public void run(ApplicationArguments args) {
        log.info("Starting T-29 offline legacy file migration runner");
        coordinator.migrateFiles();
        if (exitJvm) {
            int code = SpringApplication.exit(context, () -> 0);
            System.exit(code);
        }
    }
}
