package com.shreenidhi.microfin.common.jobs;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.mysql.MySQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Proves V1 Flyway migration and Hibernate ddl-auto=validate succeed when the connection's
 * default database is {@code sn_business} rather than {@code sn_core} (verifying @Table(catalog = "sn_core")).
 */
@SpringBootTest
@ActiveProfiles("test")
class JobRunLogCatalogValidationTest {

    @ServiceConnection
    static final MySQLContainer MYSQL_BUSINESS_DEFAULT = new MySQLContainer(DockerImageName.parse("mysql:8.4"))
        .withDatabaseName("sn_business")
        .withUsername("root")
        .withStartupTimeout(Duration.ofMinutes(5))
        .withCommand(
            "--character-set-server=utf8mb4",
            "--collation-server=utf8mb4_0900_ai_ci",
            "--lower-case-table-names=1",
            "--default-time-zone=+05:30");

    @Autowired
    DataSource dataSource;

    @Test
    void v1MigrationCreatesUniqueKeyAndValidatePassesAgainstSnBusinessConnection() {
        List<String> indexes = new JdbcTemplate(dataSource).queryForList(
            """
            SELECT DISTINCT index_name
            FROM information_schema.statistics
            WHERE table_schema = 'sn_core' AND table_name = 'job_run_log' AND non_unique = 0
            """,
            String.class);

        assertThat(indexes).contains("PRIMARY", "uk_job_run_log_job_date");
    }
}

