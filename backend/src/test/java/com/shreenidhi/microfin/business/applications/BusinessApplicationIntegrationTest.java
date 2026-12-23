package com.shreenidhi.microfin.business.applications;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.business.applications.domain.BusinessApplicationRepository;
import com.shreenidhi.microfin.business.customers.CustomerPermissions;
import com.shreenidhi.microfin.business.customers.domain.Customer;
import com.shreenidhi.microfin.business.customers.domain.CustomerRepository;
import com.shreenidhi.microfin.business.customers.domain.CustomerStatus;
import com.shreenidhi.microfin.business.customers.domain.Gender;
import com.shreenidhi.microfin.business.customers.domain.MaritalStatus;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserLogin;
import com.shreenidhi.microfin.core.identity.domain.UserLoginRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import com.shreenidhi.microfin.core.masters.domain.Branch;
import com.shreenidhi.microfin.core.masters.domain.BranchRepository;
import com.shreenidhi.microfin.core.masters.domain.Region;
import com.shreenidhi.microfin.core.masters.domain.RegionRepository;
import com.shreenidhi.microfin.core.masters.domain.State;
import com.shreenidhi.microfin.core.masters.domain.StateRepository;
import com.shreenidhi.microfin.core.pipeline.PipelinePermissions;
import com.shreenidhi.microfin.core.products.api.InterestMethod;
import com.shreenidhi.microfin.core.products.api.RateBasis;
import com.shreenidhi.microfin.core.products.api.RepaymentFrequency;
import com.shreenidhi.microfin.core.products.domain.LoanProduct;
import com.shreenidhi.microfin.core.products.domain.LoanProductRange;
import com.shreenidhi.microfin.core.products.domain.LoanProductRepository;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import com.shreenidhi.microfin.ledger.schedule.LoanPermissions;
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
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.mysql.MySQLContainer;

/**
 * Integration tests for T-34 business loan applications, guarantors, scope, profile integration,
 * and stage engine integration (spec §11 I1–I7, I9, I11, I15–I18).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, BusinessApplicationIntegrationTest.FixedClockConfig.class})
@ActiveProfiles("test")
class BusinessApplicationIntegrationTest {

    @TestConfiguration
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock fixedT34Clock() {
            return Clock.fixed(Instant.parse("2026-12-22T06:00:00Z"), AppTime.IST);
        }
    }

    private static final java.util.concurrent.atomic.AtomicLong CUST_SEQ = new java.util.concurrent.atomic.AtomicLong(1);
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 22);
    private static final String CUST_AADHAAR = "999988887779";
    private static final String G1_AADHAAR = "999988887780";
    private static final String G2_AADHAAR = "222233334444";
    private static final String G3_AADHAAR = "333344445555";

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired MySQLContainer mysqlContainer;
    @Autowired JdbcTemplate appJdbc;
    @Autowired StateRepository stateRepository;
    @Autowired RegionRepository regionRepository;
    @Autowired BranchRepository branchRepository;
    @Autowired UserLoginRepository userLoginRepository;
    @Autowired UserRepository userRepository;
    @Autowired CustomerRepository customerRepository;
    @Autowired BusinessApplicationRepository applicationRepository;
    @Autowired LoanProductRepository loanProductRepository;
    @Autowired BusinessLoanAccountRepository loanAccountRepository;

    private State state;
    private Branch branch1;
    private Branch branch2;
    private Branch groupOnlyBranch;
    private Branch inactiveBranch;
    private User staff1;
    private User staff2;
    private Long blStdId;
    private Long glStdId;

    @BeforeEach
    void setUp() {
        cleanAll();
        JobActor.set(SystemUser.ID);

        state = new State();
        state.setCode("KA");
        state.setName("Karnataka");
        state.setActive(true);
        state = stateRepository.saveAndFlush(state);

        Region region = new Region();
        region.setStateId(state.getId());
        region.setCode("BLR");
        region.setName("Bengaluru");
        region.setActive(true);
        region = regionRepository.saveAndFlush(region);

        branch1 = createBranch(region.getId(), "B01", "Branch One", RoleLoanType.BUSINESS, true);
        branch2 = createBranch(region.getId(), "B02", "Branch Two", RoleLoanType.BOTH, true);
        groupOnlyBranch = createBranch(region.getId(), "G01", "Group Only", RoleLoanType.GROUP, true);
        inactiveBranch = createBranch(region.getId(), "B99", "Inactive", RoleLoanType.BUSINESS, false);

        staff1 = createUser("staff.one", "Staff", "One");
        staff2 = createUser("staff.two", "Staff", "Two");

        blStdId = loanProductRepository.findByLoanTypeAndActiveTrueOrderByNameAsc(LoanType.BUSINESS).stream()
            .filter(p -> "BL-STD".equals(p.getCode()))
            .findFirst().orElseThrow().getId();
        glStdId = loanProductRepository.findByLoanTypeAndActiveTrueOrderByNameAsc(LoanType.GROUP).stream()
            .filter(p -> "GL-STD".equals(p.getCode()))
            .findFirst().orElseThrow().getId();
    }

    @AfterEach
    void tearDown() {
        JobActor.clear();
        cleanAll();
    }

    @Test // I1
    void flywayV24SeedsPermissionAndTables() {
        Integer permCount = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.permission WHERE code = 'pipeline.application.view'", Integer.class);
        assertThat(permCount).isEqualTo(1);
        Integer adminGrant = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.role_permission rp JOIN sn_core.roles r ON r.id = rp.role_id "
                + "JOIN sn_core.permission p ON p.id = rp.permission_id "
                + "WHERE r.code = 'ADMIN' AND p.code = 'pipeline.application.view' AND rp.scope = 'ALL'",
            Integer.class);
        assertThat(adminGrant).isEqualTo(1);
    }

    @Test // I2, I4, I17
    void createValidApplicationStartsAtDocumentsThenReapplyAfterReject() throws Exception {
        Customer cust = createCustomer(branch1.getId(), CUST_AADHAAR, "9876543210", "ABCDE1234F", CustomerStatus.ACTIVE);
        Authentication applyAuth = auth(staff1.getId(), Set.of(branch1.getId()), Map.of(
            PipelinePermissions.PIPELINE_APPLY_ACT, DataScope.BRANCH,
            PipelinePermissions.PIPELINE_APPLICATION_VIEW, DataScope.BRANCH,
            PipelinePermissions.PIPELINE_DOCUMENTS_ACT, DataScope.BRANCH,
            PipelinePermissions.PIPELINE_HISTORY_VIEW, DataScope.BRANCH
        ));

        String payload = createPayload(cust.getId(), branch1.getId(), blStdId, null, null,
            List.of(guarantorJson("Guarantor One", "9876543211", G1_AADHAAR, null)));

        MvcResult created = mockMvc.perform(post("/api/business/applications")
                .with(authentication(applyAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(payload))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.applicationNumber").value("B01/26-27/00001"))
            .andExpect(jsonPath("$.currentStage").value("DOCUMENTS"))
            .andExpect(jsonPath("$.stageStatus").value("PENDING"))
            .andExpect(jsonPath("$.status").value("IN_PROGRESS"))
            .andExpect(jsonPath("$.repaymentFrequency").value("DAILY"))
            .andExpect(jsonPath("$.guarantors.length()").value(1))
            .andReturn();

        long appId = objectMapper.readTree(created.getResponse().getContentAsString()).get("id").asLong();

        // I4: second open application -> 409 APPLICATION_IN_PROGRESS
        mockMvc.perform(post("/api/business/applications")
                .with(authentication(applyAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(payload))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("APPLICATION_IN_PROGRESS"));

        // Verify stage_event seq 1 START and audit_log INSERT
        Integer startEvents = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.stage_event WHERE loan_type = 'BUSINESS' AND application_id = ? AND seq = 1 AND kind = 'START'",
            Integer.class, appId);
        assertThat(startEvents).isEqualTo(1);
        Integer auditInserts = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.audit_log WHERE schema_name = 'sn_business' AND table_name = 'loan_application' AND row_id = ? AND action = 'INSERT'",
            Integer.class, appId);
        assertThat(auditInserts).isEqualTo(1);

        // I17 (T-52 I18a): pipeline history + generic reject refused at DOCUMENTS, then stage reject via documents/verify
        mockMvc.perform(get("/api/pipeline/applications/{id}/history", appId)
                .param("loanType", "BUSINESS")
                .with(authentication(applyAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1));

        mockMvc.perform(post("/api/pipeline/applications/{id}/reject", appId)
                .param("loanType", "BUSINESS")
                .with(authentication(applyAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"DOCUMENTS","reason":"Incomplete shop"}
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("USE_STAGE_ENDPOINT"));

        long docVersion = applicationRepository.findById(appId).orElseThrow().getVersion();
        mockMvc.perform(post("/api/business/applications/{id}/documents/verify", appId)
                .with(authentication(applyAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"DOCUMENTS","version":%d,"result":"REJECTED","remarks":"Incomplete shop","checks":[]}
                    """.formatted(docVersion)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.stageStatus").value("FAILED"))
            .andExpect(jsonPath("$.status").value("REJECTED"));

        // I4: re-apply after REJECTED -> 201
        mockMvc.perform(post("/api/business/applications")
                .with(authentication(applyAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(payload))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.applicationNumber").value("B01/26-27/00002"));
    }

    @Test // I3, I4 (max active loans), I5, I6
    void createRefusesIneligibleCustomerBranchProductAndMaxLoans() throws Exception {
        Authentication applyAuth = auth(staff1.getId(), Set.of(branch1.getId()), Map.of(
            PipelinePermissions.PIPELINE_APPLY_ACT, DataScope.BRANCH,
            PipelinePermissions.PIPELINE_APPLICATION_VIEW, DataScope.BRANCH
        ));

        // Missing customer -> 404
        mockMvc.perform(post("/api/business/applications")
                .with(authentication(applyAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(createPayload(999999L, branch1.getId(), blStdId, null, null,
                    List.of(guarantorJson("G1", "9876543211", G1_AADHAAR, null)))))
            .andExpect(status().isNotFound());

        // INACTIVE customer -> 400 CUSTOMER_NOT_ACTIVE
        Customer inactive = createCustomer(branch1.getId(), "444455556662", "9876543201", null, CustomerStatus.INACTIVE);
        mockMvc.perform(post("/api/business/applications")
                .with(authentication(applyAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(createPayload(inactive.getId(), branch1.getId(), blStdId, null, null,
                    List.of(guarantorJson("G1", "9876543211", G1_AADHAAR, null)))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("CUSTOMER_NOT_ACTIVE"));

        // BLACKLISTED customer -> 400 CUSTOMER_NOT_ACTIVE
        Customer blacklisted = createCustomer(branch1.getId(), "555566667777", "9876543202", null, CustomerStatus.BLACKLISTED);
        mockMvc.perform(post("/api/business/applications")
                .with(authentication(applyAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(createPayload(blacklisted.getId(), branch1.getId(), blStdId, null, null,
                    List.of(guarantorJson("G1", "9876543211", G1_AADHAAR, null)))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("CUSTOMER_NOT_ACTIVE"));

        // needs_review = 1 -> 400 CUSTOMER_NEEDS_REVIEW
        Customer needsReview = createCustomer(branch1.getId(), "666677778886", "9876543203", null, CustomerStatus.ACTIVE);
        needsReview.setNeedsReview(true);
        customerRepository.saveAndFlush(needsReview);
        mockMvc.perform(post("/api/business/applications")
                .with(authentication(applyAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(createPayload(needsReview.getId(), branch1.getId(), blStdId, null, null,
                    List.of(guarantorJson("G1", "9876543211", G1_AADHAAR, null)))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("CUSTOMER_NEEDS_REVIEW"));

        // Migrated without phone -> 400 CUSTOMER_KYC_INCOMPLETE
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        migrateJdbc.update(
            "INSERT INTO sn_business.customer (customer_number, name, aadhaar_number, branch_id, status, needs_review, migrated_from, created_at, created_by) "
                + "VALUES ('B01/26-27/99901', 'No Phone', ?, ?, 'ACTIVE', 0, 'LEG-99901', NOW(3), 1)",
            "777788889999", branch1.getId());
        Long noPhoneId = migrateJdbc.queryForObject(
            "SELECT id FROM sn_business.customer WHERE customer_number = 'B01/26-27/99901'", Long.class);
        mockMvc.perform(post("/api/business/applications")
                .with(authentication(applyAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(createPayload(noPhoneId, branch1.getId(), blStdId, null, null,
                    List.of(guarantorJson("G1", "9876543211", G1_AADHAAR, null)))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("CUSTOMER_KYC_INCOMPLETE"));

        // Migrated without Aadhaar -> 400 CUSTOMER_KYC_INCOMPLETE
        migrateJdbc.update(
            "INSERT INTO sn_business.customer (customer_number, name, phone, branch_id, status, needs_review, migrated_from, created_at, created_by) "
                + "VALUES ('B01/26-27/99902', 'No Aadhaar', '9876543299', ?, 'ACTIVE', 0, 'LEG-99902', NOW(3), 1)",
            branch1.getId());
        Long noAadhaarId = migrateJdbc.queryForObject(
            "SELECT id FROM sn_business.customer WHERE customer_number = 'B01/26-27/99902'", Long.class);
        mockMvc.perform(post("/api/business/applications")
                .with(authentication(applyAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(createPayload(noAadhaarId, branch1.getId(), blStdId, null, null,
                    List.of(guarantorJson("G1", "9876543211", G1_AADHAAR, null)))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("CUSTOMER_KYC_INCOMPLETE"));

        // Active customer with 1 ACTIVE loan -> 400 MAX_ACTIVE_LOANS_REACHED
        Customer active = createCustomer(branch1.getId(), CUST_AADHAAR, "9876543210", null, CustomerStatus.ACTIVE);
        long prevAppId = TestBusinessApplications.insert(migrateJdbc, active.getId(), branch1.getId(), blStdId);
        createActiveLoan(prevAppId, active.getId(), "B01/26-27/00099");

        mockMvc.perform(post("/api/business/applications")
                .with(authentication(applyAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(createPayload(active.getId(), branch1.getId(), blStdId, null, null,
                    List.of(guarantorJson("G1", "9876543211", G1_AADHAAR, null)))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("MAX_ACTIVE_LOANS_REACHED"));

        // I5: branch outside scope -> 403; inactive / GROUP-only -> 400 INACTIVE_BRANCH
        mockMvc.perform(post("/api/business/applications")
                .with(authentication(applyAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(createPayload(active.getId(), branch2.getId(), blStdId, null, null,
                    List.of(guarantorJson("G1", "9876543211", G1_AADHAAR, null)))))
            .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/business/applications")
                .with(authentication(applyAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(createPayload(active.getId(), inactiveBranch.getId(), blStdId, null, null,
                    List.of(guarantorJson("G1", "9876543211", G1_AADHAAR, null)))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].code").value("INACTIVE_BRANCH"));

        mockMvc.perform(post("/api/business/applications")
                .with(authentication(applyAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(createPayload(active.getId(), groupOnlyBranch.getId(), blStdId, null, null,
                    List.of(guarantorJson("G1", "9876543211", G1_AADHAAR, null)))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].code").value("INACTIVE_BRANCH"));

        // I6: future effectiveFrom -> 400 PRODUCT_NOT_EFFECTIVE; inactive / GROUP product -> 404
        LoanProduct futureProd = createProduct("BL-FUT", LoanType.BUSINESS, true, true, TODAY.plusDays(1));
        LoanProduct inactiveProd = createProduct("BL-INACT", LoanType.BUSINESS, false, true, TODAY.minusDays(1));

        mockMvc.perform(post("/api/business/applications")
                .with(authentication(applyAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(createPayload(active.getId(), branch1.getId(), futureProd.getId(), null, null,
                    List.of(guarantorJson("G1", "9876543211", G1_AADHAAR, null)))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("PRODUCT_NOT_EFFECTIVE"));

        mockMvc.perform(post("/api/business/applications")
                .with(authentication(applyAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(createPayload(active.getId(), branch1.getId(), inactiveProd.getId(), null, null,
                    List.of(guarantorJson("G1", "9876543211", G1_AADHAAR, null)))))
            .andExpect(status().isNotFound());

        mockMvc.perform(post("/api/business/applications")
                .with(authentication(applyAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(createPayload(active.getId(), branch1.getId(), glStdId, null, null,
                    List.of(guarantorJson("G1", "9876543211", G1_AADHAAR, null)))))
            .andExpect(status().isNotFound());
    }

    @Test // I7, I9, I11, I15, I16
    void rateOverrideGuarantorCapSendBackUpdateScopeAndProfileWorkEndToEnd() throws Exception {
        Customer cust1 = createCustomer(branch1.getId(), CUST_AADHAAR, "9876543210", "ABCDE1234F", CustomerStatus.ACTIVE);
        Customer cust2 = createCustomer(branch1.getId(), "444455556662", "9876543212", null, CustomerStatus.ACTIVE);
        Customer gCustomer = createCustomer(branch1.getId(), G1_AADHAAR, "9876543213", "PQRST5678L", CustomerStatus.ACTIVE);
        Customer blacklistedG = createCustomer(branch1.getId(), G3_AADHAAR, "9876543214", null, CustomerStatus.BLACKLISTED);

        Authentication noOverride = auth(staff1.getId(), Set.of(branch1.getId()), Map.of(
            PipelinePermissions.PIPELINE_APPLY_ACT, DataScope.BRANCH,
            PipelinePermissions.PIPELINE_APPLICATION_VIEW, DataScope.BRANCH
        ));
        Authentication withOverride = auth(staff1.getId(), Set.of(branch1.getId()), Map.of(
            PipelinePermissions.PIPELINE_APPLY_ACT, DataScope.BRANCH,
            PipelinePermissions.PIPELINE_APPLICATION_VIEW, DataScope.BRANCH,
            PipelinePermissions.PIPELINE_DOCUMENTS_ACT, DataScope.BRANCH,
            LoanPermissions.LOAN_RATE_OVERRIDE, DataScope.ALL
        ));

        // I7: rate 2 without permission -> 403 RATE_OVERRIDE_NOT_ALLOWED
        mockMvc.perform(post("/api/business/applications")
                .with(authentication(noOverride))
                .contentType(MediaType.APPLICATION_JSON)
                .content(createPayload(cust1.getId(), branch1.getId(), blStdId, new BigDecimal("2"), "MONTHLY",
                    List.of(guarantorJson("G1", "9876543213", G1_AADHAAR, null)))))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("RATE_OVERRIDE_NOT_ALLOWED"));

        // I7: product flag off -> 400 PRODUCT_RATE_LOCKED
        LoanProduct lockedProd = createProduct("BL-LOCK", LoanType.BUSINESS, true, false, TODAY.minusDays(1));
        mockMvc.perform(post("/api/business/applications")
                .with(authentication(withOverride))
                .contentType(MediaType.APPLICATION_JSON)
                .content(createPayload(cust1.getId(), branch1.getId(), lockedProd.getId(), new BigDecimal("2"), "MONTHLY",
                    List.of(guarantorJson("G1", "9876543213", G1_AADHAAR, null)))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("PRODUCT_RATE_LOCKED"));

        // I7: rate 2 with permission -> 201 rateOverriddenBy set; I9: gCustomer linked
        MvcResult app1Res = mockMvc.perform(post("/api/business/applications")
                .with(authentication(withOverride))
                .contentType(MediaType.APPLICATION_JSON)
                .content(createPayload(cust1.getId(), branch1.getId(), blStdId, new BigDecimal("2"), "MONTHLY",
                    List.of(
                        guarantorJson("G1", "9876543213", G1_AADHAAR, "PQRST5678L"),
                        guarantorJson("G2", "9876543215", G2_AADHAAR, null)))))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.rateOverriddenBy").value(staff1.getId()))
            .andExpect(jsonPath("$.guarantors[0].customerId").value(gCustomer.getId()))
            .andExpect(jsonPath("$.monthlyIncome").value(25000.0))
            .andExpect(jsonPath("$.yearsInBusiness").value(4))
            .andReturn();
        JsonNode app1Json = objectMapper.readTree(app1Res.getResponse().getContentAsString());
        long app1Id = app1Json.get("id").asLong();
        long g1Id = app1Json.get("guarantors").get(0).get("id").asLong();
        long app1Version = app1Json.get("version").asLong();

        // I9: blacklisted guarantor -> 400 GUARANTOR_BLACKLISTED
        mockMvc.perform(post("/api/business/applications")
                .with(authentication(noOverride))
                .contentType(MediaType.APPLICATION_JSON)
                .content(createPayload(cust2.getId(), branch1.getId(), blStdId, null, null,
                    List.of(guarantorJson("Black", "9876543214", blacklistedG.getAadhaarNumber(), null)))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("GUARANTOR_BLACKLISTED"));

        // A file on guarantor 2, which the PUT below replaces
        long g2Id = app1Json.get("guarantors").get(1).get("id").asLong();
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        migrateJdbc.update("INSERT INTO sn_business.application_file (application_id, guarantor_id, applies_to, file_type, "
            + "storage_key, file_name, content_type, size_bytes, original_size_bytes, sha256, uploaded_at, active, created_at, created_by) "
            + "VALUES (?, ?, 'GUARANTOR', 'AADHAAR', 't34/g2-aadhaar', 'g2.pdf', 'application/pdf', 10, 10, ?, NOW(3), 1, NOW(3), 1)",
            app1Id, g2Id, "0".repeat(64));

        // I11: send-back DOCUMENTS -> APPLY, then PUT keeping g1 and replacing g2, keeping overridden rate without override perm
        // T-52 I18a: send-back at DOCUMENTS uses /documents/verify CORRECTION
        mockMvc.perform(post("/api/business/applications/{id}/documents/verify", app1Id)
                .with(authentication(withOverride))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"DOCUMENTS","version":%d,"result":"CORRECTION","remarks":"Fix guarantor 2","checks":[]}
                    """.formatted(app1Version)))
            .andExpect(status().isOk());

        long sentBackVersion = applicationRepository.findById(app1Id).orElseThrow().getVersion();
        String updateBody = """
            {
              "version": %d,
              "productId": %d,
              "requestedAmount": 60000,
              "tenureMonths": 12,
              "interestRate": 2,
              "rateBasis": "MONTHLY",
              "termsAccepted": true,
              "guarantors": [
                %s,
                %s
              ]
            }
            """.formatted(
                sentBackVersion,
                blStdId,
                guarantorJson("G1 Updated", "9876543213", G1_AADHAAR, "PQRST5678L"),
                guarantorJson("G2 Replaced", "9876543216", "666677778888", null));

        // Stale version -> 409
        mockMvc.perform(put("/api/business/applications/{id}", app1Id)
                .with(authentication(noOverride))
                .contentType(MediaType.APPLICATION_JSON)
                .content(updateBody.replace("\"version\": " + sentBackVersion, "\"version\": " + app1Version)))
            .andExpect(status().isConflict());

        // Valid PUT without override perm -> 200, keeps g1 id and overridden rate
        mockMvc.perform(put("/api/business/applications/{id}", app1Id)
                .with(authentication(noOverride))
                .contentType(MediaType.APPLICATION_JSON)
                .content(updateBody))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currentStage").value("DOCUMENTS"))
            .andExpect(jsonPath("$.stageStatus").value("PENDING"))
            .andExpect(jsonPath("$.rateOverriddenBy").value(staff1.getId()))
            .andExpect(jsonPath("$.guarantors[0].id").value(g1Id))
            .andExpect(jsonPath("$.guarantors[0].name").value("G1 Updated"))
            .andExpect(jsonPath("$.guarantors[1].name").value("G2 Replaced"));

        // I11: old guarantor 2 deactivated, its file soft-removed; I17: version increased
        Map<String, Object> oldG2 = appJdbc.queryForMap(
            "SELECT active, deactivated_at, deactivated_by FROM sn_business.guarantor WHERE id = ?", g2Id);
        assertThat(oldG2.get("active")).isEqualTo(Boolean.FALSE);
        assertThat(oldG2.get("deactivated_at")).isNotNull();
        assertThat(((Number) oldG2.get("deactivated_by")).longValue()).isEqualTo(staff1.getId());
        Map<String, Object> g2File = appJdbc.queryForMap(
            "SELECT active, removed_at, remove_reason FROM sn_business.application_file WHERE guarantor_id = ?", g2Id);
        assertThat(g2File.get("active")).isEqualTo(Boolean.FALSE);
        assertThat(g2File.get("removed_at")).isNotNull();
        assertThat(g2File.get("remove_reason")).isEqualTo("Guarantor replaced on resubmit");
        assertThat(applicationRepository.findById(app1Id).orElseThrow().getVersion()).isGreaterThan(sentBackVersion);

        // PUT at DOCUMENTS -> 409
        mockMvc.perform(put("/api/business/applications/{id}", app1Id)
                .with(authentication(noOverride))
                .contentType(MediaType.APPLICATION_JSON)
                .content(updateBody))
            .andExpect(status().isConflict());

        // I15: OWN scope by staff2 -> 403; masking without customer.view_full_id vs unmasked with it
        Authentication ownOther = auth(staff2.getId(), Set.of(branch1.getId()), Map.of(
            PipelinePermissions.PIPELINE_APPLICATION_VIEW, DataScope.OWN
        ));
        mockMvc.perform(get("/api/business/applications/{id}", app1Id)
                .with(authentication(ownOther)))
            .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/business/applications/{id}", app1Id)
                .with(authentication(noOverride)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.guarantors[0].aadhaarNumber").value("•••• •••• 7780"))
            .andExpect(jsonPath("$.guarantors[0].panNumber").value(not("PQRST5678L")));

        // I15: list scope — BRANCH on branch1 sees app1; BRANCH on branch2 and OWN for another user see nothing
        mockMvc.perform(get("/api/business/applications").with(authentication(noOverride)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content.length()").value(1))
            .andExpect(jsonPath("$.content[0].id").value(app1Id));
        Authentication otherBranch = auth(staff1.getId(), Set.of(branch2.getId()), Map.of(
            PipelinePermissions.PIPELINE_APPLICATION_VIEW, DataScope.BRANCH
        ));
        mockMvc.perform(get("/api/business/applications").with(authentication(otherBranch)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content.length()").value(0));
        mockMvc.perform(get("/api/business/applications").with(authentication(ownOther)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content.length()").value(0));

        Authentication fullIdAuth = auth(staff1.getId(), Set.of(branch1.getId()), Map.of(
            PipelinePermissions.PIPELINE_APPLICATION_VIEW, DataScope.BRANCH,
            CustomerPermissions.VIEW_FULL_ID, DataScope.ALL
        ));
        mockMvc.perform(get("/api/business/applications/{id}", app1Id)
                .with(authentication(fullIdAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.guarantors[0].aadhaarNumber").value(G1_AADHAAR))
            .andExpect(jsonPath("$.guarantors[0].panNumber").value("PQRST5678L"));

        // I16: Customer profile applications[] & guarantees[]
        Authentication custViewOnly = auth(staff1.getId(), Set.of(branch1.getId()), Map.of(
            CustomerPermissions.VIEW, DataScope.BRANCH
        ));
        mockMvc.perform(get("/api/business/customers/{id}/profile", cust1.getId())
                .with(authentication(custViewOnly)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.applications.length()").value(0))
            .andExpect(jsonPath("$.guarantees.length()").value(0));

        Authentication custAndAppView = auth(staff1.getId(), Set.of(branch1.getId()), Map.of(
            CustomerPermissions.VIEW, DataScope.BRANCH,
            PipelinePermissions.PIPELINE_APPLICATION_VIEW, DataScope.BRANCH
        ));
        mockMvc.perform(get("/api/business/customers/{id}/profile", cust1.getId())
                .with(authentication(custAndAppView)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.applications.length()").value(1));

        mockMvc.perform(get("/api/business/customers/{id}/profile", gCustomer.getId())
                .with(authentication(custAndAppView)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.guarantees.length()").value(1));

        // Rule 15 re-checks rule 4: sent back again via documents/verify, branch deactivated meanwhile -> 400 INACTIVE_BRANCH
        long currentDocVersion = applicationRepository.findById(app1Id).orElseThrow().getVersion();
        mockMvc.perform(post("/api/business/applications/{id}/documents/verify", app1Id)
                .with(authentication(withOverride))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"DOCUMENTS","version":%d,"result":"CORRECTION","remarks":"Check again","checks":[]}
                    """.formatted(currentDocVersion)))
            .andExpect(status().isOk());
        long againVersion = applicationRepository.findById(app1Id).orElseThrow().getVersion();
        migrateJdbc.update("UPDATE sn_core.branch SET active = 0 WHERE id = ?", branch1.getId());
        mockMvc.perform(put("/api/business/applications/{id}", app1Id)
                .with(authentication(noOverride))
                .contentType(MediaType.APPLICATION_JSON)
                .content(updateBody.replace("\"version\": " + sentBackVersion, "\"version\": " + againVersion)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].code").value("INACTIVE_BRANCH"));
    }

    @Test // I18
    void allApplicationEndpointsEnforce401And403() throws Exception {
        Authentication unprivileged = auth(staff1.getId(), Set.of(branch1.getId()), Map.of("home.view", DataScope.ALL));

        mockMvc.perform(get("/api/business/applications")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/business/applications").with(authentication(unprivileged))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/business/applications/1").with(authentication(unprivileged))).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/business/applications").with(authentication(unprivileged))
            .contentType(MediaType.APPLICATION_JSON).content(createPayload(1L, 1L, 1L, null, null,
                List.of(guarantorJson("G1", "9876543211", G1_AADHAAR, null))))).andExpect(status().isForbidden());
        mockMvc.perform(put("/api/business/applications/1").with(authentication(unprivileged))
            .contentType(MediaType.APPLICATION_JSON).content("""
                {"version":0,"productId":1,"requestedAmount":50000,"tenureMonths":12,"termsAccepted":true,"guarantors":[%s]}
                """.formatted(guarantorJson("G1", "9876543211", G1_AADHAAR, null)))).andExpect(status().isForbidden());
        mockMvc.perform(multipart("/api/business/applications/1/files")
                .file(new org.springframework.mock.web.MockMultipartFile("file", "a.pdf", "application/pdf", new byte[] {1}))
                .param("appliesTo", "SHOP").param("fileType", "SHOP_FRONT")
                .with(authentication(unprivileged)))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/business/applications/1/files/1/link").with(authentication(unprivileged)))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/business/applications/1/files/1/remove").with(authentication(unprivileged))
            .contentType(MediaType.APPLICATION_JSON).content("""
                {"reason":"test reason"}
                """)).andExpect(status().isForbidden());
    }

    @Test // I9 (sequential cap), rule 11 SELF_GUARANTOR
    void guarantorCapCountsOpenAndActiveDisbursedButNotRejectedAndSelfGuaranteeIsRefused() throws Exception {
        Authentication applyAuth = auth(staff1.getId(), Set.of(branch1.getId()), Map.of(
            PipelinePermissions.PIPELINE_APPLY_ACT, DataScope.BRANCH,
            PipelinePermissions.PIPELINE_APPLICATION_VIEW, DataScope.BRANCH
        ));
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        String g = G2_AADHAAR;

        // Guarantor g is on: A (IN_PROGRESS), B (DISBURSED, loan ACTIVE), C (REJECTED)
        Customer a = createCustomer(branch1.getId(), "500000000011", "9876500011", null, CustomerStatus.ACTIVE);
        Customer b = createCustomer(branch1.getId(), "500000000022", "9876500022", null, CustomerStatus.ACTIVE);
        Customer c = createCustomer(branch1.getId(), "500000000033", "9876500033", null, CustomerStatus.ACTIVE);
        long appA = TestBusinessApplications.insert(migrateJdbc, a.getId(), branch1.getId(), blStdId);
        long appB = TestBusinessApplications.insert(migrateJdbc, b.getId(), branch1.getId(), blStdId);
        long appC = TestBusinessApplications.insert(migrateJdbc, c.getId(), branch1.getId(), blStdId);
        migrateJdbc.update("UPDATE sn_business.loan_application SET current_stage = 'DOCUMENTS', stage_status = 'PENDING', "
            + "status = 'IN_PROGRESS' WHERE id = ?", appA);
        migrateJdbc.update("UPDATE sn_business.loan_application SET current_stage = 'DOCUMENTS', stage_status = 'FAILED', "
            + "status = 'REJECTED' WHERE id = ?", appC);
        createActiveLoan(appB, b.getId(), "B01/26-27/00098");
        for (long appId : List.of(appA, appB, appC)) {
            migrateJdbc.update("INSERT INTO sn_business.guarantor (application_id, seq_no, name, phone, aadhaar_number, "
                + "relation, active, created_at, created_by) VALUES (?, 1, 'Shared G', '9876500099', ?, 'SPOUSE', 1, NOW(3), 1)",
                appId, g);
        }

        // A + B count (REJECTED C does not) -> cap of 2 reached
        Customer d = createCustomer(branch1.getId(), CUST_AADHAAR, "9876543210", null, CustomerStatus.ACTIVE);
        String payload = createPayload(d.getId(), branch1.getId(), blStdId, null, null,
            List.of(guarantorJson("Shared G", "9876500099", g, null)));
        mockMvc.perform(post("/api/business/applications")
                .with(authentication(applyAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(payload))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("GUARANTOR_LIMIT_REACHED"));

        // B's loan closes -> only A counts -> 201
        migrateJdbc.update("UPDATE sn_business.loan_account SET status = 'CLOSED' WHERE application_id = ?", appB);
        mockMvc.perform(post("/api/business/applications")
                .with(authentication(applyAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(payload))
            .andExpect(status().isCreated());

        // Rule 11: the applicant's own Aadhaar as guarantor -> 400 SELF_GUARANTOR
        Customer self = createCustomer(branch1.getId(), G1_AADHAAR, "9876543213", null, CustomerStatus.ACTIVE);
        mockMvc.perform(post("/api/business/applications")
                .with(authentication(applyAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(createPayload(self.getId(), branch1.getId(), blStdId, null, null,
                    List.of(guarantorJson("Myself", "9876543213", G1_AADHAAR, null)))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("SELF_GUARANTOR"));
    }

    private void createActiveLoan(long applicationId, long borrowerId, String loanNumber) {
        BusinessLoanAccount loan = new BusinessLoanAccount();
        loan.setApplicationId(applicationId);
        loan.setLoanNumber(loanNumber);
        loan.setBorrowerId(borrowerId);
        loan.setBranchId(branch1.getId());
        loan.setProductId(blStdId);
        loan.setPrincipal(new BigDecimal("50000.00"));
        loan.setInterestRate(new BigDecimal("1.5000"));
        loan.setRateBasis(com.shreenidhi.microfin.ledger.domain.RateBasis.MONTHLY);
        loan.setTenureMonths(12);
        loan.setRepaymentFrequency(com.shreenidhi.microfin.ledger.domain.RepaymentFrequency.DAILY);
        loan.setTotalInterest(new BigDecimal("9000.00"));
        loan.setTotalReceivable(new BigDecimal("59000.00"));
        loan.setInstalmentAmount(new BigDecimal("162.00"));
        loan.setInstalmentCount(360);
        loan.setDisbursedOn(LocalDate.of(2026, 6, 1));
        loan.setStartDate(LocalDate.of(2026, 6, 2));
        loan.setEndDate(LocalDate.of(2027, 5, 27));
        loan.setStatus(LoanStatus.ACTIVE);
        loan.setStatusChangedAt(java.time.LocalDateTime.of(2026, 6, 1, 9, 0));
        loanAccountRepository.saveAndFlush(loan);
    }

    private static String guarantorJson(String name, String phone, String aadhaar, String pan) {
        return """
            {
              "name": "%s",
              "phone": "%s",
              "aadhaarNumber": "%s",
              "panNumber": %s,
              "relation": "SPOUSE"
            }
            """.formatted(name, phone, aadhaar, pan == null ? "null" : "\"" + pan + "\"");
    }

    private static String createPayload(
        long customerId,
        long branchId,
        long productId,
        BigDecimal rate,
        String basis,
        List<String> guarantors
    ) {
        return """
            {
              "customerId": %d,
              "branchId": %d,
              "productId": %d,
              "requestedAmount": 50000,
              "tenureMonths": 12,
              "interestRate": %s,
              "rateBasis": %s,
              "monthlyIncome": 25000,
              "yearsInBusiness": 4,
              "termsAccepted": true,
              "guarantors": [%s]
            }
            """.formatted(
                customerId,
                branchId,
                productId,
                rate == null ? "null" : rate.toPlainString(),
                basis == null ? "null" : "\"" + basis + "\"",
                String.join(",", guarantors));
    }

    private Customer createCustomer(
        long branchId,
        String aadhaar,
        String phone,
        String pan,
        CustomerStatus status
    ) {
        Customer c = new Customer();
        c.setCustomerNumber("B01/26-27/C" + CUST_SEQ.getAndIncrement());
        c.setBranchId(branchId);
        c.setName("Customer " + aadhaar.substring(8));
        c.setGender(Gender.MALE);
        c.setMaritalStatus(MaritalStatus.MARRIED);
        c.setDateOfBirth(LocalDate.of(1990, 1, 15));
        c.setPhone(phone);
        c.setAadhaarNumber(aadhaar);
        c.setPanNumber(pan);
        c.setAddress("Test Address");
        c.setDistrict("Bengaluru");
        c.setStateId(state.getId());
        c.setPincode("560001");
        c.setStatus(status);
        if (status != CustomerStatus.ACTIVE) {
            c.setStatusReason("Test status reason");
        }
        return customerRepository.saveAndFlush(c);
    }

    private LoanProduct createProduct(
        String code,
        LoanType loanType,
        boolean active,
        boolean allowRateOverride,
        LocalDate effectiveFrom
    ) {
        LoanProduct p = new LoanProduct();
        p.setLoanType(loanType);
        p.setCode(code);
        p.setName(code + " Name");
        p.setInterestRate(new BigDecimal("1.5000"));
        p.setRateBasis(RateBasis.MONTHLY);
        p.setInterestMethod(InterestMethod.FLAT);
        p.setAllowedFrequencies(Set.of(RepaymentFrequency.DAILY));
        p.setMinAmount(new BigDecimal("10000.00"));
        p.setMaxAmount(new BigDecimal("500000.00"));
        p.setProcessingFeePercent(new BigDecimal("2.00"));
        p.setFeeGstPercent(new BigDecimal("18.00"));
        p.setGraceDays(2);
        p.setOverdueAfterDays(1);
        p.setNpaAfterDays(90);
        p.setBackdateLimitDays(7);
        p.setMaxActiveLoansPerPerson(1);
        p.setAllowRateOverride(allowRateOverride);
        p.setEffectiveFrom(effectiveFrom);
        p.setActive(active);
        LoanProductRange r = new LoanProductRange();
        r.setProduct(p);
        r.setMinAmount(new BigDecimal("10000.00"));
        r.setMaxAmount(new BigDecimal("500000.00"));
        r.setTenuresMonths(List.of(12, 24));
        r.setSortOrder(1);
        p.getRanges().add(r);
        return loanProductRepository.saveAndFlush(p);
    }

    private Branch createBranch(long regionId, String code, String name, RoleLoanType loanType, boolean active) {
        Branch b = new Branch();
        b.setRegionId(regionId);
        b.setCode(code);
        b.setName(name);
        b.setLoanType(loanType);
        b.setActive(active);
        return branchRepository.saveAndFlush(b);
    }

    private User createUser(String username, String first, String last) {
        UserLogin ul = new UserLogin();
        ul.setUsername(username);
        ul.setPasswordHash("!");
        ul.setActive(true);
        ul = userLoginRepository.saveAndFlush(ul);

        User u = new User();
        u.setLoginId(ul.getId());
        u.setFirstName(first);
        u.setLastName(last);
        u.setActive(true);
        return userRepository.saveAndFlush(u);
    }

    private static Authentication auth(Long userId, Set<Long> branchIds, Map<String, DataScope> scopes) {
        CurrentUser cu = new CurrentUser(
            userId, "user" + userId, "User " + userId, LoanType.BUSINESS, branchIds, scopes);
        List<SimpleGrantedAuthority> authorities = scopes.keySet().stream()
            .map(SimpleGrantedAuthority::new)
            .toList();
        return new UsernamePasswordAuthenticationToken(cu, null, authorities);
    }

    private void cleanAll() {
        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        jdbc.update("DELETE FROM sn_business.tele_verification");
        jdbc.update("DELETE FROM sn_business.document_check");
        jdbc.update("DELETE FROM sn_business.document_verification");
        jdbc.update("DELETE FROM sn_business.loan_account");
        jdbc.update("DELETE FROM sn_business.application_file");
        jdbc.update("DELETE FROM sn_business.guarantor");
        jdbc.update("DELETE FROM sn_business.guarantor_lock");
        jdbc.update("DELETE FROM sn_business.loan_application");
        jdbc.update("DELETE FROM sn_business.customer_file");
        jdbc.update("DELETE FROM sn_business.customer");
        jdbc.update("DELETE FROM sn_core.stage_event");
        jdbc.update("DELETE FROM sn_core.audit_log");
        jdbc.update("DELETE FROM sn_core.number_sequence");
        jdbc.update("DELETE FROM sn_core.loan_product_range WHERE product_id IN (SELECT id FROM sn_core.loan_product WHERE code IN ('BL-FUT','BL-INACT','BL-LOCK'))");
        jdbc.update("DELETE FROM sn_core.loan_product WHERE code IN ('BL-FUT','BL-INACT','BL-LOCK')");
        jdbc.update("DELETE FROM sn_core.user_branch");
        jdbc.update("DELETE FROM sn_core.user_role");
        jdbc.update("DELETE FROM sn_core.users WHERE id <> ?", SystemUser.ID);
        jdbc.update("DELETE FROM sn_core.user_login WHERE id <> ?", SystemUser.ID);
        jdbc.update("DELETE FROM sn_core.branch");
        jdbc.update("DELETE FROM sn_core.region");
        jdbc.update("DELETE FROM sn_core.state");
    }
}
