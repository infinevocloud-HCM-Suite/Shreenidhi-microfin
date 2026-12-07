package com.shreenidhi.microfin;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/** Throwaway MySQL with the same server settings and init grants as infra/docker-compose.yml. */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    MySQLContainer mysqlContainer() {
        Path initScript = Files.exists(Path.of("../infra/mysql-init/01-schemas.sql"))
            ? Path.of("../infra/mysql-init/01-schemas.sql")
            : Path.of("infra/mysql-init/01-schemas.sql");
        return new MySQLContainer(DockerImageName.parse("mysql:8.4"))
            .withDatabaseName("sn_core")
            .withUsername("root")
            .withStartupTimeout(Duration.ofMinutes(5))
            .withCopyFileToContainer(
                MountableFile.forHostPath(initScript.toAbsolutePath().normalize()),
                "/docker-entrypoint-initdb.d/01-schemas.sql")
            .withCommand(
                "--character-set-server=utf8mb4",
                "--collation-server=utf8mb4_0900_ai_ci",
                "--lower-case-table-names=1",
                "--default-time-zone=+05:30");
    }
}
