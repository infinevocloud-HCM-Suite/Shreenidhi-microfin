package com.shreenidhi.microfin.business.applications;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.AccessAuthentications;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.core.auth.AccountPermissions;
import com.shreenidhi.microfin.core.identity.CorePermissions;
import com.shreenidhi.microfin.core.pipeline.PipelinePermissions;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** Integration tests (T-19 I1–I2) for the {@code loan-pipeline} menu seed and {@code GET /api/me/menu}. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class PipelineMenuIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired JdbcTemplate jdbc;

    @Test // I1
    void seedsLoanPipelineMenuItemAndReturnsItForBusinessUserWithPermission() throws Exception {
        Map<String, Object> row = jdbc.queryForMap("""
            SELECT m.kind, m.parent_id, m.path, m.icon, m.loan_type, m.sort_order, m.phone_bar_allowed,
                   p.code AS permission_code
              FROM sn_core.menu_item m
              JOIN sn_core.permission p ON p.id = m.permission_id
             WHERE m.item_key = 'loan-pipeline'
            """);
        assertThat(row.get("kind")).isEqualTo("ITEM");
        assertThat(row.get("parent_id")).isNull();
        assertThat(row.get("path")).isEqualTo("/app/pipeline");
        assertThat(row.get("icon")).isEqualTo("document");
        assertThat(row.get("loan_type")).isEqualTo("BUSINESS");
        assertThat(((Number) row.get("sort_order")).intValue()).isEqualTo(320);
        assertThat(row.get("phone_bar_allowed")).isIn(false, 0, 0L);
        assertThat(row.get("permission_code")).isEqualTo(PipelinePermissions.PIPELINE_APPLICATION_VIEW);

        Authentication auth = AccessAuthentications.from(
            new AccessClaims(1L, LoanType.BUSINESS, Set.of(1L), Map.of(
                AccountPermissions.ACCOUNT_MENU_VIEW, DataScope.ALL,
                PipelinePermissions.PIPELINE_APPLICATION_VIEW, DataScope.BRANCH
            )),
            "pipeline-viewer",
            "Pipeline Viewer"
        );

        mockMvc.perform(get("/api/me/menu").with(authentication(auth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items[?(@.key=='loan-pipeline')].path").value("/app/pipeline"))
            .andExpect(jsonPath("$.items[?(@.key=='loan-pipeline')].labelKey").value("menu.loan-pipeline"));
    }

    @Test // I2
    void excludesLoanPipelineWithoutPermissionOrInGroupWorkspace() throws Exception {
        Authentication withoutPermission = AccessAuthentications.from(
            new AccessClaims(1L, LoanType.BUSINESS, Set.of(1L), Map.of(
                AccountPermissions.ACCOUNT_MENU_VIEW, DataScope.ALL,
                CorePermissions.HOME_VIEW, DataScope.ALL
            )),
            "home-only",
            "Home Only"
        );

        mockMvc.perform(get("/api/me/menu").with(authentication(withoutPermission)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items[?(@.key=='loan-pipeline')]").isEmpty());

        Authentication groupWorkspace = AccessAuthentications.from(
            new AccessClaims(1L, LoanType.GROUP, Set.of(1L), Map.of(
                AccountPermissions.ACCOUNT_MENU_VIEW, DataScope.ALL,
                PipelinePermissions.PIPELINE_APPLICATION_VIEW, DataScope.ALL
            )),
            "group-viewer",
            "Group Viewer"
        );

        mockMvc.perform(get("/api/me/menu").with(authentication(groupWorkspace)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items[?(@.key=='loan-pipeline')]").isEmpty());
    }
}
