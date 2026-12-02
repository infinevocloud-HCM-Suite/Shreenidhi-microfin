package com.shreenidhi.microfin;

import java.time.Duration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

/** Throwaway MySQL with the same server settings as infra/docker-compose.yml. Root so Flyway can create the 3 schemas. */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    MySQLContainer mysqlContainer() {
        return new MySQLContainer(DockerImageName.parse("mysql:8.4"))
            .withDatabaseName("sn_core")
            .withUsername("root")
            .withStartupTimeout(Duration.ofMinutes(5))
            .withCommand(
                "--character-set-server=utf8mb4",
                "--collation-server=utf8mb4_0900_ai_ci",
                "--lower-case-table-names=1",
                "--default-time-zone=+05:30");
    }
}
