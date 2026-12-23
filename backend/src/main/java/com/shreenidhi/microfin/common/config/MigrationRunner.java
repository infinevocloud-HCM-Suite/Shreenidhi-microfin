package com.shreenidhi.microfin.common.config;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Runs in the Flyway container-apps job only ({@code SPRING_PROFILES_ACTIVE=prod,migrate}, T-30 rule 19):
 * Spring Boot's Flyway auto-configuration has already migrated by the time this runner starts, so it logs
 * the resulting schema version for the pipeline's log verdict and exits with code 0. Any migration failure
 * aborts startup before this runs, and the JVM exits non-zero.
 */
@Component
@Profile("migrate")
public class MigrationRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(MigrationRunner.class);

    private final ObjectProvider<Flyway> flyway;
    private final ConfigurableApplicationContext context;
    private final boolean exitJvm;

    public MigrationRunner(
        ObjectProvider<Flyway> flyway,
        ConfigurableApplicationContext context,
        @Value("${app.migrate.exit-jvm:true}") boolean exitJvm // false only in tests, so the JVM survives
    ) {
        this.flyway = flyway;
        this.context = context;
        this.exitJvm = exitJvm;
    }

    @Override
    public void run(ApplicationArguments args) {
        // The migrate profile ships placeholder auth defaults (application-migrate.yml) that are safe only
        // because no request is ever served: refuse to run inside a web application context.
        if (context instanceof org.springframework.web.context.WebApplicationContext) {
            throw new IllegalStateException(
                "migrate profile must not run with a web server: spring.main.web-application-type must stay 'none'");
        }
        Flyway fw = flyway.getIfAvailable();
        if (fw == null) {
            throw new IllegalStateException("migrate profile is active but no Flyway bean exists");
        }
        MigrationInfo current = fw.info().current();
        log.info("Migration job finished. Current version of schema: {}",
            current == null ? "<< Empty Schema >>" : current.getVersion());
        int code = SpringApplication.exit(context, () -> 0);
        if (exitJvm) {
            System.exit(code);
        }
    }
}
