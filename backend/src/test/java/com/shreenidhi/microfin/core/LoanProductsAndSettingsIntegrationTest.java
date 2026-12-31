package com.shreenidhi.microfin.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.WithCurrentUser;
import com.shreenidhi.microfin.common.time.AppTime;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@AutoConfigureMockMvc
@Import({
    TestcontainersConfiguration.class,
    LoanProductsAndSettingsIntegrationTest.SettingsTestConfig.class
})
@ActiveProfiles("test")
class LoanProductsAndSettingsIntegrationTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class SettingsTestConfig {

        @Bean
        @Primary
        Clock fixedSettingsClock() {
            return Clock.fixed(Instant.parse("2026-12-04T04:30:00Z"), AppTime.IST);
        }
    }

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    MySQLContainer mysqlContainer;

    @Autowired
    ObjectMapper objectMapper;

    @BeforeEach
    void resetToV5SeedBaseline() {
        JdbcTemplate mig = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        mig.update("DELETE FROM sn_core.audit_log WHERE table_name IN "
            + "('loan_product','loan_product_range','penalty_rule','penalty_slab','product_document',"
            + "'app_setting','holiday','financial_year','lookup_type','lookup_value')");
        mig.update("DELETE FROM sn_core.product_document WHERE product_id IN "
            + "(SELECT id FROM sn_core.loan_product WHERE code NOT IN ('BL-STD', 'GL-STD'))");
        mig.update("DELETE FROM sn_core.penalty_slab WHERE penalty_rule_id IN "
            + "(SELECT r.id FROM sn_core.penalty_rule r JOIN sn_core.loan_product p ON p.id = r.product_id "
            + "WHERE p.code NOT IN ('BL-STD', 'GL-STD'))");
        mig.update("DELETE FROM sn_core.penalty_rule WHERE product_id IN "
            + "(SELECT id FROM sn_core.loan_product WHERE code NOT IN ('BL-STD', 'GL-STD'))");
        mig.update("DELETE FROM sn_core.loan_product_range WHERE product_id IN "
            + "(SELECT id FROM sn_core.loan_product WHERE code NOT IN ('BL-STD', 'GL-STD'))");
        mig.update("DELETE FROM sn_core.loan_product WHERE code NOT IN ('BL-STD', 'GL-STD')");
        mig.update("UPDATE sn_core.loan_product SET is_default = 1, active = 1, max_amount = 300000.00 WHERE code IN ('BL-STD', 'GL-STD')");

        mig.update("DELETE FROM sn_core.holiday");
        mig.update("DELETE FROM sn_core.financial_year WHERE code NOT IN ('25-26', '26-27')");
        mig.update("UPDATE sn_core.financial_year SET current_year = 0");
        mig.update("UPDATE sn_core.financial_year SET current_year = 1 WHERE code = '26-27'");
        mig.update("DELETE FROM sn_core.lookup_value WHERE code = 'TAILOR'");
        mig.update("DELETE FROM sn_core.audit_log WHERE table_name = 'holiday'");
        mig.update("UPDATE sn_core.app_setting SET setting_value = '0.00' WHERE setting_key = 'cash.limit_per_agent'");
        mig.update("DELETE FROM sn_core.users WHERE id = 7");
        mig.update("DELETE FROM sn_core.user_login WHERE id = 7");
        mig.update("INSERT INTO sn_core.user_login (id, username, password_hash, must_reset_password, active, created_at, created_by) "
            + "VALUES (7, 'asha.patel', '!', 0, 1, CURRENT_TIMESTAMP(3), 1)");
        mig.update("INSERT INTO sn_core.users (id, login_id, first_name, last_name, active, created_at, created_by) "
            + "VALUES (7, 7, 'Asha', 'Patel', 1, CURRENT_TIMESTAMP(3), 1)");
    }

    @Test // I1
    void flywayV5SeedsAllTablesAndPermissionsCorrectly() {
        assertThat(count("SELECT COUNT(*) FROM sn_core.loan_product")).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM sn_core.loan_product_range")).isEqualTo(10);
        assertThat(count("SELECT COUNT(*) FROM sn_core.penalty_rule")).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM sn_core.penalty_slab")).isEqualTo(3);
        assertThat(count("SELECT COUNT(*) FROM sn_core.product_document")).isEqualTo(10);
        assertThat(count("SELECT COUNT(*) FROM sn_core.lookup_type")).isEqualTo(6);
        assertThat(count("SELECT COUNT(*) FROM sn_core.lookup_value")).isEqualTo(37); // 30 base + 1 (T-35) + 6 OCCUPATION (T-41)
        assertThat(count("SELECT COUNT(*) FROM sn_core.financial_year")).isEqualTo(2);
        assertThat(count("SELECT COUNT(*) FROM sn_core.financial_year WHERE current_year = 1 AND code = '26-27'"))
            .isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM sn_core.app_setting "
            + "WHERE setting_key IN ('cash.limit_per_agent', 'golive.business_date', 'golive.group_date')"))
            .isEqualTo(3);
        assertThat(count("SELECT COUNT(*) FROM sn_core.permission WHERE code LIKE 'settings.%' OR code IN ('product.read','lookup.read')"))
            .isEqualTo(8);
        assertThat(count("SELECT COUNT(*) FROM sn_core.permission c "
            + "JOIN sn_core.permission p ON p.id = c.parent_id WHERE p.code = 'settings.view'"))
            .isEqualTo(5);

        assertThat(jdbcTemplate.queryForList("SELECT code FROM sn_core.loan_product ORDER BY code", String.class))
            .containsExactly("BL-STD", "GL-STD");
        assertThat(jdbcTemplate.queryForList("SELECT code FROM sn_core.lookup_type ORDER BY code", String.class))
            .containsExactly("ADDRESS_PROOF_TYPE", "BUSINESS_TYPE", "FILE_TYPE", "OCCUPATION", "PAYMENT_MODE", "RELATION");
        assertThat(jdbcTemplate.queryForList("SELECT setting_key FROM sn_core.app_setting ORDER BY setting_key", String.class))
            .containsExactly("cash.limit_per_agent", "centre.default_max_members", "centre.default_min_members",
                "golive.business_date", "golive.group_date",
                "notify.receipt.auto_channel", "notify.receipt.company_name",
                "notify.sms.max_retries", "notify.sms.retry_delay_minutes",
                "pipeline.tele_max_attempts",
                "receipt.bounce_charge", "receipt.bounce_window_days", "receipt.reversal_window_days",
                "report.email_alert_recipients", "report.email_allowed_domains", "report.email_max_retries",
                "session.idle_minutes_app", "session.idle_minutes_office", "session.max_active", "session.max_hours");
    }

    @Test // I2, I3
    void listsSeededProductsScopedByWorkspaceLoanType() throws Exception {
        mockMvc.perform(get("/api/settings/products").with(authUser(7, LoanType.BUSINESS, "settings.view")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$", hasSize(1)))
            .andExpect(jsonPath("$[0].code").value("BL-STD"))
            .andExpect(content().string(containsString("\"interestRate\":1.5000")))
            .andExpect(content().string(containsString("\"maxAmount\":300000.00")))
            .andExpect(jsonPath("$[0].ranges", hasSize(5)))
            .andExpect(jsonPath("$[0].penalty.ruleType").value("MONTHLY_FLAT"))
            .andExpect(jsonPath("$[0].penalty.amount").value(500.0));

        mockMvc.perform(get("/api/settings/products").with(authUser(7, LoanType.GROUP, "settings.view")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$", hasSize(1)))
            .andExpect(jsonPath("$[0].code").value("GL-STD"))
            .andExpect(jsonPath("$[0].penalty.ruleType").value("PER_DAY_SLAB"))
            .andExpect(jsonPath("$[0].penalty.slabs", hasSize(3)))
            .andExpect(jsonPath("$[0].allowedFrequencies", containsInAnyOrder("DAILY", "WEEKLY", "MONTHLY")));
    }

    @Test // I4, I5, I6, I7, I8, I9, I15
    void productLifecycleDefaultSwitchAuditLocksValidationAndHistory() throws Exception {
        // I4: create BL-GOLD (max 3,00,000 with 4 ranges)
        MvcResult created = mockMvc.perform(post("/api/settings/products")
                .with(authUser(7, LoanType.BUSINESS, "settings.product.edit"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(productPayload("BL-GOLD", "Business gold", "2.0000", "300000", false, true, 0L,
                    RANGE_300K_4_ITEMS)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.code").value("BL-GOLD"))
            .andReturn();

        JsonNode createdNode = objectMapper.readTree(created.getResponse().getContentAsString());
        long goldId = createdNode.get("id").asLong();
        long goldVersion = createdNode.get("version").asLong();

        Long createdBy = jdbcTemplate.queryForObject(
            "SELECT created_by FROM sn_core.loan_product WHERE id = ?", Long.class, goldId);
        assertThat(createdBy).isEqualTo(7L);
        assertThat(count("SELECT COUNT(*) FROM sn_core.audit_log WHERE table_name = 'loan_product' "
            + "AND action = 'SETTING' AND row_id = " + goldId)).isEqualTo(1);

        // I15: history returns Asha Patel
        mockMvc.perform(get("/api/settings/history")
                .param("table", "loan_product")
                .param("rowId", String.valueOf(goldId))
                .with(authUser(7, LoanType.BUSINESS, "settings.history.view")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content", hasSize(1)))
            .andExpect(jsonPath("$.content[0].userName").value("Asha Patel"))
            .andExpect(jsonPath("$.content[0].after.ranges", hasSize(4)));

        // I5: create a product with isDefault=true -> BL-STD cleared, only one default for BUSINESS
        mockMvc.perform(post("/api/settings/products")
                .with(authUser(7, LoanType.BUSINESS, "settings.product.edit"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(productPayload("BL-PREM", "Business premium", "1.7500", "200000", true, true, 0L,
                    RANGE_200K_3_ITEMS)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.isDefault").value(true));
        assertThat(count("SELECT is_default FROM sn_core.loan_product WHERE code = 'BL-STD'")).isEqualTo(0);
        assertThat(count("SELECT COUNT(*) FROM sn_core.loan_product WHERE loan_type = 'BUSINESS' AND is_default = 1"))
            .isEqualTo(1);

        // Make BL-GOLD default via PUT -> BL-PREM cleared, still one default for BUSINESS
        mockMvc.perform(put("/api/settings/products/" + goldId)
                .with(authUser(7, LoanType.BUSINESS, "settings.product.edit"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(productPayload("BL-GOLD", "Business gold", "2.0000", "300000", true, true, goldVersion, null)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.isDefault").value(true));
        assertThat(count("SELECT COUNT(*) FROM sn_core.loan_product WHERE loan_type = 'BUSINESS' AND is_default = 1"))
            .isEqualTo(1);

        // I6: cannot deactivate default product
        long updatedVersion = jdbcTemplate.queryForObject(
            "SELECT version FROM sn_core.loan_product WHERE id = ?", Long.class, goldId);
        mockMvc.perform(put("/api/settings/products/" + goldId)
                .with(authUser(7, LoanType.BUSINESS, "settings.product.edit"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(productPayload("BL-GOLD", "Business gold", "2.0000", "300000", true, false, updatedVersion, null)))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("DEFAULT_PRODUCT"));

        // I7: stale version -> 409 CONFLICT without audit row
        int auditBeforeConflict = count("SELECT COUNT(*) FROM sn_core.audit_log WHERE table_name = 'loan_product'");
        mockMvc.perform(put("/api/settings/products/" + goldId)
                .with(authUser(7, LoanType.BUSINESS, "settings.product.edit"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(productPayload("BL-GOLD", "Business gold", "2.0000", "300000", true, true, 0L, null)))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("CONFLICT"));
        assertThat(count("SELECT COUNT(*) FROM sn_core.audit_log WHERE table_name = 'loan_product'"))
            .isEqualTo(auditBeforeConflict);

        // I8: lowering maxAmount to 2,00,000 without ranges fails RANGES_MISMATCH; with 3 matching ranges succeeds
        long goldVerNow = jdbcTemplate.queryForObject(
            "SELECT version FROM sn_core.loan_product WHERE id = ?", Long.class, goldId);
        mockMvc.perform(put("/api/settings/products/" + goldId)
                .with(authUser(7, LoanType.BUSINESS, "settings.product.edit"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(productPayload("BL-GOLD", "Business gold", "2.0000", "200000", true, true, goldVerNow, null)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("RANGES_MISMATCH"));

        mockMvc.perform(put("/api/settings/products/" + goldId)
                .with(authUser(7, LoanType.BUSINESS, "settings.product.edit"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(productPayload("BL-GOLD", "Business gold", "2.0000", "200000", true, true, goldVerNow,
                    RANGE_200K_3_ITEMS)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.maxAmount").value(200000.0))
            .andExpect(jsonPath("$.ranges", hasSize(3)));

        // I9: cross-workspace GET -> 404
        long glStdId = jdbcTemplate.queryForObject(
            "SELECT id FROM sn_core.loan_product WHERE code = 'GL-STD'", Long.class);
        mockMvc.perform(get("/api/settings/products/" + glStdId)
                .with(authUser(7, LoanType.BUSINESS, "settings.view")))
            .andExpect(status().isNotFound());
    }

    @Test // I10
    @WithCurrentUser(id = 7, loanType = LoanType.BUSINESS, actions = {"product.read", "settings.product.edit"})
    void offeredProductsExcludesFutureAndInactiveAndSortsDefaultFirst() throws Exception {
        // Create future-effective and inactive products
        mockMvc.perform(post("/api/settings/products")
                .contentType(MediaType.APPLICATION_JSON)
                .content(productPayloadWithDate("BL-FUT", "Future loan", "2027-01-01", false, true)))
            .andExpect(status().isCreated());
        mockMvc.perform(post("/api/settings/products")
                .contentType(MediaType.APPLICATION_JSON)
                .content(productPayloadWithDate("BL-OFF", "Inactive loan", "2026-04-01", false, false)))
            .andExpect(status().isCreated());
        mockMvc.perform(post("/api/settings/products")
                .contentType(MediaType.APPLICATION_JSON)
                .content(productPayloadWithDate("BL-ACT", "Active loan", "2026-04-01", false, true)))
            .andExpect(status().isCreated());

        mockMvc.perform(get("/api/products"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$", hasSize(2)))
            .andExpect(jsonPath("$[0].code").value("BL-STD"))
            .andExpect(jsonPath("$[1].code").value("BL-ACT"));
    }

    @Test // I11
    @WithCurrentUser(id = 7, loanType = LoanType.BUSINESS, actions = {"settings.app.edit", "settings.view"})
    void appSettingsUpdateAuditsAndRejectsUnknownKey() throws Exception {
        mockMvc.perform(put("/api/settings/app/cash.limit_per_agent")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"value": "5000.00", "version": 0}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.value").value("5000.00"));

        assertThat(count("SELECT COUNT(*) FROM sn_core.audit_log WHERE table_name = 'app_setting' AND action = 'SETTING'"))
            .isEqualTo(1);

        mockMvc.perform(put("/api/settings/app/unknown.key")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"value": "1", "version": 0}
                    """))
            .andExpect(status().isNotFound());
    }

    @Test // I12
    @WithCurrentUser(id = 7, loanType = LoanType.BUSINESS, actions = {"settings.calendar.edit", "settings.view"})
    void holidayAddDuplicateAndPastDeleteRules() throws Exception {
        mockMvc.perform(post("/api/settings/holidays")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"date": "2027-01-26", "name": "Republic Day"}
                    """))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.date").value("2027-01-26"));

        mockMvc.perform(post("/api/settings/holidays")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"date": "2027-01-26", "name": "Republic Day"}
                    """))
            .andExpect(status().isConflict());

        MvcResult past = mockMvc.perform(post("/api/settings/holidays")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"date": "2026-12-01", "name": "Past Holiday"}
                    """))
            .andExpect(status().isCreated())
            .andReturn();
        long pastId = objectMapper.readTree(past.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(delete("/api/settings/holidays/" + pastId))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("HOLIDAY_IN_PAST"));
    }

    @Test // I13
    @WithCurrentUser(id = 7, loanType = LoanType.BUSINESS, actions = {"settings.calendar.edit", "settings.view"})
    void financialYearAddValidationAndSwitchCurrent() throws Exception {
        MvcResult added = mockMvc.perform(post("/api/settings/financial-years")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"code": "27-28", "startDate": "2027-04-01", "endDate": "2028-03-31"}
                    """))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.code").value("27-28"))
            .andReturn();
        long fy2728Id = objectMapper.readTree(added.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(post("/api/settings/financial-years")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"code": "28-29", "startDate": "2028-01-01", "endDate": "2028-12-31"}
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("FY_DATES"));

        mockMvc.perform(put("/api/settings/financial-years/" + fy2728Id + "/current"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currentYear").value(true));

        assertThat(count("SELECT COUNT(*) FROM sn_core.financial_year WHERE current_year = 1 AND code = '27-28'"))
            .isEqualTo(1);
        assertThat(count("SELECT COUNT(*) FROM sn_core.financial_year WHERE current_year = 1"))
            .isEqualTo(1);
    }

    @Test // I14
    @WithCurrentUser(id = 7, loanType = LoanType.BUSINESS, actions = {"settings.lookup.edit", "lookup.read"})
    void lookupAddFixedGuardAndDeactivate() throws Exception {
        MvcResult added = mockMvc.perform(post("/api/settings/lookups/BUSINESS_TYPE/values")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"code": "TAILOR", "label": "Tailor", "sortOrder": 7}
                    """))
            .andExpect(status().isCreated())
            .andReturn();
        JsonNode tailor = objectMapper.readTree(added.getResponse().getContentAsString());

        mockMvc.perform(post("/api/settings/lookups/PAYMENT_MODE/values")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"code": "CARD", "label": "Card", "sortOrder": 5}
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("LOOKUP_NOT_EDITABLE"));

        mockMvc.perform(put("/api/settings/lookups/BUSINESS_TYPE/values/" + tailor.get("id").asLong())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"label": "Tailor", "sortOrder": 7, "active": false, "version": %d}
                    """.formatted(tailor.get("version").asLong())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.active").value(false));

        mockMvc.perform(get("/api/lookups/BUSINESS_TYPE"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[?(@.code == 'TAILOR')]").isEmpty());
    }

    @ParameterizedTest(name = "{0} {1}") // I16
    @MethodSource("allEndpoints")
    void everyEndpointRequiresAuthenticationAndItsAction(HttpMethod method, String path, String body, String action)
        throws Exception {
        MockHttpServletRequestBuilder anonReq = MockMvcRequestBuilders.request(method, path);
        if (body != null) {
            anonReq.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        mockMvc.perform(anonReq)
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        MockHttpServletRequestBuilder noPermReq = MockMvcRequestBuilders.request(method, path)
            .with(authUser(7, LoanType.BUSINESS));
        if (body != null) {
            noPermReq.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        mockMvc.perform(noPermReq)
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    static Stream<Arguments> allEndpoints() {
        String validProduct = productPayload("BL-X", "X", "1.5", "200000", false, true, 0L, RANGE_200K_3_ITEMS);
        return Stream.of(
            Arguments.of(HttpMethod.GET, "/api/settings/products", null, "settings.view"),
            Arguments.of(HttpMethod.GET, "/api/settings/products/1", null, "settings.view"),
            Arguments.of(HttpMethod.POST, "/api/settings/products", validProduct, "settings.product.edit"),
            Arguments.of(HttpMethod.PUT, "/api/settings/products/1", validProduct, "settings.product.edit"),
            Arguments.of(HttpMethod.PUT, "/api/settings/products/1/ranges",
                "{\"version\":0,\"ranges\":[{\"minAmount\":1,\"maxAmount\":200000,\"tenuresMonths\":[12]}]}", "settings.product.edit"),
            Arguments.of(HttpMethod.PUT, "/api/settings/products/1/documents",
                "{\"version\":0,\"documents\":[]}", "settings.product.edit"),
            Arguments.of(HttpMethod.GET, "/api/products", null, "product.read"),
            Arguments.of(HttpMethod.GET, "/api/settings/app", null, "settings.view"),
            Arguments.of(HttpMethod.PUT, "/api/settings/app/cash.limit_per_agent", "{\"value\":\"0.00\",\"version\":0}", "settings.app.edit"),
            Arguments.of(HttpMethod.GET, "/api/settings/holidays", null, "settings.view"),
            Arguments.of(HttpMethod.POST, "/api/settings/holidays", "{\"date\":\"2027-01-26\",\"name\":\"RD\"}", "settings.calendar.edit"),
            Arguments.of(HttpMethod.DELETE, "/api/settings/holidays/1", null, "settings.calendar.edit"),
            Arguments.of(HttpMethod.GET, "/api/settings/financial-years", null, "settings.view"),
            Arguments.of(HttpMethod.POST, "/api/settings/financial-years",
                "{\"code\":\"27-28\",\"startDate\":\"2027-04-01\",\"endDate\":\"2028-03-31\"}", "settings.calendar.edit"),
            Arguments.of(HttpMethod.PUT, "/api/settings/financial-years/1/current", null, "settings.calendar.edit"),
            Arguments.of(HttpMethod.GET, "/api/lookups/BUSINESS_TYPE", null, "lookup.read"),
            Arguments.of(HttpMethod.GET, "/api/settings/lookups", null, "settings.view"),
            Arguments.of(HttpMethod.POST, "/api/settings/lookups/BUSINESS_TYPE/values",
                "{\"code\":\"TAILOR\",\"label\":\"Tailor\",\"sortOrder\":7}", "settings.lookup.edit"),
            Arguments.of(HttpMethod.PUT, "/api/settings/lookups/BUSINESS_TYPE/values/1",
                "{\"label\":\"Retail\",\"sortOrder\":1,\"active\":true,\"version\":0}", "settings.lookup.edit"),
            Arguments.of(HttpMethod.GET, "/api/settings/history", null, "settings.history.view")
        );
    }

    @Test // review 2026-12-09: ranges-only and documents-only replace bump the version (rule 21) and audit
    void replaceRangesAndDocumentsBumpVersionAndAudit() throws Exception {
        MvcResult created = mockMvc.perform(post("/api/settings/products")
                .with(authUser(7, LoanType.BUSINESS, "settings.product.edit"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(productPayload("BL-RNG", "Range test", "1.5000", "300000", false, true, 0L,
                    RANGE_300K_4_ITEMS)))
            .andExpect(status().isCreated())
            .andReturn();
        JsonNode node = objectMapper.readTree(created.getResponse().getContentAsString());
        long id = node.get("id").asLong();
        long v0 = node.get("version").asLong();

        // ranges-only replace: 5 ranges, version must move on
        MvcResult afterRanges = mockMvc.perform(put("/api/settings/products/" + id + "/ranges")
                .with(authUser(7, LoanType.BUSINESS, "settings.product.edit"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\": " + v0 + ", \"ranges\": " + RANGE_300K_5_ITEMS + "}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.ranges", hasSize(5)))
            .andReturn();
        long v1 = objectMapper.readTree(afterRanges.getResponse().getContentAsString()).get("version").asLong();
        assertThat(v1).isGreaterThan(v0);
        assertThat(jdbcTemplate.queryForObject("SELECT version FROM sn_core.loan_product WHERE id = ?", Long.class, id))
            .isEqualTo(v1);
        assertThat(count("SELECT COUNT(*) FROM sn_core.loan_product_range WHERE product_id = " + id)).isEqualTo(5);

        // a second writer still holding v0 is refused
        mockMvc.perform(put("/api/settings/products/" + id + "/ranges")
                .with(authUser(7, LoanType.BUSINESS, "settings.product.edit"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\": " + v0 + ", \"ranges\": " + RANGE_300K_4_ITEMS + "}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("CONFLICT"));

        // documents-only replace against real stage and FILE_TYPE rows
        MvcResult afterDocs = mockMvc.perform(put("/api/settings/products/" + id + "/documents")
                .with(authUser(7, LoanType.BUSINESS, "settings.product.edit"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\": " + v1 + ", \"documents\": " + BUSINESS_DOCUMENTS + "}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.documents", hasSize(3)))
            .andReturn();
        long v2 = objectMapper.readTree(afterDocs.getResponse().getContentAsString()).get("version").asLong();
        assertThat(v2).isGreaterThan(v1);
        assertThat(count("SELECT COUNT(*) FROM sn_core.product_document WHERE product_id = " + id)).isEqualTo(3);

        // unknown stage / NOMINEE on business -> 400 INVALID_DOCUMENT, nothing written
        mockMvc.perform(put("/api/settings/products/" + id + "/documents")
                .with(authUser(7, LoanType.BUSINESS, "settings.product.edit"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\": " + v2 + ", \"documents\": ["
                    + "{\"stageCode\":\"NOPE\",\"documentType\":\"PAN\",\"appliesTo\":\"NOMINEE\",\"mandatory\":true}]}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_DOCUMENT"))
            .andExpect(jsonPath("$.errors", hasSize(2)));
        assertThat(count("SELECT COUNT(*) FROM sn_core.product_document WHERE product_id = " + id)).isEqualTo(3);

        // create + ranges + documents = 3 audit rows for this product
        assertThat(count("SELECT COUNT(*) FROM sn_core.audit_log WHERE table_name = 'loan_product' AND row_id = " + id))
            .isEqualTo(3);
    }

    @Test // review 2026-12-09: PER_DAY_SLAB round trip against MySQL, slabs replaced on PUT, negative amount refused
    @WithCurrentUser(id = 7, loanType = LoanType.GROUP, actions = {"settings.product.edit", "settings.view"})
    void perDaySlabPenaltyRoundTrip() throws Exception {
        MvcResult created = mockMvc.perform(post("/api/settings/products")
                .contentType(MediaType.APPLICATION_JSON)
                .content(groupSlabPayload("GL-SLB", 0L, SLABS_3, "0")))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.penalty.ruleType").value("PER_DAY_SLAB"))
            .andExpect(jsonPath("$.penalty.slabs", hasSize(3)))
            .andExpect(jsonPath("$.penalty.slabs[2].toDay").isEmpty())
            .andExpect(jsonPath("$.penalty.slabs[2].flatAmount").value(300.0))
            .andReturn();
        JsonNode node = objectMapper.readTree(created.getResponse().getContentAsString());
        long id = node.get("id").asLong();
        long version = node.get("version").asLong();
        assertThat(count("SELECT COUNT(*) FROM sn_core.penalty_slab s JOIN sn_core.penalty_rule r ON r.id = s.penalty_rule_id "
            + "WHERE r.product_id = " + id)).isEqualTo(3);

        mockMvc.perform(put("/api/settings/products/" + id)
                .contentType(MediaType.APPLICATION_JSON)
                .content(groupSlabPayload("GL-SLB", version, SLABS_2, "0")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.penalty.slabs", hasSize(2)));
        assertThat(count("SELECT COUNT(*) FROM sn_core.penalty_slab s JOIN sn_core.penalty_rule r ON r.id = s.penalty_rule_id "
            + "WHERE r.product_id = " + id)).isEqualTo(2);

        mockMvc.perform(post("/api/settings/products")
                .contentType(MediaType.APPLICATION_JSON)
                .content(groupSlabPayload("GL-NEG", 0L, SLABS_2, "-1")))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_PENALTY"));

        // omitted boolean flags are a 400, not a silent false (review 2026-12-09)
        mockMvc.perform(post("/api/settings/products")
                .contentType(MediaType.APPLICATION_JSON)
                .content(groupSlabPayload("GL-NOACT", 0L, SLABS_2, "0").replace("\"active\": true,", "")))
            .andExpect(status().isBadRequest());
    }

    @Test // review 2026-12-09: deleting a future holiday is the one hard delete (204 + audit); bad year is 400
    @WithCurrentUser(id = 7, loanType = LoanType.BUSINESS, actions = {"settings.calendar.edit", "settings.view"})
    void futureHolidayDeleteSucceedsWithAuditAndYearIsBounded() throws Exception {
        MvcResult added = mockMvc.perform(post("/api/settings/holidays")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"date": "2027-08-15", "name": "Independence Day"}
                    """))
            .andExpect(status().isCreated())
            .andReturn();
        long id = objectMapper.readTree(added.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(get("/api/settings/holidays").param("year", "2027"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$", hasSize(1)))
            .andExpect(jsonPath("$[0].stateName").isEmpty());

        mockMvc.perform(delete("/api/settings/holidays/" + id))
            .andExpect(status().isNoContent());
        assertThat(count("SELECT COUNT(*) FROM sn_core.holiday")).isZero();
        assertThat(count("SELECT COUNT(*) FROM sn_core.audit_log WHERE table_name = 'holiday' AND row_id = " + id
            + " AND after_json IS NULL")).isEqualTo(1);

        mockMvc.perform(get("/api/settings/holidays").param("year", "1000000000"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_YEAR"));
    }

    @ParameterizedTest(name = "{0} {1} needs {3}") // review 2026-12-09: holding every OTHER action is still 403
    @MethodSource("allEndpoints")
    void everyEndpointRequiresItsOwnActionNotJustAnyAction(HttpMethod method, String path, String body, String action)
        throws Exception {
        String[] others = ALL_ACTIONS.stream().filter(a -> !a.equals(action)).toArray(String[]::new);
        MockHttpServletRequestBuilder req = MockMvcRequestBuilders.request(method, path)
            .with(authUser(7, LoanType.BUSINESS, others));
        if (body != null) {
            req.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        mockMvc.perform(req)
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test // T-12 I20
    void foreclosureRebateCapPercentRoundTripsAndRejectsAbove100() throws Exception {
        String valid = productPayloadWithCap("T12-CAP50", "50.00");
        MvcResult created = mockMvc.perform(post("/api/settings/products")
                .with(authUser(1, LoanType.BUSINESS, "settings.product.edit"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(valid))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.foreclosureRebateCapPercent").value(50.0))
            .andReturn();
        long id = objectMapper.readTree(created.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(get("/api/settings/products/{id}", id)
                .with(authUser(1, LoanType.BUSINESS, "settings.view")))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.foreclosureRebateCapPercent").value(50.0));

        mockMvc.perform(post("/api/settings/products")
                .with(authUser(1, LoanType.BUSINESS, "settings.product.edit"))
                .contentType(MediaType.APPLICATION_JSON)
                .content(productPayloadWithCap("T12-CAP101", "101")))
            .andExpect(status().isBadRequest());
    }

    private static String productPayloadWithCap(String code, String cap) {
        return """
            {
              "code": "%s",
              "name": "Cap Test Product",
              "interestRate": 1.5,
              "rateBasis": "MONTHLY",
              "interestMethod": "FLAT",
              "allowedFrequencies": ["DAILY"],
              "minAmount": 1,
              "maxAmount": 200000,
              "processingFeePercent": 5.0,
              "graceDays": 0,
              "overdueAfterDays": 1,
              "npaAfterDays": 90,
              "backdateLimitDays": 0,
              "foreclosureRebateCapPercent": %s,
              "maxActiveLoansPerPerson": 1,
              "skipSundays": false,
              "skipHolidays": false,
              "allowRateOverride": true,
              "effectiveFrom": "2026-04-01",
              "isDefault": false,
              "active": true,
              "penalty": {
                "ruleType": "MONTHLY_FLAT",
                "amount": 500,
                "graceDays": 0,
                "stopAtEndDate": false,
                "slabs": []
              },
              "ranges": [
                {"minAmount": 1, "maxAmount": 200000, "tenuresMonths": [12]}
              ],
              "documents": []
            }
            """.formatted(code, cap);
    }

    private static final List<String> ALL_ACTIONS = List.of(
        "settings.view", "settings.product.edit", "settings.app.edit", "settings.calendar.edit",
        "settings.lookup.edit", "settings.history.view", "product.read", "lookup.read");

    private static final String RANGE_300K_5_ITEMS = """
        [
          {"minAmount": 1, "maxAmount": 100000, "tenuresMonths": [12]},
          {"minAmount": 100001, "maxAmount": 150000, "tenuresMonths": [12, 15]},
          {"minAmount": 150001, "maxAmount": 200000, "tenuresMonths": [12, 15, 18]},
          {"minAmount": 200001, "maxAmount": 250000, "tenuresMonths": [12, 15, 18, 21]},
          {"minAmount": 250001, "maxAmount": 300000, "tenuresMonths": [12, 15, 18, 21, 24]}
        ]
        """;

    private static final String BUSINESS_DOCUMENTS = """
        [
          {"stageCode": "APPLY", "documentType": "PHOTO", "appliesTo": "APPLICANT", "mandatory": true},
          {"stageCode": "APPLY", "documentType": "AADHAAR", "appliesTo": "GUARANTOR", "mandatory": true},
          {"stageCode": "SHOP_VERIFICATION", "documentType": "SHOP_FRONT", "appliesTo": "SHOP", "mandatory": false}
        ]
        """;

    private static final String SLABS_3 = """
        [
          {"fromDay": 1, "toDay": 7, "amountPerDay": 5, "flatAmount": null},
          {"fromDay": 8, "toDay": 30, "amountPerDay": 10, "flatAmount": null},
          {"fromDay": 31, "toDay": null, "amountPerDay": null, "flatAmount": 300}
        ]
        """;

    private static final String SLABS_2 = """
        [
          {"fromDay": 1, "toDay": 15, "amountPerDay": 7, "flatAmount": null},
          {"fromDay": 16, "toDay": null, "amountPerDay": null, "flatAmount": 250}
        ]
        """;

    private static String groupSlabPayload(String code, long version, String slabsJson, String amount) {
        return """
            {
              "code": "%s",
              "name": "Group slab test",
              "interestRate": 1.5,
              "rateBasis": "MONTHLY",
              "interestMethod": "FLAT",
              "allowedFrequencies": ["DAILY", "WEEKLY"],
              "minAmount": 1,
              "maxAmount": 200000,
              "processingFeePercent": 3.0,
              "graceDays": 0,
              "overdueAfterDays": 1,
              "npaAfterDays": 90,
              "backdateLimitDays": 0,
              "maxActiveLoansPerPerson": 1,
              "skipSundays": false,
              "skipHolidays": false,
              "allowRateOverride": true,
              "effectiveFrom": "2026-04-01",
              "isDefault": false,
              "active": true,
              "version": %d,
              "penalty": {
                "ruleType": "PER_DAY_SLAB",
                "amount": %s,
                "graceDays": 0,
                "stopAtEndDate": false,
                "slabs": %s
              },
              "ranges": [
                {"minAmount": 1, "maxAmount": 200000, "tenuresMonths": [12]}
              ],
              "documents": [
                {"stageCode": "APPLY", "documentType": "AADHAAR", "appliesTo": "NOMINEE", "mandatory": true}
              ]
            }
            """.formatted(code, version, amount, slabsJson);
    }

    private int count(String sql) {
        Integer n = jdbcTemplate.queryForObject(sql, Integer.class);
        return n == null ? 0 : n;
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor authUser(
        long id,
        LoanType loanType,
        String... actions
    ) {
        CurrentUser principal = new CurrentUser(id, "asha.patel", "Asha Patel", loanType, Set.of(1L), Set.of(actions));
        List<SimpleGrantedAuthority> authorities = java.util.Arrays.stream(actions)
            .map(SimpleGrantedAuthority::new)
            .toList();
        return SecurityMockMvcRequestPostProcessors.authentication(
            new UsernamePasswordAuthenticationToken(principal, null, authorities));
    }

    private static final String RANGE_200K_3_ITEMS = """
        [
          {"minAmount": 1, "maxAmount": 100000, "tenuresMonths": [12]},
          {"minAmount": 100001, "maxAmount": 150000, "tenuresMonths": [12, 15]},
          {"minAmount": 150001, "maxAmount": 200000, "tenuresMonths": [12, 15, 18]}
        ]
        """;

    private static final String RANGE_300K_4_ITEMS = """
        [
          {"minAmount": 1, "maxAmount": 100000, "tenuresMonths": [12]},
          {"minAmount": 100001, "maxAmount": 150000, "tenuresMonths": [12, 15]},
          {"minAmount": 150001, "maxAmount": 200000, "tenuresMonths": [12, 15, 18]},
          {"minAmount": 200001, "maxAmount": 300000, "tenuresMonths": [12, 15, 18, 21]}
        ]
        """;

    private static String productPayload(
        String code,
        String name,
        String rate,
        String maxAmount,
        boolean isDefault,
        boolean active,
        long version,
        String rangesArrayJson
    ) {
        String rangesJson = rangesArrayJson != null
            ? "\"ranges\": " + rangesArrayJson + ","
            : "";
        return """
            {
              "code": "%s",
              "name": "%s",
              "interestRate": %s,
              "rateBasis": "MONTHLY",
              "interestMethod": "FLAT",
              "allowedFrequencies": ["DAILY"],
              "minAmount": 1,
              "maxAmount": %s,
              "processingFeePercent": 5.0,
              "graceDays": 0,
              "overdueAfterDays": 1,
              "npaAfterDays": 90,
              "backdateLimitDays": 0,
              "maxActiveLoansPerPerson": 1,
              "skipSundays": false,
              "skipHolidays": false,
              "allowRateOverride": true,
              "effectiveFrom": "2026-04-01",
              "isDefault": %s,
              "active": %s,
              "version": %d,
              %s
              "penalty": {
                "ruleType": "MONTHLY_FLAT",
                "amount": 500,
                "graceDays": 0,
                "stopAtEndDate": false,
                "slabs": []
              },
              "documents": []
            }
            """.formatted(code, name, rate, maxAmount, isDefault, active, version, rangesJson);
    }

    private static String productPayloadWithDate(
        String code,
        String name,
        String effectiveFrom,
        boolean isDefault,
        boolean active
    ) {
        return """
            {
              "code": "%s",
              "name": "%s",
              "interestRate": 1.5,
              "rateBasis": "MONTHLY",
              "interestMethod": "FLAT",
              "allowedFrequencies": ["DAILY"],
              "minAmount": 1,
              "maxAmount": 200000,
              "processingFeePercent": 5.0,
              "graceDays": 0,
              "overdueAfterDays": 1,
              "npaAfterDays": 90,
              "backdateLimitDays": 0,
              "maxActiveLoansPerPerson": 1,
              "skipSundays": false,
              "skipHolidays": false,
              "allowRateOverride": true,
              "effectiveFrom": "%s",
              "isDefault": %s,
              "active": %s,
              "penalty": {
                "ruleType": "MONTHLY_FLAT",
                "amount": 500,
                "graceDays": 0,
                "stopAtEndDate": false,
                "slabs": []
              },
              "ranges": [
                {"minAmount": 1, "maxAmount": 200000, "tenuresMonths": [12]}
              ],
              "documents": []
            }
            """.formatted(code, name, effectiveFrom, isDefault, active);
    }
}
