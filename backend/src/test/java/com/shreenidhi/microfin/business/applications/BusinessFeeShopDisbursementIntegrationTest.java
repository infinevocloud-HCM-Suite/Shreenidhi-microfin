package com.shreenidhi.microfin.business.applications;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.business.applications.domain.BusinessApplication;
import com.shreenidhi.microfin.business.applications.domain.BusinessApplicationRepository;
import com.shreenidhi.microfin.business.customers.domain.Customer;
import com.shreenidhi.microfin.business.customers.domain.CustomerRepository;
import com.shreenidhi.microfin.business.customers.domain.CustomerStatus;
import com.shreenidhi.microfin.business.customers.domain.Gender;
import com.shreenidhi.microfin.business.customers.domain.MaritalStatus;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserBranch;
import com.shreenidhi.microfin.core.identity.domain.UserBranchRepository;
import com.shreenidhi.microfin.core.identity.domain.UserLogin;
import com.shreenidhi.microfin.core.identity.domain.UserLoginRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import com.shreenidhi.microfin.core.masters.domain.Branch;
import com.shreenidhi.microfin.core.masters.domain.BranchRepository;
import com.shreenidhi.microfin.core.masters.domain.Region;
import com.shreenidhi.microfin.core.masters.domain.RegionRepository;
import com.shreenidhi.microfin.core.masters.domain.State;
import com.shreenidhi.microfin.core.masters.domain.StateRepository;
import com.shreenidhi.microfin.core.pipeline.ApplicationStatus;
import com.shreenidhi.microfin.core.pipeline.PipelinePermissions;
import com.shreenidhi.microfin.core.pipeline.StageStatus;
import com.shreenidhi.microfin.core.products.api.InterestMethod;
import com.shreenidhi.microfin.core.products.api.RateBasis;
import com.shreenidhi.microfin.core.products.api.RepaymentFrequency;
import com.shreenidhi.microfin.core.products.domain.LoanProductRepository;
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
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.ObjectMapper;

/**
 * Integration tests for T-35 processing fee, shop verification, and disbursement (spec §11 I1–I11).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, BusinessFeeShopDisbursementIntegrationTest.FixedClockConfig.class})
@ActiveProfiles("test")
class BusinessFeeShopDisbursementIntegrationTest {

    @TestConfiguration
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock fixedT35Clock() {
            return Clock.fixed(Instant.parse("2026-12-23T06:00:00Z"), AppTime.IST);
        }
    }

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 23);

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired MySQLContainer mysqlContainer;
    @Autowired JdbcTemplate appJdbc;
    @Autowired StateRepository stateRepository;
    @Autowired RegionRepository regionRepository;
    @Autowired BranchRepository branchRepository;
    @Autowired UserLoginRepository userLoginRepository;
    @Autowired UserRepository userRepository;
    @Autowired UserBranchRepository userBranchRepository;
    @Autowired CustomerRepository customerRepository;
    @Autowired BusinessApplicationRepository applicationRepository;
    @Autowired LoanProductRepository loanProductRepository;

    private Branch branch1;
    private Branch branch2;
    private User staff1;
    private User agent1;
    private Long blStdId;
    private Customer customer;

    @BeforeEach
    void setUp() {
        cleanAll();
        JobActor.set(SystemUser.ID);

        State state = new State();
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

        branch1 = new Branch();
        branch1.setRegionId(region.getId());
        branch1.setCode("B01");
        branch1.setName("Branch One");
        branch1.setLoanType(RoleLoanType.BUSINESS);
        branch1.setActive(true);
        branch1 = branchRepository.saveAndFlush(branch1);

        branch2 = new Branch();
        branch2.setRegionId(region.getId());
        branch2.setCode("B02");
        branch2.setName("Branch Two");
        branch2.setLoanType(RoleLoanType.BUSINESS);
        branch2.setActive(true);
        branch2 = branchRepository.saveAndFlush(branch2);

        staff1 = createUser("t35.staff", "Staff", "One");
        agent1 = createUser("t35.agent", "Agent", "One");
        assignBranch(agent1.getId(), branch1.getId());
        JdbcTemplate migJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        migJdbc.update(
            "INSERT INTO sn_core.roles (code, name, loan_type, active, created_at, created_by) VALUES ('T35_AGENT', 'Field Agent', 'BUSINESS', 1, NOW(3), 1)"
        );
        migJdbc.update(
            "INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by) "
                + "SELECT r.id, p.id, 'BRANCH', NOW(3), 1 FROM sn_core.roles r JOIN sn_core.permission p ON p.code = 'agent_assignment.hold' WHERE r.code = 'T35_AGENT'"
        );
        migJdbc.update(
            "INSERT INTO sn_core.user_role (user_id, role_id, created_at, created_by) "
                + "SELECT ?, r.id, NOW(3), 1 FROM sn_core.roles r WHERE r.code = 'T35_AGENT'",
            agent1.getId()
        );

        blStdId = loanProductRepository.findByLoanTypeAndActiveTrueOrderByNameAsc(LoanType.BUSINESS).stream()
            .filter(p -> "BL-STD".equals(p.getCode()))
            .findFirst().orElseThrow().getId();

        customer = new Customer();
        customer.setCustomerNumber("B01/26-27/C0001");
        customer.setName("Test Borrower");
        customer.setPhone("9876500001");
        customer.setAadhaarNumber("999977776661");
        customer.setBranchId(branch1.getId());
        customer.setGender(Gender.MALE);
        customer.setMaritalStatus(MaritalStatus.MARRIED);
        customer.setDateOfBirth(LocalDate.of(1990, 5, 10));
        customer.setAddress("12 MG Road");
        customer.setStatus(CustomerStatus.ACTIVE);
        customer = customerRepository.saveAndFlush(customer);
    }

    @AfterEach
    void tearDown() {
        JobActor.clear();
        appJdbc.update("UPDATE sn_core.loan_product SET backdate_limit_days = 0, fee_gst_percent = NULL WHERE id = ?", blStdId);
        cleanAll();
    }

    @Test // I1-I6
    void unauthorizedUsersReceive403AcrossAllSixEndpoints() throws Exception {
        BusinessApplication app = createApplication("FEE", StageStatus.PENDING);
        Authentication noPerms = auth(staff1.getId(), Set.of(), Map.of());

        mockMvc.perform(get("/api/business/applications/{id}/fee", app.getId()).with(authentication(noPerms)))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/business/applications/{id}/shop-verification", app.getId()).with(authentication(noPerms)))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/business/applications/{id}/disbursement", app.getId()).with(authentication(noPerms)))
            .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/business/applications/{id}/fee", app.getId())
                .with(authentication(noPerms))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0,\"action\":\"PAY\"}"))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/business/applications/{id}/shop-verification", app.getId())
                .with(authentication(noPerms))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0,\"addressVerified\":true,\"activityVerified\":true,\"existenceVerified\":true,\"result\":\"APPROVED\",\"remarks\":\"Verified ok\"}"))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/business/applications/{id}/disbursement", app.getId())
                .with(authentication(noPerms))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0,\"disbursedAmount\":50000.00,\"disbursedOn\":\"2026-12-23\",\"mode\":\"CASH\",\"collectionAgentUserId\":" + agent1.getId() + "}"))
            .andExpect(status().isForbidden());

        // Out-of-branch user WITH all permissions (scoped to branch2) -> 403 across all 6 endpoints
        Authentication otherBranch = auth(
            staff1.getId(),
            Set.of(
                PipelinePermissions.PIPELINE_APPLICATION_VIEW,
                PipelinePermissions.PIPELINE_FEE_ACT,
                PipelinePermissions.PIPELINE_SHOP_VERIFICATION_ACT,
                PipelinePermissions.PIPELINE_DISBURSEMENT_ACT
            ),
            Map.of(
                PipelinePermissions.PIPELINE_APPLICATION_VIEW, DataScope.BRANCH,
                PipelinePermissions.PIPELINE_FEE_ACT, DataScope.BRANCH,
                PipelinePermissions.PIPELINE_SHOP_VERIFICATION_ACT, DataScope.BRANCH,
                PipelinePermissions.PIPELINE_DISBURSEMENT_ACT, DataScope.BRANCH
            ),
            Set.of(branch2.getId())
        );
        mockMvc.perform(get("/api/business/applications/{id}/fee", app.getId()).with(authentication(otherBranch)))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/business/applications/{id}/shop-verification", app.getId()).with(authentication(otherBranch)))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/business/applications/{id}/disbursement", app.getId()).with(authentication(otherBranch)))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/business/applications/{id}/fee", app.getId())
                .with(authentication(otherBranch))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0,\"action\":\"PAY\"}"))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/business/applications/{id}/shop-verification", app.getId())
                .with(authentication(otherBranch))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0,\"addressVerified\":true,\"activityVerified\":true,\"existenceVerified\":true,\"result\":\"APPROVED\",\"remarks\":\"Verified ok\"}"))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/business/applications/{id}/disbursement", app.getId())
                .with(authentication(otherBranch))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0,\"disbursedAmount\":50000.00,\"disbursedOn\":\"2026-12-23\",\"mode\":\"CASH\",\"collectionAgentUserId\":" + agent1.getId() + "}"))
            .andExpect(status().isForbidden());
    }

    @Test // I7 & I8
    void feeOverrideRequiresPermissionAndExactPayOrWaiveCompletesStage() throws Exception {
        BusinessApplication app = createApplication("FEE", StageStatus.PENDING);
        Authentication feeActor = auth(
            staff1.getId(),
            Set.of(PipelinePermissions.PIPELINE_APPLICATION_VIEW, PipelinePermissions.PIPELINE_FEE_ACT),
            Map.of(
                PipelinePermissions.PIPELINE_APPLICATION_VIEW, DataScope.ALL,
                PipelinePermissions.PIPELINE_FEE_ACT, DataScope.ALL
            )
        );

        // I7: overriding fee percent without loan.override_terms -> 403
        mockMvc.perform(post("/api/business/applications/{id}/fee", app.getId())
                .with(authentication(feeActor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":0,"action":"PAY","feePercent":1.0000,"amountPaid":500.00,"paidOn":"2026-12-23","paymentMode":"CASH"}
                    """))
            .andExpect(status().isForbidden());

        // Inspect GET /fee to read computed totalDue
        String feeJson = mockMvc.perform(get("/api/business/applications/{id}/fee", app.getId())
                .with(authentication(feeActor)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("DUE"))
            .andExpect(jsonPath("$.backdateLimitDays").value(0))
            .andReturn().getResponse().getContentAsString();
        BigDecimal totalDue = objectMapper.readTree(feeJson).get("totalDue").decimalValue();

        // I8a: mismatched amount -> 400 FEE_AMOUNT_MISMATCH
        mockMvc.perform(post("/api/business/applications/{id}/fee", app.getId())
                .with(authentication(feeActor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":0,"action":"PAY","amountPaid":1.00,"paidOn":"2026-12-23","paymentMode":"CASH"}
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("FEE_AMOUNT_MISMATCH"));

        // I8b: exact payment -> 200 PAID, stage advances to SHOP_VERIFICATION
        mockMvc.perform(post("/api/business/applications/{id}/fee", app.getId())
                .with(authentication(feeActor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":0,"action":"PAY","amountPaid":%s,"paidOn":"2026-12-23","paymentMode":"UPI","paymentReference":"UPI-1001"}
                    """.formatted(totalDue)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("PAID"))
            .andExpect(jsonPath("$.paymentMode").value("UPI"));

        BusinessApplication updated = applicationRepository.findById(app.getId()).orElseThrow();
        assertThat(updated.getCurrentStage()).isEqualTo("SHOP_VERIFICATION");
        assertThat(updated.getStageStatus()).isEqualTo(StageStatus.PENDING);

        // Already-settled fee guard (409 FEE_ALREADY_SETTLED) when stage is FEE
        appJdbc.update("UPDATE sn_business.loan_application SET current_stage = 'FEE', stage_status = 'PENDING' WHERE id = ?", app.getId());
        BusinessApplication reEntered = applicationRepository.findById(app.getId()).orElseThrow();
        mockMvc.perform(post("/api/business/applications/{id}/fee", app.getId())
                .with(authentication(feeActor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":%d,"action":"PAY","amountPaid":%s,"paidOn":"2026-12-23","paymentMode":"CASH"}
                    """.formatted(reEntered.getVersion(), totalDue)))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("FEE_ALREADY_SETTLED"));

        // I8c: WAIVE flow on a fresh application
        Customer waiveCustomer = createCustomer("2");
        BusinessApplication waiveApp = createApplication(waiveCustomer.getId(), "FEE", StageStatus.PENDING);
        mockMvc.perform(post("/api/business/applications/{id}/fee", waiveApp.getId())
                .with(authentication(feeActor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":0,"action":"WAIVE","remarks":"Waiving fee for test"}
                    """))
            .andExpect(status().isForbidden());

        Authentication waiveActor = auth(
            staff1.getId(),
            Set.of(PipelinePermissions.PIPELINE_FEE_ACT, PipelinePermissions.PIPELINE_FEE_WAIVE),
            Map.of(
                PipelinePermissions.PIPELINE_FEE_ACT, DataScope.ALL,
                PipelinePermissions.PIPELINE_FEE_WAIVE, DataScope.ALL
            )
        );
        mockMvc.perform(post("/api/business/applications/{id}/fee", waiveApp.getId())
                .with(authentication(waiveActor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":0,"action":"WAIVE","remarks":"ok"}
                    """))
            .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/business/applications/{id}/fee", waiveApp.getId())
                .with(authentication(waiveActor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":0,"action":"WAIVE","remarks":"Approved waiver by admin"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("WAIVED"))
            .andExpect(jsonPath("$.amountPaid").value(0));

        BusinessApplication waivedAfter = applicationRepository.findById(waiveApp.getId()).orElseThrow();
        assertThat(waivedAfter.getCurrentStage()).isEqualTo("SHOP_VERIFICATION");
        assertThat(waivedAfter.getStageStatus()).isEqualTo(StageStatus.PENDING);
    }

    @Test // I9
    void shopVerificationRequiresPhotoToApproveAndRejectTransitionsToFailed() throws Exception {
        BusinessApplication app = createApplication("SHOP_VERIFICATION", StageStatus.PENDING);
        Authentication shopActor = auth(
            staff1.getId(),
            Set.of(PipelinePermissions.PIPELINE_APPLICATION_VIEW, PipelinePermissions.PIPELINE_SHOP_VERIFICATION_ACT),
            Map.of(
                PipelinePermissions.PIPELINE_APPLICATION_VIEW, DataScope.ALL,
                PipelinePermissions.PIPELINE_SHOP_VERIFICATION_ACT, DataScope.ALL
            )
        );

        // Missing SHOP photo -> 400 SHOP_PHOTOS_MISSING
        mockMvc.perform(post("/api/business/applications/{id}/shop-verification", app.getId())
                .with(authentication(shopActor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":0,"addressVerified":true,"activityVerified":true,"existenceVerified":true,"result":"APPROVED","remarks":"Shop looks good"}
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("SHOP_PHOTOS_MISSING"));

        // Insert active SHOP photo
        appJdbc.update(
            "INSERT INTO sn_business.application_file (application_id, guarantor_id, applies_to, file_type, storage_key, file_name, content_type, size_bytes, original_size_bytes, sha256, uploaded_at, active, created_at, created_by) "
                + "VALUES (?, NULL, 'SHOP', 'SHOP_FRONT', 'k/shop.jpg', 'shop.jpg', 'image/jpeg', 1234, 1234, 'abc', NOW(3), 1, NOW(3), ?)",
            app.getId(), staff1.getId()
        );

        // Approve -> DISBURSEMENT / PENDING
        mockMvc.perform(post("/api/business/applications/{id}/shop-verification", app.getId())
                .with(authentication(shopActor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":0,"addressVerified":true,"activityVerified":true,"existenceVerified":true,"result":"APPROVED","remarks":"Verified shop front"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.rounds[0].roundNo").value(1))
            .andExpect(jsonPath("$.rounds[0].result").value("APPROVED"));

        BusinessApplication afterApprove = applicationRepository.findById(app.getId()).orElseThrow();
        assertThat(afterApprove.getCurrentStage()).isEqualTo("DISBURSEMENT");
        assertThat(afterApprove.getStageStatus()).isEqualTo(StageStatus.PENDING);

        // Separate app with its own customer rejected at SHOP_VERIFICATION -> FAILED / REJECTED
        Customer customer2 = new Customer();
        customer2.setCustomerNumber("B01/26-27/C0002");
        customer2.setName("Second Borrower");
        customer2.setPhone("9876500002");
        customer2.setAadhaarNumber("999977776662");
        customer2.setBranchId(branch1.getId());
        customer2.setGender(Gender.FEMALE);
        customer2.setMaritalStatus(MaritalStatus.SINGLE);
        customer2.setDateOfBirth(LocalDate.of(1992, 6, 15));
        customer2.setAddress("14 MG Road");
        customer2.setStatus(CustomerStatus.ACTIVE);
        customer2 = customerRepository.saveAndFlush(customer2);

        BusinessApplication app2 = createApplication(customer2.getId(), "SHOP_VERIFICATION", StageStatus.PENDING);
        mockMvc.perform(post("/api/business/applications/{id}/shop-verification", app2.getId())
                .with(authentication(shopActor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":0,"addressVerified":false,"activityVerified":false,"existenceVerified":false,"result":"REJECTED","rejectCause":"SHOP_NOT_FOUND","remarks":"No shop at address"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.rounds[0].result").value("REJECTED"))
            .andExpect(jsonPath("$.rounds[0].rejectCause").value("SHOP_NOT_FOUND"));

        BusinessApplication afterReject = applicationRepository.findById(app2.getId()).orElseThrow();
        assertThat(afterReject.getStageStatus()).isEqualTo(StageStatus.FAILED);
        assertThat(afterReject.getStatus()).isEqualTo(ApplicationStatus.REJECTED);
    }

    @Test // I10 & I11
    void disbursementCreatesLoanScheduleJournalFeeLinksAndGuardsDoubleDisbursement() throws Exception {
        BusinessApplication app = createApplication("FEE", StageStatus.PENDING);
        Authentication allActor = auth(
            staff1.getId(),
            Set.of(
                PipelinePermissions.PIPELINE_APPLICATION_VIEW,
                PipelinePermissions.PIPELINE_FEE_ACT,
                PipelinePermissions.PIPELINE_SHOP_VERIFICATION_ACT,
                PipelinePermissions.PIPELINE_DISBURSEMENT_ACT
            ),
            Map.of(
                PipelinePermissions.PIPELINE_APPLICATION_VIEW, DataScope.ALL,
                PipelinePermissions.PIPELINE_FEE_ACT, DataScope.ALL,
                PipelinePermissions.PIPELINE_SHOP_VERIFICATION_ACT, DataScope.ALL,
                PipelinePermissions.PIPELINE_DISBURSEMENT_ACT, DataScope.ALL
            )
        );

        // Pay fee
        String feeJson = mockMvc.perform(get("/api/business/applications/{id}/fee", app.getId())
                .with(authentication(allActor)))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        BigDecimal totalDue = objectMapper.readTree(feeJson).get("totalDue").decimalValue();

        mockMvc.perform(post("/api/business/applications/{id}/fee", app.getId())
                .with(authentication(allActor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":0,"action":"PAY","amountPaid":%s,"paidOn":"2026-12-23","paymentMode":"CASH"}
                    """.formatted(totalDue)))
            .andExpect(status().isOk());

        // Shop photo + approve
        appJdbc.update(
            "INSERT INTO sn_business.application_file (application_id, guarantor_id, applies_to, file_type, storage_key, file_name, content_type, size_bytes, original_size_bytes, sha256, uploaded_at, active, created_at, created_by) "
                + "VALUES (?, NULL, 'SHOP', 'SHOP_FRONT', 'k/shop2.jpg', 'shop2.jpg', 'image/jpeg', 1234, 1234, 'abc', NOW(3), 1, NOW(3), ?)",
            app.getId(), staff1.getId()
        );
        BusinessApplication atShop = applicationRepository.findById(app.getId()).orElseThrow();
        mockMvc.perform(post("/api/business/applications/{id}/shop-verification", app.getId())
                .with(authentication(allActor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":%d,"addressVerified":true,"activityVerified":true,"existenceVerified":true,"result":"APPROVED","remarks":"Shop verified"}
                    """.formatted(atShop.getVersion())))
            .andExpect(status().isOk());

        BusinessApplication atDisb = applicationRepository.findById(app.getId()).orElseThrow();

        // I11a: lower disbursedAmount without loan.override_terms -> 403
        mockMvc.perform(post("/api/business/applications/{id}/disbursement", app.getId())
                .with(authentication(allActor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":%d,"disbursedAmount":40000.00,"disbursedOn":"2026-12-23","mode":"BANK_TRANSFER","collectionAgentUserId":%d}
                    """.formatted(atDisb.getVersion(), agent1.getId())))
            .andExpect(status().isForbidden());

        // I11b: stale version -> 409
        mockMvc.perform(post("/api/business/applications/{id}/disbursement", app.getId())
                .with(authentication(allActor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":0,"disbursedAmount":50000.00,"disbursedOn":"2026-12-23","mode":"BANK_TRANSFER","collectionAgentUserId":%d}
                    """.formatted(agent1.getId())))
            .andExpect(status().isConflict());

        // I10: happy path disbursement
        String disbJson = mockMvc.perform(post("/api/business/applications/{id}/disbursement", app.getId())
                .with(authentication(allActor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":%d,"disbursedAmount":50000.00,"disbursedOn":"2026-12-23","mode":"BANK_TRANSFER","reference":"UTR-999","remarks":"Disbursed","collectionAgentUserId":%d}
                    """.formatted(atDisb.getVersion(), agent1.getId())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.loanId").isNumber())
            .andExpect(jsonPath("$.loanNumber").isNotEmpty())
            .andExpect(jsonPath("$.currentStage").value("DISBURSEMENT"))
            .andExpect(jsonPath("$.stageStatus").value("DONE"))
            .andExpect(jsonPath("$.status").value("DISBURSED"))
            .andReturn().getResponse().getContentAsString();

        long loanId = objectMapper.readTree(disbJson).get("loanId").asLong();

        Integer instCount = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_business.loan_installment WHERE loan_id = ?", Integer.class, loanId);
        assertThat(instCount).isGreaterThan(0);

        List<String> journalTypes = appJdbc.queryForList(
            "SELECT entry_type FROM sn_business.journal_entry WHERE loan_id = ? ORDER BY id", String.class, loanId);
        assertThat(journalTypes).containsExactly("DISBURSEMENT", "CHARGE", "RECEIPT");

        Map<String, Object> loanRow = appJdbc.queryForMap(
            "SELECT principal, status, cached_outstanding, total_interest, total_receivable, instalment_count FROM sn_business.loan_account WHERE id = ?",
            loanId);
        assertThat(new BigDecimal(loanRow.get("principal").toString())).isEqualByComparingTo("50000.00");
        assertThat(loanRow.get("status")).isEqualTo("ACTIVE");
        assertThat(new BigDecimal(loanRow.get("cached_outstanding").toString()))
            .isEqualByComparingTo(new BigDecimal(loanRow.get("total_receivable").toString()));
        assertThat(((Number) loanRow.get("instalment_count")).intValue()).isEqualTo(instCount);

        Long linkedChargeId = appJdbc.queryForObject(
            "SELECT charge_id FROM sn_business.processing_fee WHERE application_id = ?", Long.class, app.getId());
        Long linkedReceiptId = appJdbc.queryForObject(
            "SELECT receipt_id FROM sn_business.processing_fee WHERE application_id = ?", Long.class, app.getId());
        assertThat(linkedChargeId).isNotNull();
        assertThat(linkedReceiptId).isNotNull();

        Map<String, Object> chargeRow = appJdbc.queryForMap(
            "SELECT charge_type, amount FROM sn_business.loan_charge WHERE id = ?", linkedChargeId);
        assertThat(chargeRow.get("charge_type")).isEqualTo("PROCESSING_FEE");
        assertThat(new BigDecimal(chargeRow.get("amount").toString())).isEqualByComparingTo(totalDue);

        Map<String, Object> receiptRow = appJdbc.queryForMap(
            "SELECT amount, mode, collected_by, recorded_by FROM sn_business.loan_receipt WHERE id = ?", linkedReceiptId);
        assertThat(new BigDecimal(receiptRow.get("amount").toString())).isEqualByComparingTo(totalDue);
        assertThat(receiptRow.get("mode")).isEqualTo("CASH");
        assertThat(((Number) receiptRow.get("collected_by")).longValue()).isEqualTo(staff1.getId());
        assertThat(((Number) receiptRow.get("recorded_by")).longValue()).isEqualTo(staff1.getId());

        Map<String, Object> allocRow = appJdbc.queryForMap(
            "SELECT kind, charge_id, amount FROM sn_business.loan_allocation WHERE receipt_id = ?", linkedReceiptId);
        assertThat(allocRow.get("kind")).isEqualTo("FEE");
        assertThat(((Number) allocRow.get("charge_id")).longValue()).isEqualTo(linkedChargeId);
        assertThat(new BigDecimal(allocRow.get("amount").toString())).isEqualByComparingTo(totalDue);

        Map<String, Object> disbRow = appJdbc.queryForMap(
            "SELECT disbursed_amount, mode, reference, disbursed_by FROM sn_business.disbursement WHERE application_id = ?",
            app.getId());
        assertThat(new BigDecimal(disbRow.get("disbursed_amount").toString())).isEqualByComparingTo("50000.00");
        assertThat(disbRow.get("mode")).isEqualTo("BANK_TRANSFER");
        assertThat(disbRow.get("reference")).isEqualTo("UTR-999");
        assertThat(((Number) disbRow.get("disbursed_by")).longValue()).isEqualTo(staff1.getId());

        Integer agentCount = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_business.agent_loan_assignment WHERE loan_id = ? AND agent_user_id = ? AND end_date IS NULL",
            Integer.class, loanId, agent1.getId());
        assertThat(agentCount).isEqualTo(1);

        // I11c: double disbursement attempt after completion -> 409 INVALID_STAGE
        BusinessApplication afterDisb = applicationRepository.findById(app.getId()).orElseThrow();
        mockMvc.perform(post("/api/business/applications/{id}/disbursement", app.getId())
                .with(authentication(allActor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":%d,"disbursedAmount":50000.00,"disbursedOn":"2026-12-23","mode":"BANK_TRANSFER","collectionAgentUserId":%d}
                    """.formatted(afterDisb.getVersion(), agent1.getId())))
            .andExpect(status().isConflict());

        // I11c-guard: application still at DISBURSEMENT / APPROVED but disbursement row exists -> 409 ALREADY_DISBURSED
        appJdbc.update(
            "UPDATE sn_business.loan_application SET status = 'APPROVED', stage_status = 'PENDING' WHERE id = ?",
            app.getId());
        BusinessApplication resetForGuard = applicationRepository.findById(app.getId()).orElseThrow();
        mockMvc.perform(post("/api/business/applications/{id}/disbursement", app.getId())
                .with(authentication(allActor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":%d,"disbursedAmount":50000.00,"disbursedOn":"2026-12-23","mode":"BANK_TRANSFER","collectionAgentUserId":%d}
                    """.formatted(resetForGuard.getVersion(), agent1.getId())))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("ALREADY_DISBURSED"));
    }

    @Test // Rule 10, @Valid, & duplicate fee reference
    void genericRejectIsBlockedAtDedicatedStagesAndValidationFires() throws Exception {
        Authentication allActor = auth(
            staff1.getId(),
            Set.of(
                PipelinePermissions.PIPELINE_FEE_ACT,
                PipelinePermissions.PIPELINE_SHOP_VERIFICATION_ACT,
                PipelinePermissions.PIPELINE_DISBURSEMENT_ACT
            ),
            Map.of(
                PipelinePermissions.PIPELINE_FEE_ACT, DataScope.ALL,
                PipelinePermissions.PIPELINE_SHOP_VERIFICATION_ACT, DataScope.ALL,
                PipelinePermissions.PIPELINE_DISBURSEMENT_ACT, DataScope.ALL
            )
        );

        int idx = 10;
        for (String stage : List.of("FEE", "SHOP_VERIFICATION", "DISBURSEMENT")) {
            Customer c = createCustomer(String.valueOf(idx++));
            BusinessApplication app = createApplication(c.getId(), stage, StageStatus.PENDING);
            mockMvc.perform(post("/api/pipeline/applications/{id}/reject", app.getId())
                    .with(authentication(allActor))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                        {"expectedStage":"%s","reason":"Trying generic reject"}
                        """.formatted(stage)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("USE_STAGE_ENDPOINT"));
        }

        // Send-back from DISBURSEMENT -> SHOP_VERIFICATION stays allowed (does not cross FEE barrier)
        Customer sendBackCustomer = createCustomer("20");
        BusinessApplication disbApp = createApplication(sendBackCustomer.getId(), "DISBURSEMENT", StageStatus.PENDING);
        mockMvc.perform(post("/api/pipeline/applications/{id}/send-back", disbApp.getId())
                .with(authentication(allActor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"DISBURSEMENT","toStage":"SHOP_VERIFICATION","reason":"Re-check shop photos"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currentStage").value("SHOP_VERIFICATION"))
            .andExpect(jsonPath("$.stageStatus").value("SENT_BACK"));

        // @Valid rejects over-long paymentReference with 400 instead of 500
        Customer validCustomer = createCustomer("21");
        BusinessApplication feeApp = createApplication(validCustomer.getId(), "FEE", StageStatus.PENDING);
        mockMvc.perform(post("/api/business/applications/{id}/fee", feeApp.getId())
                .with(authentication(allActor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":0,"action":"PAY","amountPaid":500.00,"paidOn":"2026-12-23","paymentMode":"UPI","paymentReference":"%s"}
                    """.formatted("R".repeat(60))))
            .andExpect(status().isBadRequest());
    }

    @Test // Review 2026-12-29: fee edge cases (rule 2 override success, rule 3 backdate, GST)
    void feeBackdateLimitAndOverrideSuccessWithGst() throws Exception {
        appJdbc.update("UPDATE sn_core.loan_product SET backdate_limit_days = 3, fee_gst_percent = 18.0000 WHERE id = ?", blStdId);
        BusinessApplication app = createApplication("FEE", StageStatus.PENDING);
        Authentication overrideActor = auth(
            staff1.getId(),
            Set.of(PipelinePermissions.PIPELINE_APPLICATION_VIEW, PipelinePermissions.PIPELINE_FEE_ACT,
                LoanPermissions.LOAN_OVERRIDE_TERMS),
            Map.of(
                PipelinePermissions.PIPELINE_APPLICATION_VIEW, DataScope.ALL,
                PipelinePermissions.PIPELINE_FEE_ACT, DataScope.ALL,
                LoanPermissions.LOAN_OVERRIDE_TERMS, DataScope.ALL
            )
        );

        // paidOn 10 days back with a 3-day product limit -> 400 BACKDATE_EXCEEDED
        mockMvc.perform(post("/api/business/applications/{id}/fee", app.getId())
                .with(authentication(overrideActor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":0,"action":"PAY","amountPaid":2950.00,"paidOn":"2026-12-13","paymentMode":"CASH"}
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].code").value("BACKDATE_EXCEEDED"));

        // Override to 2% with loan.override_terms: fee 1000.00, GST 180.00, total 1180.00; overridden_by recorded
        mockMvc.perform(post("/api/business/applications/{id}/fee", app.getId())
                .with(authentication(overrideActor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":0,"action":"PAY","feePercent":2.0000,"amountPaid":1180.00,"paidOn":"2026-12-21","paymentMode":"CASH"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("PAID"))
            .andExpect(jsonPath("$.feePercent").value(2.0))
            .andExpect(jsonPath("$.feeAmount").value(1000.00))
            .andExpect(jsonPath("$.gstAmount").value(180.00))
            .andExpect(jsonPath("$.totalDue").value(1180.00))
            .andExpect(jsonPath("$.feePercentOverriddenBy").value(staff1.getId().intValue()))
            .andExpect(jsonPath("$.collectedBy").value(staff1.getId().intValue()));
    }

    @Test // Review 2026-12-29: rule 6 SHOP_CHECKS_INCOMPLETE and round_no = max + 1
    void shopChecksIncompleteAndSecondRoundIncrementsRoundNo() throws Exception {
        BusinessApplication app = createApplication("SHOP_VERIFICATION", StageStatus.PENDING);
        Authentication shopActor = auth(
            staff1.getId(),
            Set.of(PipelinePermissions.PIPELINE_APPLICATION_VIEW, PipelinePermissions.PIPELINE_SHOP_VERIFICATION_ACT),
            Map.of(
                PipelinePermissions.PIPELINE_APPLICATION_VIEW, DataScope.ALL,
                PipelinePermissions.PIPELINE_SHOP_VERIFICATION_ACT, DataScope.ALL
            )
        );
        appJdbc.update(
            "INSERT INTO sn_business.application_file (application_id, guarantor_id, applies_to, file_type, storage_key, file_name, content_type, size_bytes, original_size_bytes, sha256, uploaded_at, active, created_at, created_by) "
                + "VALUES (?, NULL, 'SHOP', 'SHOP_FRONT', 'k/shop3.jpg', 'shop3.jpg', 'image/jpeg', 1234, 1234, 'abc', NOW(3), 1, NOW(3), ?)",
            app.getId(), staff1.getId()
        );

        // APPROVED with one flag false -> 400 SHOP_CHECKS_INCOMPLETE, no row inserted
        mockMvc.perform(post("/api/business/applications/{id}/shop-verification", app.getId())
                .with(authentication(shopActor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":0,"addressVerified":true,"activityVerified":false,"existenceVerified":true,"result":"APPROVED","remarks":"Activity unclear"}
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("SHOP_CHECKS_INCOMPLETE"));
        assertThat(appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_business.shop_verification WHERE application_id = ?", Integer.class, app.getId()))
            .isZero();

        // Round 1 REJECTED -> FAILED; owner re-opens the stage; round 2 APPROVED -> round_no 2, DISBURSEMENT
        mockMvc.perform(post("/api/business/applications/{id}/shop-verification", app.getId())
                .with(authentication(shopActor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":0,"addressVerified":false,"activityVerified":false,"existenceVerified":false,"result":"REJECTED","rejectCause":"BUSINESS_CLOSED","remarks":"Closed on visit day"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.rounds[0].roundNo").value(1));

        appJdbc.update(
            "UPDATE sn_business.loan_application SET stage_status = 'SENT_BACK', status = 'IN_PROGRESS' WHERE id = ?",
            app.getId());
        BusinessApplication reopened = applicationRepository.findById(app.getId()).orElseThrow();
        mockMvc.perform(post("/api/business/applications/{id}/shop-verification", app.getId())
                .with(authentication(shopActor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":%d,"visitDate":"2026-12-22","addressVerified":true,"activityVerified":true,"existenceVerified":true,"result":"APPROVED","remarks":"Open and trading","latitude":12.9716,"longitude":77.5946}
                    """.formatted(reopened.getVersion())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.rounds.length()").value(2))
            .andExpect(jsonPath("$.rounds[1].roundNo").value(2))
            .andExpect(jsonPath("$.rounds[1].result").value("APPROVED"))
            .andExpect(jsonPath("$.rounds[1].visitDate").value("2026-12-22"));
        assertThat(appJdbc.queryForObject(
            "SELECT MAX(round_no) FROM sn_business.shop_verification WHERE application_id = ?", Integer.class, app.getId()))
            .isEqualTo(2);
        assertThat(applicationRepository.findById(app.getId()).orElseThrow().getCurrentStage()).isEqualTo("DISBURSEMENT");
    }

    @Test // Review 2026-12-29: rule 7/8 guards, GST journal lines, proof file, lower amount with override, Q3 receipt date
    void disbursementGuardsGstLinesProofAndReceiptDate() throws Exception {
        appJdbc.update("UPDATE sn_core.loan_product SET backdate_limit_days = 3, fee_gst_percent = 18.0000 WHERE id = ?", blStdId);
        Authentication actor = fullActor(false);
        Authentication overrideActor = fullActor(true);

        // a) no fee row -> 400 PROCESSING_FEE_NOT_SETTLED
        Customer cA = createCustomer("31");
        BusinessApplication appA = createApplication(cA.getId(), "DISBURSEMENT", StageStatus.PENDING);
        postDisbursement(appA, actor, disbBody(0, "50000.00", "2026-12-23", null))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("PROCESSING_FEE_NOT_SETTLED"));

        // b) customer deactivated after shop approval -> 400 CUSTOMER_NOT_ACTIVE
        Customer cB = createCustomer("32");
        BusinessApplication appB = advanceToDisbursement(createApplication(cB.getId(), "FEE", StageStatus.PENDING), actor, "2026-12-23");
        appJdbc.update("UPDATE sn_business.customer SET status = 'INACTIVE', status_reason = 'Test deactivation' WHERE id = ?", cB.getId());
        postDisbursement(appB, actor, disbBody(appB.getVersion(), "50000.00", "2026-12-23", null))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("CUSTOMER_NOT_ACTIVE"));

        // c) active guarantor whose Aadhaar belongs to a blacklisted customer -> 400 GUARANTOR_BLACKLISTED
        Customer cC = createCustomer("33");
        Customer blacklisted = createCustomer("34");
        appJdbc.update("UPDATE sn_business.customer SET status = 'BLACKLISTED', status_reason = 'Test blacklist' WHERE id = ?", blacklisted.getId());
        BusinessApplication appC = advanceToDisbursement(createApplication(cC.getId(), "FEE", StageStatus.PENDING), actor, "2026-12-23");
        appJdbc.update(
            "INSERT INTO sn_business.guarantor (application_id, seq_no, customer_id, name, phone, aadhaar_number, relation, active, created_at, created_by) "
                + "VALUES (?, 1, NULL, 'Guarantor One', '9876511111', ?, 'FRIEND', 1, NOW(3), ?)",
            appC.getId(), blacklisted.getAadhaarNumber(), staff1.getId());
        postDisbursement(appC, actor, disbBody(appC.getVersion(), "50000.00", "2026-12-23", null))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("GUARANTOR_BLACKLISTED"));

        // d) e) f) amount above sanctioned, backdate past limit, proof file of the wrong category
        Customer cD = createCustomer("35");
        BusinessApplication appD = advanceToDisbursement(createApplication(cD.getId(), "FEE", StageStatus.PENDING), actor, "2026-12-21");
        postDisbursement(appD, overrideActor, disbBody(appD.getVersion(), "50000.01", "2026-12-23", null))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("DISBURSED_AMOUNT_EXCEEDS_SANCTIONED"));
        postDisbursement(appD, overrideActor, disbBody(appD.getVersion(), "50000.00", "2026-12-13", null))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].code").value("BACKDATE_EXCEEDED"));
        Long shopFileId = appJdbc.queryForObject(
            "SELECT id FROM sn_business.application_file WHERE application_id = ? AND applies_to = 'SHOP'", Long.class, appD.getId());
        postDisbursement(appD, overrideActor, disbBody(appD.getVersion(), "50000.00", "2026-12-23", shopFileId))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("DISBURSEMENT_PROOF_INVALID"));

        // g) happy path: lower amount with loan.override_terms, valid DISBURSEMENT proof, GST lines, receipt_date = paid_on
        appJdbc.update(
            "INSERT INTO sn_business.application_file (application_id, guarantor_id, applies_to, file_type, storage_key, file_name, content_type, size_bytes, original_size_bytes, sha256, uploaded_at, active, created_at, created_by) "
                + "VALUES (?, NULL, 'DISBURSEMENT', 'DISBURSEMENT_PROOF', 'k/proof.pdf', 'proof.pdf', 'application/pdf', 999, 999, 'def', NOW(3), 1, NOW(3), ?)",
            appD.getId(), staff1.getId());
        Long proofId = appJdbc.queryForObject(
            "SELECT id FROM sn_business.application_file WHERE application_id = ? AND applies_to = 'DISBURSEMENT'", Long.class, appD.getId());
        String disbJson = postDisbursement(appD, overrideActor, disbBody(appD.getVersion(), "40000.00", "2026-12-23", proofId))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("DISBURSED"))
            .andReturn().getResponse().getContentAsString();
        long loanId = objectMapper.readTree(disbJson).get("loanId").asLong();

        assertThat(new BigDecimal(appJdbc.queryForObject(
            "SELECT principal FROM sn_business.loan_account WHERE id = ?", String.class, loanId)))
            .isEqualByComparingTo("40000.00");
        assertThat(appJdbc.queryForObject(
            "SELECT proof_file_id FROM sn_business.disbursement WHERE application_id = ?", Long.class, appD.getId()))
            .isEqualTo(proofId);

        // CHARGE entry: 1130 D 2950.00 = 4030 C 2500.00 + 2200 C 450.00 (5% of 50000 + 18% GST)
        List<Map<String, Object>> chargeLines = appJdbc.queryForList(
            "SELECT la.code, jl.direction, jl.amount FROM sn_business.journal_line jl "
                + "JOIN sn_business.journal_entry je ON je.id = jl.entry_id "
                + "JOIN sn_core.ledger_account la ON la.id = jl.account_id "
                + "WHERE je.loan_id = ? AND je.entry_type = 'CHARGE' ORDER BY la.code", loanId);
        assertThat(chargeLines).extracting(r -> r.get("code") + ":" + r.get("direction") + ":" + new BigDecimal(r.get("amount").toString()).toPlainString())
            .containsExactly("1130:DEBIT:2950.00", "2200:CREDIT:450.00", "4030:CREDIT:2500.00");

        // Every journal entry of the loan balances
        List<Map<String, Object>> balance = appJdbc.queryForList(
            "SELECT je.id, SUM(CASE WHEN jl.direction = 'DEBIT' THEN jl.amount ELSE 0 END) AS d, "
                + "SUM(CASE WHEN jl.direction = 'CREDIT' THEN jl.amount ELSE 0 END) AS c "
                + "FROM sn_business.journal_entry je JOIN sn_business.journal_line jl ON jl.entry_id = je.id "
                + "WHERE je.loan_id = ? GROUP BY je.id", loanId);
        assertThat(balance).hasSize(3)
            .allSatisfy(r -> assertThat(new BigDecimal(r.get("d").toString())).isEqualByComparingTo(new BigDecimal(r.get("c").toString())));

        // Q3: fee paid on 2026-12-21, within the 3-day window -> receipt_date = paid_on
        Long receiptId = appJdbc.queryForObject(
            "SELECT receipt_id FROM sn_business.processing_fee WHERE application_id = ?", Long.class, appD.getId());
        assertThat(appJdbc.queryForObject(
            "SELECT receipt_date FROM sn_business.loan_receipt WHERE id = ?", LocalDate.class, receiptId))
            .isEqualTo(LocalDate.of(2026, 12, 21));

        // h) Q3 fallback: paid_on now outside the window (limit tightened to 1 day) -> receipt_date = disbursed_on
        Customer cH = createCustomer("36");
        BusinessApplication appH = advanceToDisbursement(createApplication(cH.getId(), "FEE", StageStatus.PENDING), actor, "2026-12-21");
        appJdbc.update("UPDATE sn_core.loan_product SET backdate_limit_days = 1 WHERE id = ?", blStdId);
        postDisbursement(appH, actor, disbBody(appH.getVersion(), "50000.00", "2026-12-23", null))
            .andExpect(status().isOk());
        Long receiptH = appJdbc.queryForObject(
            "SELECT receipt_id FROM sn_business.processing_fee WHERE application_id = ?", Long.class, appH.getId());
        assertThat(appJdbc.queryForObject(
            "SELECT receipt_date FROM sn_business.loan_receipt WHERE id = ?", LocalDate.class, receiptH))
            .isEqualTo(TODAY);
    }

    @Test // Review 2026-12-29: §10 zero fee -> no loan_charge / loan_receipt at disbursement
    void zeroFeeDisbursementPostsOnlyTheDisbursementEntry() throws Exception {
        Authentication overrideActor = fullActor(true);
        Customer c = createCustomer("37");
        BusinessApplication app = createApplication(c.getId(), "FEE", StageStatus.PENDING);
        mockMvc.perform(post("/api/business/applications/{id}/fee", app.getId())
                .with(authentication(overrideActor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":0,"action":"PAY","feePercent":0.0000,"amountPaid":0.00,"paidOn":"2026-12-23","paymentMode":"CASH"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("PAID"))
            .andExpect(jsonPath("$.totalDue").value(0));
        approveShop(app, overrideActor);
        BusinessApplication atDisb = applicationRepository.findById(app.getId()).orElseThrow();
        String json = postDisbursement(atDisb, overrideActor, disbBody(atDisb.getVersion(), "50000.00", "2026-12-23", null))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        long loanId = objectMapper.readTree(json).get("loanId").asLong();

        assertThat(appJdbc.queryForList(
            "SELECT entry_type FROM sn_business.journal_entry WHERE loan_id = ? ORDER BY id", String.class, loanId))
            .containsExactly("DISBURSEMENT");
        assertThat(appJdbc.queryForObject("SELECT COUNT(*) FROM sn_business.loan_charge WHERE loan_id = ?", Integer.class, loanId)).isZero();
        assertThat(appJdbc.queryForObject("SELECT COUNT(*) FROM sn_business.loan_receipt WHERE loan_id = ?", Integer.class, loanId)).isZero();
        Map<String, Object> feeRow = appJdbc.queryForMap(
            "SELECT charge_id, receipt_id FROM sn_business.processing_fee WHERE application_id = ?", app.getId());
        assertThat(feeRow.get("charge_id")).isNull();
        assertThat(feeRow.get("receipt_id")).isNull();
    }

    private Authentication fullActor(boolean withOverride) {
        Set<String> actions = new java.util.HashSet<>(Set.of(
            PipelinePermissions.PIPELINE_APPLICATION_VIEW,
            PipelinePermissions.PIPELINE_FEE_ACT,
            PipelinePermissions.PIPELINE_SHOP_VERIFICATION_ACT,
            PipelinePermissions.PIPELINE_DISBURSEMENT_ACT));
        Map<String, DataScope> scopes = new java.util.HashMap<>(Map.of(
            PipelinePermissions.PIPELINE_APPLICATION_VIEW, DataScope.ALL,
            PipelinePermissions.PIPELINE_FEE_ACT, DataScope.ALL,
            PipelinePermissions.PIPELINE_SHOP_VERIFICATION_ACT, DataScope.ALL,
            PipelinePermissions.PIPELINE_DISBURSEMENT_ACT, DataScope.ALL));
        if (withOverride) {
            actions.add(LoanPermissions.LOAN_OVERRIDE_TERMS);
            scopes.put(LoanPermissions.LOAN_OVERRIDE_TERMS, DataScope.ALL);
        }
        return auth(staff1.getId(), actions, scopes);
    }

    /** Pays the default fee on {@code paidOn} and approves the shop visit; returns the application at DISBURSEMENT. */
    private BusinessApplication advanceToDisbursement(BusinessApplication app, Authentication actor, String paidOn) throws Exception {
        String feeJson = mockMvc.perform(get("/api/business/applications/{id}/fee", app.getId())
                .with(authentication(actor)))
            .andExpect(status().isOk())
            .andReturn().getResponse().getContentAsString();
        BigDecimal totalDue = objectMapper.readTree(feeJson).get("totalDue").decimalValue();
        mockMvc.perform(post("/api/business/applications/{id}/fee", app.getId())
                .with(authentication(actor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":%d,"action":"PAY","amountPaid":%s,"paidOn":"%s","paymentMode":"CASH"}
                    """.formatted(app.getVersion(), totalDue, paidOn)))
            .andExpect(status().isOk());
        approveShop(app, actor);
        return applicationRepository.findById(app.getId()).orElseThrow();
    }

    private void approveShop(BusinessApplication app, Authentication actor) throws Exception {
        appJdbc.update(
            "INSERT INTO sn_business.application_file (application_id, guarantor_id, applies_to, file_type, storage_key, file_name, content_type, size_bytes, original_size_bytes, sha256, uploaded_at, active, created_at, created_by) "
                + "VALUES (?, NULL, 'SHOP', 'SHOP_FRONT', ?, 'shop.jpg', 'image/jpeg', 1234, 1234, 'abc', NOW(3), 1, NOW(3), ?)",
            app.getId(), "k/shop-" + app.getId() + ".jpg", staff1.getId());
        BusinessApplication atShop = applicationRepository.findById(app.getId()).orElseThrow();
        mockMvc.perform(post("/api/business/applications/{id}/shop-verification", app.getId())
                .with(authentication(actor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":%d,"addressVerified":true,"activityVerified":true,"existenceVerified":true,"result":"APPROVED","remarks":"Shop verified"}
                    """.formatted(atShop.getVersion())))
            .andExpect(status().isOk());
    }

    private org.springframework.test.web.servlet.ResultActions postDisbursement(
        BusinessApplication app, Authentication actor, String body) throws Exception {
        return mockMvc.perform(post("/api/business/applications/{id}/disbursement", app.getId())
            .with(authentication(actor))
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
    }

    private String disbBody(long version, String amount, String disbursedOn, Long proofFileId) {
        return """
            {"version":%d,"disbursedAmount":%s,"disbursedOn":"%s","mode":"BANK_TRANSFER","reference":"UTR-%d","collectionAgentUserId":%d%s}
            """.formatted(version, amount, disbursedOn, version, agent1.getId(),
            proofFileId == null ? "" : ",\"proofFileId\":" + proofFileId);
    }

    private Customer createCustomer(String suffix) {
        Customer c = new Customer();
        c.setCustomerNumber("B01/26-27/C00" + suffix);
        c.setName("Test Borrower " + suffix);
        c.setPhone("98765000" + String.format("%2s", suffix).replace(' ', '0'));
        c.setAadhaarNumber("9999777766" + String.format("%2s", suffix).replace(' ', '0'));
        c.setBranchId(branch1.getId());
        c.setGender(Gender.MALE);
        c.setMaritalStatus(MaritalStatus.MARRIED);
        c.setDateOfBirth(LocalDate.of(1990, 5, 10));
        c.setAddress("12 MG Road");
        c.setStatus(CustomerStatus.ACTIVE);
        return customerRepository.saveAndFlush(c);
    }

    private BusinessApplication createApplication(String stage, StageStatus stageStatus) {
        return createApplication(customer.getId(), stage, stageStatus);
    }

    private BusinessApplication createApplication(Long customerId, String stage, StageStatus stageStatus) {
        BusinessApplication app = new BusinessApplication();
        app.setApplicationNumber("B01/26-27/A" + System.nanoTime() % 100000);
        app.setCustomerId(customerId);
        app.setBranchId(branch1.getId());
        app.setProductId(blStdId);
        app.setRequestedAmount(new BigDecimal("50000.00"));
        app.setSanctionedAmount(new BigDecimal("50000.00"));
        app.setInterestRate(new BigDecimal("1.5000"));
        app.setRateBasis(RateBasis.MONTHLY);
        app.setInterestMethod(InterestMethod.FLAT);
        app.setRepaymentFrequency(RepaymentFrequency.DAILY);
        app.setTenureMonths(12);
        app.setTermsAccepted(true);
        app.setCurrentStage(stage);
        app.setStageStatus(stageStatus);
        app.setStatus(ApplicationStatus.IN_PROGRESS);
        app.setAppliedOn(TODAY);
        return applicationRepository.saveAndFlush(app);
    }

    private User createUser(String username, String first, String last) {
        UserLogin login = new UserLogin();
        login.setUsername(username);
        login.setPasswordHash("not-used-in-test");
        login.setActive(true);
        login = userLoginRepository.saveAndFlush(login);

        User user = new User();
        user.setLoginId(login.getId());
        user.setFirstName(first);
        user.setLastName(last);
        user.setActive(true);
        return userRepository.saveAndFlush(user);
    }

    private void assignBranch(Long userId, Long branchId) {
        UserBranch ub = new UserBranch();
        ub.setUserId(userId);
        ub.setBranchId(branchId);
        userBranchRepository.saveAndFlush(ub);
    }

    private Authentication auth(Long userId, Set<String> actions, Map<String, DataScope> scopes) {
        return auth(userId, actions, scopes, Set.of(branch1.getId()));
    }

    private Authentication auth(
        Long userId,
        Set<String> actions,
        Map<String, DataScope> scopes,
        Set<Long> branchIds
    ) {
        CurrentUser principal = new CurrentUser(
            userId,
            "user" + userId,
            "User " + userId,
            LoanType.BUSINESS,
            branchIds,
            scopes
        );
        List<SimpleGrantedAuthority> authorities = actions.stream()
            .map(SimpleGrantedAuthority::new)
            .toList();
        return new UsernamePasswordAuthenticationToken(principal, null, authorities);
    }

    private void cleanAll() {
        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        jdbc.update("DELETE FROM sn_business.disbursement");
        jdbc.update("DELETE FROM sn_business.shop_verification");
        jdbc.update("DELETE FROM sn_business.processing_fee");
        jdbc.update("DELETE FROM sn_business.agent_loan_assignment");
        jdbc.update("DELETE FROM sn_business.loan_allocation");
        jdbc.update("DELETE FROM sn_business.loan_receipt");
        jdbc.update("DELETE FROM sn_business.loan_charge");
        jdbc.update("DELETE FROM sn_business.loan_installment");
        jdbc.update("DELETE FROM sn_business.journal_line");
        jdbc.update("DELETE FROM sn_business.journal_entry");
        jdbc.update("DELETE FROM sn_business.loan_status_history");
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
        jdbc.update("DELETE FROM sn_core.user_branch");
        jdbc.update("DELETE FROM sn_core.user_role");
        jdbc.update("DELETE FROM sn_core.role_permission WHERE role_id IN (SELECT id FROM sn_core.roles WHERE code = 'T35_AGENT')");
        jdbc.update("DELETE FROM sn_core.roles WHERE code = 'T35_AGENT'");
        jdbc.update("DELETE FROM sn_core.users WHERE id <> ?", SystemUser.ID);
        jdbc.update("DELETE FROM sn_core.user_login WHERE id <> ?", SystemUser.ID);
        jdbc.update("DELETE FROM sn_core.branch");
        jdbc.update("DELETE FROM sn_core.region");
        jdbc.update("DELETE FROM sn_core.state");
    }
}
