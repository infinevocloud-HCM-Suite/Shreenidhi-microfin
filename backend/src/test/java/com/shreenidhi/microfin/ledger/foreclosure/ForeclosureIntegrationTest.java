package com.shreenidhi.microfin.ledger.foreclosure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.business.agents.domain.AgentLoanAssignment;
import com.shreenidhi.microfin.business.agents.domain.AgentLoanAssignmentRepository;
import com.shreenidhi.microfin.business.agents.domain.AssignmentKind;
import com.shreenidhi.microfin.business.customers.TestCustomers;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.AccessAuthentications;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.accounts.api.AccountCode;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.audit.domain.AuditLog;
import com.shreenidhi.microfin.core.audit.domain.AuditLogRepository;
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
import com.shreenidhi.microfin.core.products.domain.LoanProductRepository;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.ForeclosureStatus;
import com.shreenidhi.microfin.ledger.domain.InstallmentStatus;
import com.shreenidhi.microfin.ledger.domain.InterestMethod;
import com.shreenidhi.microfin.ledger.domain.JournalEntryType;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import com.shreenidhi.microfin.ledger.domain.RepaymentFrequency;
import com.shreenidhi.microfin.ledger.domain.business.BusinessForeclosure;
import com.shreenidhi.microfin.ledger.domain.business.BusinessForeclosureRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAllocation;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAllocationRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanCharge;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanChargeRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallment;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanStatusHistory;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanStatusHistoryRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupForeclosure;
import com.shreenidhi.microfin.ledger.domain.group.GroupForeclosureRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccount;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanChargeRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanInstallment;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanReceiptRepository;
import com.shreenidhi.microfin.ledger.journal.JournalService;
import com.shreenidhi.microfin.ledger.journal.api.TrialBalance;
import com.shreenidhi.microfin.ledger.penalty.PenaltyService;
import com.shreenidhi.microfin.ledger.posting.CollectionPermissions;
import com.shreenidhi.microfin.ledger.status.LoanStatusPermissions;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Integration tests I1–I18 for T-12 foreclosure preview, approval, override, settlement, and scopes. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, ForeclosureIntegrationTest.MutableClockConfig.class})
@ActiveProfiles("test")
class ForeclosureIntegrationTest {

    static class MutableClock extends Clock {
        private final AtomicReference<Instant> current =
            new AtomicReference<>(Instant.parse("2026-04-11T05:00:00Z"));

        void setDate(LocalDate date) {
            current.set(date.atTime(10, 30).atZone(AppTime.IST).toInstant());
        }

        @Override
        public ZoneId getZone() {
            return AppTime.IST;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current.get();
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class MutableClockConfig {
        @Bean
        @Primary
        MutableClock testForeclosureClock() {
            return new MutableClock();
        }
    }

    private static final LocalDate DISBURSED_ON = LocalDate.of(2026, 1, 1);
    private static final LocalDate QUOTE_DATE = DISBURSED_ON.plusDays(100); // 2026-04-11 (10d into period 4 of 30)

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired MySQLContainer mysqlContainer;
    @Autowired JdbcTemplate appJdbc;
    @Autowired MutableClock clock;

    @Autowired StateRepository stateRepository;
    @Autowired RegionRepository regionRepository;
    @Autowired BranchRepository branchRepository;
    @Autowired UserLoginRepository userLoginRepository;
    @Autowired UserRepository userRepository;
    @Autowired UserBranchRepository userBranchRepository;
    @Autowired LoanProductRepository loanProductRepository;
    @Autowired AgentLoanAssignmentRepository assignmentRepository;
    @Autowired JournalService journalService;
    @Autowired PenaltyService penaltyService;
    @Autowired AuditLogRepository auditLogRepository;
    @Autowired TransactionTemplate transactionTemplate;

    @Autowired BusinessLoanAccountRepository bizAccountRepo;
    @Autowired BusinessLoanInstallmentRepository bizInstRepo;
    @Autowired BusinessLoanChargeRepository bizChargeRepo;
    @Autowired BusinessLoanAllocationRepository bizAllocRepo;
    @Autowired BusinessLoanStatusHistoryRepository bizHistoryRepo;
    @Autowired BusinessForeclosureRepository bizFclRepo;

    @Autowired GroupLoanAccountRepository grpAccountRepo;
    @Autowired GroupLoanInstallmentRepository grpInstRepo;
    @Autowired GroupLoanChargeRepository grpChargeRepo;
    @Autowired GroupLoanReceiptRepository grpReceiptRepo;
    @Autowired GroupForeclosureRepository grpFclRepo;

    private Long branchId;
    private Long otherBranchId;
    private Long agentId;
    private Long otherAgentId;
    private Long managerId;
    private Long adminId;
    private Long businessLoanId;
    private Long unassignedLoanId;
    private Long otherBranchLoanId;
    private Long groupLoanId;
    private Long blProdId;
    private Long glProdId;

    @BeforeEach
    void setUp() {
        clock.setDate(QUOTE_DATE);
        JobActor.set(SystemUser.ID);
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        migrateJdbc.update("DELETE FROM sn_business.agent_loan_assignment");
        for (String schema : List.of("sn_business", "sn_group")) {
            migrateJdbc.update("DELETE FROM " + schema + ".foreclosure");
            migrateJdbc.update("DELETE FROM " + schema + ".receipt_reversal_request");
            migrateJdbc.update("DELETE FROM " + schema + ".journal_line");
            migrateJdbc.update("DELETE FROM " + schema + ".journal_entry WHERE reversal_of_entry_id IS NOT NULL");
            migrateJdbc.update("DELETE FROM " + schema + ".journal_entry");
            migrateJdbc.update("DELETE FROM " + schema + ".loan_allocation");
            migrateJdbc.update("DELETE FROM " + schema + ".loan_receipt WHERE reverses_receipt_id IS NOT NULL");
            migrateJdbc.update("DELETE FROM " + schema + ".loan_receipt");
            migrateJdbc.update("DELETE FROM " + schema + ".cash_handover");
            migrateJdbc.update("DELETE FROM " + schema + ".loan_charge WHERE reverses_charge_id IS NOT NULL");
            migrateJdbc.update("DELETE FROM " + schema + ".loan_charge");
            migrateJdbc.update("DELETE FROM " + schema + ".loan_installment");
            migrateJdbc.update("DELETE FROM " + schema + ".loan_status_history");
            migrateJdbc.update("DELETE FROM " + schema + ".loan_account");
        }
        migrateJdbc.update("DELETE FROM sn_business.customer_file");
        migrateJdbc.update("DELETE FROM sn_business.customer");
        migrateJdbc.update("DELETE FROM sn_core.audit_log");
        migrateJdbc.update("DELETE FROM sn_core.number_sequence");
        migrateJdbc.update("DELETE FROM sn_core.user_branch");
        migrateJdbc.update("DELETE FROM sn_core.users WHERE id > 1");
        migrateJdbc.update("DELETE FROM sn_core.user_login WHERE id > 1");
        migrateJdbc.update("DELETE FROM sn_core.branch");
        migrateJdbc.update("DELETE FROM sn_core.region");
        migrateJdbc.update("DELETE FROM sn_core.state");

        State state = new State();
        state.setCode("KA");
        state.setName("Karnataka");
        state.setActive(true);
        state = stateRepository.save(state);

        Region region = new Region();
        region.setStateId(state.getId());
        region.setCode("BLR");
        region.setName("Bengaluru");
        region.setActive(true);
        region = regionRepository.save(region);

        Branch b1 = new Branch();
        b1.setRegionId(region.getId());
        b1.setCode("B001");
        b1.setName("Main Branch");
        b1.setLoanType(RoleLoanType.BOTH);
        b1.setActive(true);
        branchId = branchRepository.save(b1).getId();

        Branch b2 = new Branch();
        b2.setRegionId(region.getId());
        b2.setCode("B002");
        b2.setName("North Branch");
        b2.setLoanType(RoleLoanType.BOTH);
        b2.setActive(true);
        otherBranchId = branchRepository.save(b2).getId();

        agentId = createStaff("agent1", "Field Agent", branchId);
        otherAgentId = createStaff("agent2", "Other Agent", branchId);
        managerId = createStaff("mgr1", "Branch Manager", branchId);
        adminId = 1L;

        blProdId = loanProductRepository.findAll().stream()
            .filter(p -> p.getLoanType() == LoanType.BUSINESS).findFirst().orElseThrow().getId();
        glProdId = loanProductRepository.findAll().stream()
            .filter(p -> p.getLoanType() == LoanType.GROUP).findFirst().orElseThrow().getId();

        businessLoanId = createBusinessLoan(4101L, "B001/25-26/00101", branchId, true);
        assignLoan(businessLoanId, agentId);
        unassignedLoanId = createBusinessLoan(4102L, "B001/25-26/00102", branchId, true);
        assignLoan(unassignedLoanId, otherAgentId);
        otherBranchLoanId = createBusinessLoan(4103L, "B002/25-26/00103", otherBranchId, true);
        groupLoanId = createGroupLoan(4201L, "G001/25-26/00201", branchId);
    }

    @AfterEach
    void tearDown() {
        JobActor.clear();
    }

    @Test // I1
    void allNineEndpointsEnforceAuthorityBeforeValidation() throws Exception {
        Authentication noActions = auth(agentId, LoanType.BUSINESS, Set.of(branchId), Map.of());
        mockMvc.perform(get("/api/loans/{id}/foreclosure/preview", businessLoanId).with(authentication(noActions)))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/loans/{id}/foreclosures", businessLoanId).with(authentication(noActions)))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/loans/{id}/foreclosures", businessLoanId).with(authentication(noActions))
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/foreclosures").with(authentication(noActions)))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/foreclosures/{id}", 1L).with(authentication(noActions)))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/foreclosures/{id}/approve", 1L).with(authentication(noActions))
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/foreclosures/{id}/reject", 1L).with(authentication(noActions))
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/foreclosures/{id}/withdraw", 1L).with(authentication(noActions)))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/foreclosures/{id}/settle", 1L).with(authentication(noActions))
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isForbidden());
    }

    @Test // I2, I3 (both business OWN and group)
    void previewAndRequestWorkAcrossSchemasWithScopeAndStaleChecks() throws Exception {
        Authentication agentOwn = auth(agentId, LoanType.BUSINESS, Set.of(branchId), Map.of(
            ForeclosurePermissions.FORECLOSURE_REQUEST, DataScope.OWN,
            ForeclosurePermissions.FORECLOSURE_VIEW, DataScope.OWN
        ));

        // I2: Unassigned loan -> 404
        mockMvc.perform(get("/api/loans/{id}/foreclosure/preview", unassignedLoanId).with(authentication(agentOwn)))
            .andExpect(status().isNotFound());

        // I2: Assigned business loan matches U1 worked example (9066.67, rebate 1733.33)
        mockMvc.perform(get("/api/loans/{id}/foreclosure/preview", businessLoanId).with(authentication(agentOwn)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.principalOutstanding").value(9000.0))
            .andExpect(jsonPath("$.interestRunningPeriodEarned").value(66.67))
            .andExpect(jsonPath("$.unearnedInterest").value(1733.33))
            .andExpect(jsonPath("$.rebate").value(1733.33))
            .andExpect(jsonPath("$.settlementAmount").value(9066.67));

        // I3: Wrong expectedSettlement -> 409 FORECLOSURE_AMOUNT_CHANGED with $.current
        mockMvc.perform(post("/api/loans/{id}/foreclosures", businessLoanId).with(authentication(agentOwn))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedSettlement": 9000.00, "remarks": "stale preview"}
                    """))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("FORECLOSURE_AMOUNT_CHANGED"))
            .andExpect(jsonPath("$.current.settlementAmount").value(9066.67));

        // I3: Valid request -> 201 REQUESTED
        mockMvc.perform(post("/api/loans/{id}/foreclosures", businessLoanId).with(authentication(agentOwn))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedSettlement": 9066.67, "remarks": "Borrower closing early"}
                    """))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("REQUESTED"))
            .andExpect(jsonPath("$.rebateAmount").value(1733.33))
            .andExpect(jsonPath("$.settlementAmount").value(9066.67));

        // I3: Second request while open -> 409 FORECLOSURE_ALREADY_OPEN
        mockMvc.perform(post("/api/loans/{id}/foreclosures", businessLoanId).with(authentication(agentOwn))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedSettlement": 9066.67, "remarks": "Duplicate ask"}
                    """))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("FORECLOSURE_ALREADY_OPEN"));

        // I2 + I3 in sn_group
        Authentication grpAuth = auth(managerId, LoanType.GROUP, Set.of(branchId), Map.of(
            ForeclosurePermissions.FORECLOSURE_REQUEST, DataScope.BRANCH
        ));
        mockMvc.perform(get("/api/loans/{id}/foreclosure/preview", groupLoanId).with(authentication(grpAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.settlementAmount").value(9066.67));

        mockMvc.perform(post("/api/loans/{id}/foreclosures", groupLoanId).with(authentication(grpAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedSettlement": 9066.67, "remarks": "Group borrower early close"}
                    """))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("REQUESTED"));
    }

    @Test // I4, I5, I6
    void approveOverrideValidationAndSelfApprovalRules() throws Exception {
        long fclId = requestBusinessForeclosure(agentId, "9066.67");

        // I5: override without foreclosure.rebate.override -> 403
        Authentication managerNoOverride = auth(managerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
            ForeclosurePermissions.FORECLOSURE_APPROVE, DataScope.BRANCH
        ));
        mockMvc.perform(post("/api/foreclosures/{id}/approve", fclId).with(authentication(managerNoOverride))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedSettlement": 9800.00, "rebateAmount": 1000.00, "overrideReason": "Partial waiver agreed"}
                    """))
            .andExpect(status().isForbidden());

        // I5: with override: > M -> 400 REBATE_OUT_OF_RANGE; short/missing reason -> 400 OVERRIDE_REASON_REQUIRED
        Authentication managerWithOverride = auth(managerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
            ForeclosurePermissions.FORECLOSURE_APPROVE, DataScope.BRANCH,
            ForeclosurePermissions.FORECLOSURE_REBATE_OVERRIDE, DataScope.BRANCH
        ));
        mockMvc.perform(post("/api/foreclosures/{id}/approve", fclId).with(authentication(managerWithOverride))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedSettlement": 9066.67, "rebateAmount": 1733.34, "overrideReason": "Over cap rebate test"}
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("REBATE_OUT_OF_RANGE"));

        mockMvc.perform(post("/api/foreclosures/{id}/approve", fclId).with(authentication(managerWithOverride))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedSettlement": 9800.00, "rebateAmount": 1000.00, "overrideReason": "short"}
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("OVERRIDE_REASON_REQUIRED"));

        // I4: Default approve (no override) by manager BRANCH -> 200 APPROVED, rebate = M
        mockMvc.perform(post("/api/foreclosures/{id}/approve", fclId).with(authentication(managerNoOverride))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedSettlement": 9066.67, "note": "Approved standard rebate"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("APPROVED"))
            .andExpect(jsonPath("$.approvedOn").value(QUOTE_DATE.toString()))
            .andExpect(jsonPath("$.rebateAmount").value(1733.33))
            .andExpect(jsonPath("$.rebateOverridden").value(false));

        // I5: Valid override on unassignedLoanId
        long fcl2 = requestLoan(otherAgentId, unassignedLoanId, "9066.67");
        mockMvc.perform(post("/api/foreclosures/{id}/approve", fcl2).with(authentication(managerWithOverride))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedSettlement": 9800.00, "rebateAmount": 1000.00, "overrideReason": "Reduced rebate agreed at branch"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.rebateOverridden").value(true))
            .andExpect(jsonPath("$.rebateComputed").value(1733.33))
            .andExpect(jsonPath("$.rebateAmount").value(1000.0));

        List<AuditLog> audits = auditLogRepository.findBySchemaNameAndTableNameAndRowIdOrderByAtAsc(
            "sn_business", "foreclosure", fcl2);
        assertThat(audits).anySatisfy(a -> {
            assertThat(a.getAction()).isEqualTo(AuditAction.UPDATE);
            assertThat(a.getAfterJson()).contains("1733.33").contains("1000.0");
        });

        // I6: Self-approval at BRANCH -> 403 FORECLOSURE_SELF_APPROVAL; ADMIN (ALL) -> 200 SELF-APPROVED: ...
        Authentication branchBoth = auth(otherAgentId, LoanType.BUSINESS, Set.of(branchId), Map.of(
            ForeclosurePermissions.FORECLOSURE_REQUEST, DataScope.BRANCH,
            ForeclosurePermissions.FORECLOSURE_APPROVE, DataScope.BRANCH
        ));
        long fclSelfBranch = requestLoan(otherAgentId, otherBranchLoanId == null ? unassignedLoanId : createExtraLoan(4109L, "B001/25-26/00109"), "9066.67");
        mockMvc.perform(post("/api/foreclosures/{id}/approve", fclSelfBranch).with(authentication(branchBoth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedSettlement": 9066.67, "note": "self attempt"}
                    """))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORECLOSURE_SELF_APPROVAL"));

        Authentication adminAll = auth(adminId, LoanType.BUSINESS, Set.of(branchId), Map.of(
            ForeclosurePermissions.FORECLOSURE_REQUEST, DataScope.ALL,
            ForeclosurePermissions.FORECLOSURE_APPROVE, DataScope.ALL
        ));
        long extraLoan = createExtraLoan(4110L, "B001/25-26/00110");
        long fclAdminSelf = requestLoan(adminId, extraLoan, "9066.67");
        mockMvc.perform(post("/api/foreclosures/{id}/approve", fclAdminSelf).with(authentication(adminAll))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedSettlement": 9066.67, "note": "admin direct"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("APPROVED"))
            .andExpect(jsonPath("$.decisionNote").value("SELF-APPROVED: admin direct"));
    }

    @Test // I7
    void rejectAndWithdrawReleaseUniqueKeyForNewRequest() throws Exception {
        Authentication agentAuth = auth(agentId, LoanType.BUSINESS, Set.of(branchId), Map.of(
            ForeclosurePermissions.FORECLOSURE_REQUEST, DataScope.OWN
        ));
        Authentication mgrAuth = auth(managerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
            ForeclosurePermissions.FORECLOSURE_APPROVE, DataScope.BRANCH
        ));

        long fcl1 = requestBusinessForeclosure(agentId, "9066.67");
        // Withdraw by non-requester -> 403
        mockMvc.perform(post("/api/foreclosures/{id}/withdraw", fcl1)
                .with(authentication(auth(otherAgentId, LoanType.BUSINESS, Set.of(branchId), Map.of(
                    ForeclosurePermissions.FORECLOSURE_REQUEST, DataScope.ALL)))))
            .andExpect(status().isForbidden());

        // Withdraw by requester -> REJECTED
        mockMvc.perform(post("/api/foreclosures/{id}/withdraw", fcl1).with(authentication(agentAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("REJECTED"))
            .andExpect(jsonPath("$.decisionNote").value("Withdrawn by requester"));

        // Second request succeeds now that uk_fcl_open_loan is NULL
        long fcl2 = requestBusinessForeclosure(agentId, "9066.67");
        // Reject requires note >= 10 chars
        mockMvc.perform(post("/api/foreclosures/{id}/reject", fcl2).with(authentication(mgrAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"note": "too short"}
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("DECISION_NOTE_REQUIRED"));

        mockMvc.perform(post("/api/foreclosures/{id}/reject", fcl2).with(authentication(mgrAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"note": "Borrower requested postponement"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("REJECTED"));

        // Third request also succeeds
        requestBusinessForeclosure(agentId, "9066.67");
    }

    @Test // I8, I12, I13, I14, I17, I18 (business + group)
    void settleEndToEndAccountingStatusAuditAndLocks() throws Exception {
        long fclId = requestBusinessForeclosure(agentId, "9066.67");
        approveBusinessForeclosure(fclId, managerId, "9066.67", null, null);

        Authentication settleAuth = auth(managerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
            ForeclosurePermissions.FORECLOSURE_SETTLE, DataScope.BRANCH,
            ForeclosurePermissions.FORECLOSURE_VIEW, DataScope.BRANCH,
            CollectionPermissions.COLLECTION_VIEW, DataScope.BRANCH,
            LoanStatusPermissions.LOAN_STATUS_VIEW, DataScope.BRANCH
        ));

        // Wrong amount -> 400 SETTLEMENT_AMOUNT_MISMATCH
        mockMvc.perform(post("/api/foreclosures/{id}/settle", fclId).with(authentication(settleAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId": "fcl-settle-0001", "amount": 9000.00, "mode": "CASH"}
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("SETTLEMENT_AMOUNT_MISMATCH"));

        // I8: Settle -> 201
        MvcResult settleRes = mockMvc.perform(post("/api/foreclosures/{id}/settle", fclId).with(authentication(settleAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId": "fcl-settle-0001", "amount": 9066.67, "mode": "CASH"}
                    """))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.foreclosure.status").value("SETTLED"))
            .andExpect(jsonPath("$.receipt.amount").value(9066.67))
            .andExpect(jsonPath("$.receipt.outstandingAfter").value(0.0))
            .andExpect(jsonPath("$.receipt.instalmentDueAfter").value(0.0))
            .andExpect(jsonPath("$.receipt.chargesDueAfter").value(0.0))
            .andExpect(jsonPath("$.receipt.foreclosure.foreclosureId").value(fclId))
            .andExpect(jsonPath("$.receipt.foreclosure.rebateAmount").value(1733.33))
            .andReturn();
        JsonNode root = objectMapper.readTree(settleRes.getResponse().getContentAsString());
        long receiptId = root.get("receipt").get("id").asLong();
        long chargeId = root.get("foreclosure").get("rebateChargeId").asLong();

        // Check DB state: REBATE charge, FORECLOSED loan, single history ACTIVE->FORECLOSED, cachedOutstanding 0, withheld balances
        BusinessLoanCharge rebateCharge = bizChargeRepo.findById(chargeId).orElseThrow();
        assertThat(rebateCharge.getChargeType()).isEqualTo(ChargeType.REBATE);
        assertThat(rebateCharge.getAmount()).isEqualByComparingTo("-1733.33");
        assertThat(rebateCharge.getPeriodKey()).isEqualTo("FCL-" + fclId);

        BusinessLoanAccount closedLoan = bizAccountRepo.findById(businessLoanId).orElseThrow();
        assertThat(closedLoan.getStatus()).isEqualTo(LoanStatus.FORECLOSED);
        assertThat(closedLoan.getClosedOn()).isEqualTo(QUOTE_DATE);
        assertThat(closedLoan.getCachedOutstanding()).isEqualByComparingTo("0.00");

        List<BusinessLoanStatusHistory> hist = bizHistoryRepo.findByLoanIdOrderByChangedAtDescIdDesc(businessLoanId);
        assertThat(hist).hasSize(1);
        assertThat(hist.get(0).getFromStatus()).isEqualTo(LoanStatus.ACTIVE);
        assertThat(hist.get(0).getToStatus()).isEqualTo(LoanStatus.FORECLOSED);

        List<BusinessLoanInstallment> insts = bizInstRepo.findByLoanIdOrderBySeqNo(businessLoanId);
        // Running inst 4 left with 133.33; insts 5..12 left with 200.00
        assertThat(insts.get(3).getAmountDue().subtract(insts.get(3).getPaidAmount()))
            .isEqualByComparingTo("133.33");
        for (int i = 4; i < 12; i++) {
            assertThat(insts.get(i).getAmountDue().subtract(insts.get(i).getPaidAmount()))
                .isEqualByComparingTo("200.00");
        }

        // I12: Trial balance nets 0 on LOAN_RECEIVABLE, PENALTY_RECEIVABLE, FEE_RECEIVABLE, UNEARNED_INTEREST
        // Wait: clear other test loans' disbursement entries so TB reflects only this loan, OR inspect per-loan nets + TB!
        TrialBalance tb = journalService.trialBalance(LoanType.BUSINESS, QUOTE_DATE);
        assertThat(tb.totalDebit()).isEqualByComparingTo(tb.totalCredit());
        // Direct check on this loan's net balances: earned interest = 3*200 (prior receipts weren't posted, 3 insts pre-marked paid with disbursement=12*200) -> Wait: in this fixture 12*200=2400 interest disbursed, inst 1-3 pre-paid; remaining 66.67 earned -> total interest earned from settlement = 66.67
        List<AccountCode> mustBeZeroForLoan = List.of(
            AccountCode.LOAN_RECEIVABLE, AccountCode.PENALTY_RECEIVABLE, AccountCode.FEE_RECEIVABLE, AccountCode.UNEARNED_INTEREST);
        assertThat(mustBeZeroForLoan).allSatisfy(code ->
            assertThat(loanAccountNet(LoanType.BUSINESS, businessLoanId, code)).isEqualByComparingTo("0.00"));
        assertThat(loanAccountCreditNet(LoanType.BUSINESS, businessLoanId, AccountCode.INTEREST_INCOME))
            .isEqualByComparingTo("66.67");

        // I13: Idempotent replay -> 200, single receipt & REBATE
        mockMvc.perform(post("/api/foreclosures/{id}/settle", fclId).with(authentication(settleAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId": "fcl-settle-0001", "amount": 9066.67, "mode": "CASH"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.receipt.replayed").value(true))
            .andExpect(jsonPath("$.receipt.id").value(receiptId));
        assertThat(bizChargeRepo.findByLoanIdOrderByChargedOnAscIdAsc(businessLoanId))
            .filteredOn(c -> c.getChargeType() == ChargeType.REBATE).hasSize(1);

        // I17: GET receipt shows foreclosure info
        mockMvc.perform(get("/api/receipts/{id}", receiptId).with(authentication(settleAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.foreclosure.foreclosureId").value(fclId))
            .andExpect(jsonPath("$.foreclosure.rebateAmount").value(1733.33));

        // I18: GET loan status shows FORECLOSED, outstanding 0.00, canRequestForeclosure = false
        mockMvc.perform(get("/api/loans/{id}/status", businessLoanId).with(authentication(settleAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("FORECLOSED"))
            .andExpect(jsonPath("$.outstanding").value(0.0))
            .andExpect(jsonPath("$.canRequestForeclosure").value(false));

        // I14: Normal receipt & write-off refused, penalty job skips FORECLOSED loan
        mockMvc.perform(post("/api/loans/{id}/receipts", businessLoanId)
                .with(authentication(auth(managerId, LoanType.BUSINESS, Set.of(branchId),
                    Map.of(CollectionPermissions.COLLECTION_RECORD, DataScope.BRANCH))))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId": "after-fcl-0001", "amount": 100.00, "mode": "CASH"}
                    """))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("LOAN_NOT_OPEN"));

        mockMvc.perform(post("/api/loans/{id}/write-off", businessLoanId)
                .with(authentication(auth(adminId, LoanType.BUSINESS, Set.of(branchId),
                    Map.of(LoanStatusPermissions.LOAN_WRITE_OFF, DataScope.ALL))))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedTotal": 100.00, "comment": "Attempt write off after foreclosure"}
                    """))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("LOAN_NOT_OPEN"));

        int chargesAdded = penaltyService.chargeLoan(LoanType.BUSINESS, businessLoanId, QUOTE_DATE.plusDays(40));
        assertThat(chargesAdded).isZero();

        // I8 in sn_group
        Authentication grpAuth = auth(managerId, LoanType.GROUP, Set.of(branchId), Map.of(
            ForeclosurePermissions.FORECLOSURE_REQUEST, DataScope.BRANCH,
            ForeclosurePermissions.FORECLOSURE_APPROVE, DataScope.BRANCH,
            ForeclosurePermissions.FORECLOSURE_SETTLE, DataScope.BRANCH
        ));
        MvcResult gReq = mockMvc.perform(post("/api/loans/{id}/foreclosures", groupLoanId).with(authentication(grpAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedSettlement": 9066.67, "remarks": "Group request"}
                    """))
            .andExpect(status().isCreated()).andReturn();
        long grpFclId = objectMapper.readTree(gReq.getResponse().getContentAsString()).get("id").asLong();
        mockMvc.perform(post("/api/foreclosures/{id}/approve", grpFclId)
                .with(authentication(auth(adminId, LoanType.GROUP, Set.of(branchId),
                    Map.of(ForeclosurePermissions.FORECLOSURE_APPROVE, DataScope.ALL))))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedSettlement": 9066.67}
                    """))
            .andExpect(status().isOk());
        mockMvc.perform(post("/api/foreclosures/{id}/settle", grpFclId).with(authentication(grpAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId": "grp-settle-0001", "amount": 9066.67, "mode": "CASH"}
                    """))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.foreclosure.status").value("SETTLED"));
        assertThat(grpAccountRepo.findById(groupLoanId).orElseThrow().getStatus()).isEqualTo(LoanStatus.FORECLOSED);
    }

    @Test // I9, I10, I11
    void zeroRebateSettleExpiryAndMidApprovalReceipt() throws Exception {
        // I9: Override rebate to 0 -> settle clears everything, NO REBATE charge, status FORECLOSED
        long fclZero = requestBusinessForeclosure(agentId, "9066.67");
        approveBusinessForeclosure(fclZero, managerId, "10800.00", "0.00", "Zero rebate full interest");

        Authentication settleAuth = auth(managerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
            ForeclosurePermissions.FORECLOSURE_SETTLE, DataScope.BRANCH,
            ForeclosurePermissions.FORECLOSURE_APPROVE, DataScope.BRANCH,
            CollectionPermissions.COLLECTION_RECORD, DataScope.BRANCH
        ));
        mockMvc.perform(post("/api/foreclosures/{id}/settle", fclZero).with(authentication(settleAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId": "fcl-zero-00001", "amount": 10800.00, "mode": "CASH"}
                    """))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.foreclosure.status").value("SETTLED"))
            .andExpect(jsonPath("$.foreclosure.rebateChargeId").isEmpty());
        assertThat(bizChargeRepo.findByLoanIdOrderByChargedOnAscIdAsc(businessLoanId))
            .noneMatch(c -> c.getChargeType() == ChargeType.REBATE);
        assertThat(bizAccountRepo.findById(businessLoanId).orElseThrow().getStatus()).isEqualTo(LoanStatus.FORECLOSED);

        // I10: Approval expires next day -> re-approve -> settle
        long fclExpire = requestLoan(otherAgentId, unassignedLoanId, "9066.67");
        approveBusinessForeclosure(fclExpire, managerId, "9066.67", null, null);
        clock.setDate(QUOTE_DATE.plusDays(1)); // next day: running earned = 200*11/30 = 73.33, settlement = 9073.33
        mockMvc.perform(post("/api/foreclosures/{id}/settle", fclExpire).with(authentication(settleAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId": "fcl-exp-000001", "amount": 9066.67, "mode": "CASH"}
                    """))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("FORECLOSURE_APPROVAL_EXPIRED"));

        mockMvc.perform(post("/api/foreclosures/{id}/approve", fclExpire).with(authentication(settleAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedSettlement": 9073.33, "note": "Re-approved today"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.approvedOn").value(QUOTE_DATE.plusDays(1).toString()));

        // I11: Normal receipt after approval -> 409 FORECLOSURE_AMOUNT_CHANGED on settle
        mockMvc.perform(post("/api/loans/{id}/receipts", unassignedLoanId).with(authentication(settleAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId": "mid-rcpt-00001", "amount": 100.00, "mode": "CASH"}
                    """))
            .andExpect(status().isCreated());

        mockMvc.perform(post("/api/foreclosures/{id}/settle", fclExpire).with(authentication(settleAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId": "fcl-exp-000002", "amount": 9073.33, "mode": "CASH"}
                    """))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("FORECLOSURE_AMOUNT_CHANGED"));
    }

    @Test // I15
    void concurrentSettleAllowsOnlyOneReceipt() throws Exception {
        long fclId = requestBusinessForeclosure(agentId, "9066.67");
        approveBusinessForeclosure(fclId, managerId, "9066.67", null, null);

        Authentication settleAuth = auth(managerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
            ForeclosurePermissions.FORECLOSURE_SETTLE, DataScope.BRANCH
        ));
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);

        Callable<Integer> task1 = () -> {
            ready.countDown();
            go.await();
            return mockMvc.perform(post("/api/foreclosures/{id}/settle", fclId).with(authentication(settleAuth))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                        {"requestId": "conc-settle-001", "amount": 9066.67, "mode": "CASH"}
                        """))
                .andReturn().getResponse().getStatus();
        };
        Callable<Integer> task2 = () -> {
            ready.countDown();
            go.await();
            return mockMvc.perform(post("/api/foreclosures/{id}/settle", fclId).with(authentication(settleAuth))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                        {"requestId": "conc-settle-002", "amount": 9066.67, "mode": "CASH"}
                        """))
                .andReturn().getResponse().getStatus();
        };

        Future<Integer> f1 = pool.submit(task1);
        Future<Integer> f2 = pool.submit(task2);
        ready.await();
        go.countDown();
        int s1 = f1.get();
        int s2 = f2.get();
        pool.shutdown();

        assertThat(List.of(s1, s2)).containsExactlyInAnyOrder(201, 409);
        Integer receiptCount = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_business.loan_receipt WHERE loan_id = ?", Integer.class, businessLoanId);
        assertThat(receiptCount).isEqualTo(1);
    }

    @Test // I16
    void listFiltersByBranchScopeAndStatusWithPaging() throws Exception {
        requestBusinessForeclosure(agentId, "9066.67");
        requestLoan(adminId, otherBranchLoanId, "9066.67");

        Authentication mgrBranch = auth(managerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
            ForeclosurePermissions.FORECLOSURE_VIEW, DataScope.BRANCH
        ));
        mockMvc.perform(get("/api/foreclosures").with(authentication(mgrBranch)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.content[0].loanId").value(businessLoanId));

        mockMvc.perform(get("/api/foreclosures?status=SETTLED&page=0&size=10").with(authentication(mgrBranch)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(0));

        mockMvc.perform(get("/api/foreclosures?status=BAD").with(authentication(mgrBranch)))
            .andExpect(status().isBadRequest());
    }

    private long requestBusinessForeclosure(Long userId, String expected) throws Exception {
        return requestLoan(userId, businessLoanId, expected);
    }

    private long requestLoan(Long userId, Long loanId, String expected) throws Exception {
        Authentication a = auth(userId, LoanType.BUSINESS, Set.of(branchId, otherBranchId),
            Map.of(ForeclosurePermissions.FORECLOSURE_REQUEST, DataScope.ALL));
        MvcResult res = mockMvc.perform(post("/api/loans/{id}/foreclosures", loanId).with(authentication(a))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedSettlement": %s, "remarks": "Test request"}
                    """.formatted(expected)))
            .andExpect(status().isCreated())
            .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString()).get("id").asLong();
    }

    private void approveBusinessForeclosure(
        long fclId, Long userId, String expected, String overrideRebate, String overrideReason
    ) throws Exception {
        Authentication a = auth(userId, LoanType.BUSINESS, Set.of(branchId, otherBranchId), Map.of(
            ForeclosurePermissions.FORECLOSURE_APPROVE, DataScope.ALL,
            ForeclosurePermissions.FORECLOSURE_REBATE_OVERRIDE, DataScope.ALL
        ));
        String body = overrideRebate == null
            ? """
              {"expectedSettlement": %s, "note": "Approved"}
              """.formatted(expected)
            : """
              {"expectedSettlement": %s, "rebateAmount": %s, "overrideReason": "%s"}
              """.formatted(expected, overrideRebate, overrideReason);
        mockMvc.perform(post("/api/foreclosures/{id}/approve", fclId).with(authentication(a))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isOk());
    }

    private BigDecimal loanAccountNet(LoanType type, Long loanId, AccountCode code) {
        String schema = type == LoanType.BUSINESS ? "sn_business" : "sn_group";
        BigDecimal net = appJdbc.queryForObject("""
            SELECT COALESCE(SUM(CASE WHEN jl.direction = 'DEBIT' THEN jl.amount ELSE -jl.amount END), 0)
            FROM %s.journal_line jl
            JOIN %s.journal_entry je ON je.id = jl.entry_id
            JOIN sn_core.ledger_account la ON la.id = jl.account_id
            WHERE je.loan_id = ? AND la.code = ?
            """.formatted(schema, schema), BigDecimal.class, loanId, code.code());
        return net == null ? BigDecimal.ZERO : net;
    }

    private BigDecimal loanAccountCreditNet(LoanType type, Long loanId, AccountCode code) {
        return loanAccountNet(type, loanId, code).negate();
    }

    private Long createStaff(String username, String name, Long bId) {
        UserLogin login = new UserLogin();
        login.setUsername(username);
        login.setPasswordHash("$2a$10$dummyhashfordevtestingonly00000000000000000000000000");
        login.setMustResetPassword(false);
        login.setActive(true);
        login = userLoginRepository.saveAndFlush(login);

        User u = new User();
        u.setLoginId(login.getId());
        u.setFirstName(name);
        u.setLastName("User");
        u.setActive(true);
        u = userRepository.saveAndFlush(u);

        UserBranch ub = new UserBranch();
        ub.setUserId(u.getId());
        ub.setBranchId(bId);
        ub.setPrimaryBranch(true);
        userBranchRepository.saveAndFlush(ub);
        return u.getId();
    }

    private Long createExtraLoan(long appId, String loanNumber) {
        return createBusinessLoan(appId, loanNumber, branchId, true);
    }

    private Long createBusinessLoan(long appId, String loanNumber, Long bId, boolean seedDisbursement) {
        long borrowerId = TestCustomers.insert(appJdbc, bId);
        return transactionTemplate.execute(status -> {
            BusinessLoanAccount loan = new BusinessLoanAccount();
            loan.setApplicationId(appId);
            loan.setLoanNumber(loanNumber);
            loan.setBorrowerId(borrowerId);
            loan.setBranchId(bId);
            loan.setProductId(blProdId);
            loan.setPrincipal(new BigDecimal("12000.00"));
            loan.setInterestRate(new BigDecimal("2.0000"));
            loan.setRateBasis(RateBasis.MONTHLY);
            loan.setInterestMethod(InterestMethod.FLAT);
            loan.setTenureMonths(12);
            loan.setRepaymentFrequency(RepaymentFrequency.MONTHLY);
            loan.setTotalInterest(new BigDecimal("2400.00"));
            loan.setTotalReceivable(new BigDecimal("14400.00"));
            loan.setInstalmentAmount(new BigDecimal("1200.00"));
            loan.setInstalmentCount(12);
            loan.setDisbursedOn(DISBURSED_ON);
            loan.setStartDate(DISBURSED_ON.plusDays(30));
            loan.setEndDate(DISBURSED_ON.plusDays(360));
            loan.setStatus(LoanStatus.ACTIVE);
            loan.setStatusChangedAt(LocalDateTime.of(2026, 1, 1, 10, 0));
            loan.setCachedOutstanding(new BigDecimal("10800.00"));
            loan = bizAccountRepo.saveAndFlush(loan);

            for (int seq = 1; seq <= 12; seq++) {
                BusinessLoanInstallment inst = new BusinessLoanInstallment();
                inst.setLoanId(loan.getId());
                inst.setSeqNo(seq);
                inst.setDueDate(DISBURSED_ON.plusDays(seq * 30L));
                inst.setPrincipalDue(new BigDecimal("1000.00"));
                inst.setInterestDue(new BigDecimal("200.00"));
                inst.setAmountDue(new BigDecimal("1200.00"));
                if (seq <= 3) {
                    inst.setPaidAmount(new BigDecimal("1200.00"));
                    inst.setPaidOn(DISBURSED_ON.plusDays(seq * 30L));
                    inst.setStatus(InstallmentStatus.PAID);
                } else {
                    inst.setPaidAmount(BigDecimal.ZERO);
                    inst.setStatus(InstallmentStatus.PENDING);
                }
                bizInstRepo.save(inst);
            }
            if (seedDisbursement) {
                // Disbursed remaining 9*1000 principal + 9*200 interest = 9000 + 1800 so loan journal starts clean for settle!
                journalService.postDisbursement(
                    LoanType.BUSINESS,
                    loan.getId(),
                    new BigDecimal("9000.00"),
                    new BigDecimal("1800.00"),
                    PaymentMode.CASH,
                    DISBURSED_ON,
                    "DISB-" + loan.getId()
                );
            }
            return loan.getId();
        });
    }

    private Long createGroupLoan(long appId, String loanNumber, Long bId) {
        return transactionTemplate.execute(status -> {
            GroupLoanAccount loan = new GroupLoanAccount();
            loan.setApplicationId(appId);
            loan.setLoanNumber(loanNumber);
            loan.setBorrowerId(1L);
            loan.setBranchId(bId);
            loan.setProductId(glProdId);
            loan.setPrincipal(new BigDecimal("12000.00"));
            loan.setInterestRate(new BigDecimal("2.0000"));
            loan.setRateBasis(RateBasis.MONTHLY);
            loan.setInterestMethod(InterestMethod.FLAT);
            loan.setTenureMonths(12);
            loan.setRepaymentFrequency(RepaymentFrequency.MONTHLY);
            loan.setTotalInterest(new BigDecimal("2400.00"));
            loan.setTotalReceivable(new BigDecimal("14400.00"));
            loan.setInstalmentAmount(new BigDecimal("1200.00"));
            loan.setInstalmentCount(12);
            loan.setDisbursedOn(DISBURSED_ON);
            loan.setStartDate(DISBURSED_ON.plusDays(30));
            loan.setEndDate(DISBURSED_ON.plusDays(360));
            loan.setStatus(LoanStatus.ACTIVE);
            loan.setStatusChangedAt(LocalDateTime.of(2026, 1, 1, 10, 0));
            loan.setCachedOutstanding(new BigDecimal("10800.00"));
            loan = grpAccountRepo.saveAndFlush(loan);

            for (int seq = 1; seq <= 12; seq++) {
                GroupLoanInstallment inst = new GroupLoanInstallment();
                inst.setLoanId(loan.getId());
                inst.setSeqNo(seq);
                inst.setDueDate(DISBURSED_ON.plusDays(seq * 30L));
                inst.setPrincipalDue(new BigDecimal("1000.00"));
                inst.setInterestDue(new BigDecimal("200.00"));
                inst.setAmountDue(new BigDecimal("1200.00"));
                if (seq <= 3) {
                    inst.setPaidAmount(new BigDecimal("1200.00"));
                    inst.setPaidOn(DISBURSED_ON.plusDays(seq * 30L));
                    inst.setStatus(InstallmentStatus.PAID);
                } else {
                    inst.setPaidAmount(BigDecimal.ZERO);
                    inst.setStatus(InstallmentStatus.PENDING);
                }
                grpInstRepo.save(inst);
            }
            journalService.postDisbursement(
                LoanType.GROUP,
                loan.getId(),
                new BigDecimal("9000.00"),
                new BigDecimal("1800.00"),
                PaymentMode.CASH,
                DISBURSED_ON,
                "DISB-G-" + loan.getId()
            );
            return loan.getId();
        });
    }

    private void assignLoan(Long loanId, Long userId) {
        AgentLoanAssignment a = new AgentLoanAssignment();
        a.setLoanId(loanId);
        a.setAgentUserId(userId);
        a.setKind(AssignmentKind.PERMANENT);
        a.setStartDate(DISBURSED_ON);
        a.setReason("Assigned for test");
        assignmentRepository.save(a);
    }

    private static Authentication auth(Long userId, LoanType loanType, Set<Long> branches, Map<String, DataScope> grants) {
        return AccessAuthentications.from(
            new AccessClaims(userId, loanType, branches, grants), "user" + userId, "User " + userId);
    }
}
