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

        Integer journalCount = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_business.journal_entry WHERE loan_id = ?", Integer.class, loanId);
        assertThat(journalCount).isEqualTo(3); // DISBURSEMENT + fee CHARGE + fee RECEIPT

        Long linkedChargeId = appJdbc.queryForObject(
            "SELECT charge_id FROM sn_business.processing_fee WHERE application_id = ?", Long.class, app.getId());
        Long linkedReceiptId = appJdbc.queryForObject(
            "SELECT receipt_id FROM sn_business.processing_fee WHERE application_id = ?", Long.class, app.getId());
        assertThat(linkedChargeId).isNotNull();
        assertThat(linkedReceiptId).isNotNull();

        Integer agentCount = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_business.agent_loan_assignment WHERE loan_id = ? AND agent_user_id = ? AND end_date IS NULL",
            Integer.class, loanId, agent1.getId());
        assertThat(agentCount).isEqualTo(1);

        // I11c: double disbursement attempt -> 409
        BusinessApplication afterDisb = applicationRepository.findById(app.getId()).orElseThrow();
        mockMvc.perform(post("/api/business/applications/{id}/disbursement", app.getId())
                .with(authentication(allActor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":%d,"disbursedAmount":50000.00,"disbursedOn":"2026-12-23","mode":"BANK_TRANSFER","collectionAgentUserId":%d}
                    """.formatted(afterDisb.getVersion(), agent1.getId())))
            .andExpect(status().isConflict());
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
        CurrentUser principal = new CurrentUser(
            userId,
            "user" + userId,
            "User " + userId,
            LoanType.BUSINESS,
            Set.of(branch1.getId()),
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
