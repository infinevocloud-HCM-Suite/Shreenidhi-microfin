package com.shreenidhi.microfin;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
class MicrofinApplicationTests {

    @Autowired
    DataSource dataSource;

    @Test
    void contextLoadsAndFlywayCreatesTheThreeSchemas() {
        List<String> schemas = new JdbcTemplate(dataSource).queryForList(
            "SELECT schema_name FROM information_schema.schemata WHERE schema_name IN ('sn_core','sn_business','sn_group') ORDER BY 1",
            String.class);
        assertThat(schemas).containsExactly("sn_business", "sn_core", "sn_group");
    }
}
