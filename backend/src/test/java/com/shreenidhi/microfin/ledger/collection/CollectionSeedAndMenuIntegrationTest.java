package com.shreenidhi.microfin.ledger.collection;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/** Integration test (I1) verifying V25 seeds the collection-screen menu item without role_phone_bar pins. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class CollectionSeedAndMenuIntegrationTest {

    @Autowired
    JdbcTemplate jdbc;

    @Test // I1
    void seedsCollectionScreenMenuItemWithoutPhoneBarPins() {
        Map<String, Object> item = jdbc.queryForMap("""
            SELECT m.id, m.kind, m.path, m.icon, m.loan_type, m.sort_order, m.phone_bar_allowed,
                   p.code AS permission_code, g.item_key AS parent_key
              FROM sn_core.menu_item m
              JOIN sn_core.permission p ON p.id = m.permission_id
              JOIN sn_core.menu_item g ON g.id = m.parent_id
             WHERE m.item_key = 'collection-screen'
            """);
        assertThat(item.get("kind")).isEqualTo("ITEM");
        assertThat(item.get("parent_key")).isEqualTo("collection");
        assertThat(item.get("path")).isEqualTo("/app/collection");
        assertThat(item.get("icon")).isEqualTo("rupee");
        assertThat(item.get("loan_type")).isEqualTo("BOTH");
        assertThat(((Number) item.get("sort_order")).intValue()).isEqualTo(400);
        assertThat(item.get("phone_bar_allowed")).isIn(true, 1, 1L);
        assertThat(item.get("permission_code")).isEqualTo("collection.view");

        Integer pinCount = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.role_phone_bar WHERE menu_item_id = ?",
            Integer.class,
            item.get("id"));
        assertThat(pinCount).isZero();
    }
}

