package com.shreenidhi.microfin.ledger.schedule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.AccessAuthentications;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.PermissionKind;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.identity.domain.Permission;
import com.shreenidhi.microfin.core.identity.domain.PermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.Role;
import com.shreenidhi.microfin.core.identity.domain.RolePermission;
import com.shreenidhi.microfin.core.identity.domain.RolePermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.RoleRepository;
import com.shreenidhi.microfin.core.products.api.InterestMethod;
import com.shreenidhi.microfin.core.products.api.PenaltyRuleType;
import com.shreenidhi.microfin.core.products.api.RateBasis;
import com.shreenidhi.microfin.core.products.api.RepaymentFrequency;
import com.shreenidhi.microfin.core.products.domain.LoanProduct;
import com.shreenidhi.microfin.core.products.domain.LoanProductRange;
import com.shreenidhi.microfin.core.products.domain.LoanProductRepository;
import com.shreenidhi.microfin.core.products.domain.PenaltyRule;
import com.shreenidhi.microfin.core.settings.CalendarService;
import com.shreenidhi.microfin.core.settings.api.CreateHolidayRequest;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Integration tests I1–I9 and I13 for {@code POST /api/loans/quote} and V11 permission seeds. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, QuoteControllerIntegrationTest.FixedClockConfig.class})
@ActiveProfiles("test")
class QuoteControllerIntegrationTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock fixedQuoteClock() {
            return Clock.fixed(Instant.parse("2026-01-15T04:30:00Z"), AppTime.IST);
        }
    }

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired MySQLContainer mysqlContainer;
    @Autowired LoanProductRepository loanProductRepository;
    @Autowired PermissionRepository permissionRepository;
    @Autowired RoleRepository roleRepository;
    @Autowired RolePermissionRepository rolePermissionRepository;
    @Autowired CalendarService calendarService;

    private Long standardBusinessProductId;
    private Long standardGroupProductId;

    @BeforeEach
    void setUpAndClean() {
        cleanTestFixtures();
        JobActor.set(SystemUser.ID);
        standardBusinessProductId = loanProductRepository
            .findByLoanTypeAndActiveTrueOrderByNameAsc(LoanType.BUSINESS).stream()
            .filter(p -> "BL-STD".equals(p.getCode()))
            .findFirst()
            .orElseThrow()
            .getId();
        standardGroupProductId = loanProductRepository
            .findByLoanTypeAndActiveTrueOrderByNameAsc(LoanType.GROUP).stream()
            .filter(p -> "GL-STD".equals(p.getCode()))
            .findFirst()
            .orElseThrow()
            .getId();
    }

    @AfterEach
    void tearDown() {
        JobActor.clear();
        SecurityContextHolder.clearContext();
        cleanTestFixtures();
    }

    private void cleanTestFixtures() {
        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        jdbc.update("DELETE ps FROM sn_core.penalty_slab ps JOIN sn_core.penalty_rule pr ON ps.penalty_rule_id = pr.id JOIN sn_core.loan_product p ON pr.product_id = p.id WHERE p.code LIKE 'T09-%'");
        jdbc.update("DELETE pr FROM sn_core.penalty_rule pr JOIN sn_core.loan_product p ON pr.product_id = p.id WHERE p.code LIKE 'T09-%'");
        jdbc.update("DELETE lpr FROM sn_core.loan_product_range lpr JOIN sn_core.loan_product p ON lpr.product_id = p.id WHERE p.code LIKE 'T09-%'");
        jdbc.update("DELETE pd FROM sn_core.product_document pd JOIN sn_core.loan_product p ON pd.product_id = p.id WHERE p.code LIKE 'T09-%'");
        jdbc.update("DELETE FROM sn_core.loan_product WHERE code LIKE 'T09-%'");
        jdbc.update("DELETE FROM sn_core.audit_log WHERE table_name = 'holiday' AND row_id IN (SELECT id FROM sn_core.holiday WHERE name LIKE 'T09 %')");
        jdbc.update("DELETE FROM sn_core.holiday WHERE name LIKE 'T09 %'");
    }

    @Test // I1
    void quoteDefaultBusinessProductOmitsRowsAndComputesU6Totals() throws Exception {
        String body = """
            {"productId": %d, "amount": 100000, "tenureMonths": 12}
            """.formatted(standardBusinessProductId);

        mockMvc.perform(post("/api/loans/quote")
                .with(authentication(auth(LoanType.BUSINESS, LoanPermissions.LOAN_QUOTE)))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.productCode").value("BL-STD"))
            .andExpect(jsonPath("$.disbursedOn").value("2026-01-15"))
            .andExpect(jsonPath("$.startDate").value("2026-01-16"))
            .andExpect(jsonPath("$.endDate").value("2027-01-15"))
            .andExpect(jsonPath("$.totalInterest").value(18000.0))
            .andExpect(jsonPath("$.totalReceivable").value(118000.0))
            .andExpect(jsonPath("$.instalmentCount").value(365))
            .andExpect(jsonPath("$.instalmentAmount").value(323.29))
            .andExpect(jsonPath("$.lastInstalmentAmount").value(322.44))
            .andExpect(jsonPath("$.rateSource").value("PRODUCT"))
            .andExpect(jsonPath("$.rows").doesNotExist());
    }

    @Test // I2
    void quoteWithIncludeRowsReturnsAll365Rows() throws Exception {
        String body = """
            {"productId": %d, "amount": 100000, "tenureMonths": 12, "includeRows": true}
            """.formatted(standardBusinessProductId);

        MvcResult res = mockMvc.perform(post("/api/loans/quote")
                .with(authentication(auth(LoanType.BUSINESS, LoanPermissions.LOAN_QUOTE)))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isOk())
            .andReturn();

        JsonNode json = objectMapper.readTree(res.getResponse().getContentAsString());
        assertThat(json.get("rows")).hasSize(365);
        assertThat(json.get("rows").get(0).get("seqNo").asInt()).isEqualTo(1);
        assertThat(json.get("rows").get(364).get("seqNo").asInt()).isEqualTo(365);
        assertThat(json.get("rows").get(364).get("amountDue").decimalValue())
            .isEqualByComparingTo("322.44");
    }

    @Test // I3
    void quoteWithoutPermissionReturns403() throws Exception {
        String body = """
            {"productId": %d, "amount": 100000, "tenureMonths": 12}
            """.formatted(standardBusinessProductId);

        mockMvc.perform(post("/api/loans/quote")
                .with(authentication(auth(LoanType.BUSINESS, "home.view")))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test // I4, I5
    void quoteEnforcesRateOverridePermission() throws Exception {
        String body = """
            {"productId": %d, "amount": 100000, "tenureMonths": 12, "interestRate": 2}
            """.formatted(standardBusinessProductId);

        mockMvc.perform(post("/api/loans/quote")
                .with(authentication(auth(LoanType.BUSINESS, LoanPermissions.LOAN_QUOTE)))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.rateSource").value("PRODUCT"))
            .andExpect(jsonPath("$.interestRate").value(1.5))
            .andExpect(jsonPath("$.totalInterest").value(18000.0));

        mockMvc.perform(post("/api/loans/quote")
                .with(authentication(auth(LoanType.BUSINESS, LoanPermissions.LOAN_QUOTE, LoanPermissions.LOAN_RATE_OVERRIDE)))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.rateSource").value("OVERRIDE"))
            .andExpect(jsonPath("$.interestRate").value(2.0))
            .andExpect(jsonPath("$.totalInterest").value(24000.0));
    }

    @Test // I6, I7
    void quoteRejectsWrongWorkspaceInactiveProductAndDisallowedTenure() throws Exception {
        LoanProduct inactive = buildSyntheticProduct("T09-INACT", LoanType.BUSINESS, false, false);
        inactive = loanProductRepository.saveAndFlush(inactive);

        String crossWorkspace = """
            {"productId": %d, "amount": 100000, "tenureMonths": 12}
            """.formatted(standardGroupProductId);
        mockMvc.perform(post("/api/loans/quote")
                .with(authentication(auth(LoanType.BUSINESS, LoanPermissions.LOAN_QUOTE)))
                .contentType(MediaType.APPLICATION_JSON)
                .content(crossWorkspace))
            .andExpect(status().isNotFound());

        String inactiveBody = """
            {"productId": %d, "amount": 100000, "tenureMonths": 12}
            """.formatted(inactive.getId());
        mockMvc.perform(post("/api/loans/quote")
                .with(authentication(auth(LoanType.BUSINESS, LoanPermissions.LOAN_QUOTE)))
                .contentType(MediaType.APPLICATION_JSON)
                .content(inactiveBody))
            .andExpect(status().isNotFound());

        String badTenure = """
            {"productId": %d, "amount": 100000, "tenureMonths": 7}
            """.formatted(standardBusinessProductId);
        mockMvc.perform(post("/api/loans/quote")
                .with(authentication(auth(LoanType.BUSINESS, LoanPermissions.LOAN_QUOTE)))
                .contentType(MediaType.APPLICATION_JSON)
                .content(badTenure))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("TENURE_NOT_ALLOWED"));
    }

    @Test // I8
    void quoteGroupWeeklyIncludes52Rows() throws Exception {
        String body = """
            {
              "productId": %d,
              "amount": 30000,
              "tenureMonths": 12,
              "frequency": "WEEKLY",
              "disbursedOn": "2026-01-12",
              "firstDueDate": "2026-01-14",
              "includeRows": true
            }
            """.formatted(standardGroupProductId);

        MvcResult res = mockMvc.perform(post("/api/loans/quote")
                .with(authentication(auth(LoanType.GROUP, LoanPermissions.LOAN_QUOTE)))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.instalmentCount").value(52))
            .andExpect(jsonPath("$.firstDueDate").value("2026-01-14"))
            .andExpect(jsonPath("$.lastDueDate").value("2027-01-06"))
            .andReturn();

        JsonNode json = objectMapper.readTree(res.getResponse().getContentAsString());
        assertThat(json.get("rows")).hasSize(52);
    }

    @Test // I9
    void v11SeedsPermissionsAndGrantsBothToAdmin() {
        Permission quotePerm = permissionRepository.findByCode(LoanPermissions.LOAN_QUOTE).orElseThrow();
        Permission overridePerm = permissionRepository.findByCode(LoanPermissions.LOAN_RATE_OVERRIDE).orElseThrow();

        assertThat(quotePerm.getKind()).isEqualTo(PermissionKind.SCREEN);
        assertThat(quotePerm.getLoanType()).isEqualTo(RoleLoanType.BOTH);
        assertThat(quotePerm.getSortOrder()).isEqualTo(300);
        assertThat(quotePerm.isScopeApplies()).isFalse();

        assertThat(overridePerm.getKind()).isEqualTo(PermissionKind.API);
        assertThat(overridePerm.getLoanType()).isEqualTo(RoleLoanType.BOTH);
        assertThat(overridePerm.getSortOrder()).isEqualTo(301);
        assertThat(overridePerm.isScopeApplies()).isFalse();

        Role admin = roleRepository.findByCode("ADMIN").orElseThrow();
        List<RolePermission> grants = rolePermissionRepository.findByRoleId(admin.getId());
        assertThat(grants)
            .filteredOn(rp -> rp.getPermissionId().equals(quotePerm.getId())
                || rp.getPermissionId().equals(overridePerm.getId()))
            .hasSize(2)
            .allSatisfy(rp -> assertThat(rp.getScope()).isEqualTo(DataScope.ALL));
    }

    @Test // I13
    void quoteWithSkipHolidaysSkipsAddedNationalHoliday() throws Exception {
        LoanProduct holidayProduct = loanProductRepository.saveAndFlush(
            buildSyntheticProduct("T09-HOL", LoanType.BUSINESS, true, true));

        SecurityContextHolder.getContext().setAuthentication(
            auth(LoanType.BUSINESS, "settings.calendar.edit", LoanPermissions.LOAN_QUOTE));
        calendarService.addHoliday(new CreateHolidayRequest(
            LocalDate.of(2026, 1, 26), "T09 Republic Day", null));

        String body = """
            {"productId": %d, "amount": 100000, "tenureMonths": 12}
            """.formatted(holidayProduct.getId());

        mockMvc.perform(post("/api/loans/quote")
                .with(authentication(auth(LoanType.BUSINESS, LoanPermissions.LOAN_QUOTE)))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.instalmentCount").value(364));
    }

    private static Authentication auth(LoanType loanType, String... codes) {
        Map<String, DataScope> grants = new java.util.LinkedHashMap<>();
        for (String code : codes) {
            grants.put(code, DataScope.ALL);
        }
        return AccessAuthentications.from(
            new AccessClaims(99L, loanType, Set.of(1L), grants),
            "t09user",
            "T09 User"
        );
    }

    private static LoanProduct buildSyntheticProduct(
        String code,
        LoanType loanType,
        boolean skipHolidays,
        boolean active
    ) {
        LoanProduct product = new LoanProduct();
        product.setLoanType(loanType);
        product.setCode(code);
        product.setName("Synthetic " + code);
        product.setInterestRate(new BigDecimal("1.5000"));
        product.setRateBasis(RateBasis.MONTHLY);
        product.setInterestMethod(InterestMethod.FLAT);
        product.setAllowedFrequencies(Set.of(RepaymentFrequency.DAILY));
        product.setMinAmount(new BigDecimal("1.00"));
        product.setMaxAmount(new BigDecimal("300000.00"));
        product.setProcessingFeePercent(new BigDecimal("3.0000"));
        product.setGraceDays(0);
        product.setOverdueAfterDays(1);
        product.setNpaAfterDays(90);
        product.setBackdateLimitDays(0);
        product.setMaxActiveLoansPerPerson(1);
        product.setSkipSundays(false);
        product.setSkipHolidays(skipHolidays);
        product.setAllowRateOverride(true);
        product.setEffectiveFrom(LocalDate.of(2026, 1, 1));
        product.setDefault(false);
        product.setActive(active);

        LoanProductRange range = new LoanProductRange();
        range.setProduct(product);
        range.setMinAmount(new BigDecimal("1.00"));
        range.setMaxAmount(new BigDecimal("300000.00"));
        range.setTenuresMonths(List.of(12, 18));
        range.setSortOrder(1);
        product.setRanges(List.of(range));

        PenaltyRule penalty = new PenaltyRule();
        penalty.setProduct(product);
        penalty.setRuleType(PenaltyRuleType.NONE);
        penalty.setGraceDays(0);
        penalty.setStopAtEndDate(false);
        product.setPenaltyRule(penalty);
        return product;
    }
}
