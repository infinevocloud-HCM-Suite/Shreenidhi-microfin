package com.shreenidhi.microfin;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.UUID;
import org.springframework.boot.flyway.autoconfigure.FlywayConnectionDetails;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * Throwaway MySQL with the same server settings and init grants as {@code infra/docker-compose.yml}.
 * Exercises the real {@code sn_migrate} (Flyway DDL + grants) vs {@code sn_app} (runtime DML) user split.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    public static final String APP_USER = "sn_app";
    public static final String MIGRATE_USER = "sn_migrate";

    private static final String APP_PASSWORD = "app-" + UUID.randomUUID();
    private static final String MIGRATE_PASSWORD = "mig-" + UUID.randomUUID();

    @Bean
    @ServiceConnection
    MySQLContainer mysqlContainer() {
        Path initDir = resolveInitDir();
        return new MySQLContainer(DockerImageName.parse("mysql:8.4"))
            .withDatabaseName("sn_core")
            .withUsername(APP_USER)
            .withPassword(APP_PASSWORD)
            .withEnv("DB_USER", APP_USER)
            .withEnv("DB_PASSWORD", APP_PASSWORD)
            .withEnv("FLYWAY_USER", MIGRATE_USER)
            .withEnv("FLYWAY_PASSWORD", MIGRATE_PASSWORD)
            .withStartupTimeout(Duration.ofMinutes(5))
            .withCopyFileToContainer(
                MountableFile.forHostPath(initDir.resolve("01-schemas.sql").toAbsolutePath().normalize()),
                "/docker-entrypoint-initdb.d/01-schemas.sql")
            .withCopyFileToContainer(
                MountableFile.forHostPath(initDir.resolve("02-users.sh").toAbsolutePath().normalize(), 0755),
                "/docker-entrypoint-initdb.d/02-users.sh")
            .withCommand(
                "--character-set-server=utf8mb4",
                "--collation-server=utf8mb4_0900_ai_ci",
                "--lower-case-table-names=1",
                "--default-time-zone=+05:30");
    }

    @Bean
    @Primary
    FlywayConnectionDetails testcontainersFlywayConnectionDetails(MySQLContainer mysqlContainer) {
        return new FlywayConnectionDetails() {
            @Override
            public String getUsername() {
                return MIGRATE_USER;
            }

            @Override
            public String getPassword() {
                return MIGRATE_PASSWORD;
            }

            @Override
            public String getJdbcUrl() {
                return mysqlContainer.getJdbcUrl();
            }

            @Override
            public String getDriverClassName() {
                return mysqlContainer.getDriverClassName();
            }
        };
    }

    /** Creates an admin/migration {@link JdbcTemplate} ({@code sn_migrate}) for test fixture cleanup only. */
    public static JdbcTemplate migrateJdbcTemplate(MySQLContainer mysqlContainer) {
        return new JdbcTemplate(
            new DriverManagerDataSource(mysqlContainer.getJdbcUrl(), MIGRATE_USER, MIGRATE_PASSWORD));
    }

    private static Path resolveInitDir() {
        Path fromBackend = Path.of("../infra/mysql-init");
        return Files.exists(fromBackend) ? fromBackend : Path.of("infra/mysql-init");
    }
}
