package com.shreenidhi.microfin.ledger.handover;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.business.applications.TestBusinessApplications;
import com.shreenidhi.microfin.business.customers.TestCustomers;
import com.shreenidhi.microfin.group.applications.TestGroupApplications;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.security.AccessAuthentications;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.PermissionKind;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.accounts.ChartOfAccounts;
import com.shreenidhi.microfin.core.accounts.api.AccountCode;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.audit.domain.AuditLog;
import com.shreenidhi.microfin.core.audit.domain.AuditLogRepository;
import com.shreenidhi.microfin.core.identity.domain.Permission;
import com.shreenidhi.microfin.core.identity.domain.PermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.Role;
import com.shreenidhi.microfin.core.identity.domain.RolePermission;
import com.shreenidhi.microfin.core.identity.domain.RolePermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.RoleRepository;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserBranch;
import com.shreenidhi.microfin.core.identity.domain.UserBranchRepository;
import com.shreenidhi.microfin.core.identity.domain.UserLogin;
import com.shreenidhi.microfin.core.identity.domain.UserLoginRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRole;
import com.shreenidhi.microfin.core.identity.domain.UserRoleRepository;
import com.shreenidhi.microfin.core.masters.domain.Branch;
import com.shreenidhi.microfin.core.masters.domain.BranchRepository;
import com.shreenidhi.microfin.core.masters.domain.Region;
import com.shreenidhi.microfin.core.masters.domain.RegionRepository;
import com.shreenidhi.microfin.core.masters.domain.State;
import com.shreenidhi.microfin.core.masters.domain.StateRepository;
import com.shreenidhi.microfin.core.menu.domain.MenuItemRepository;
import com.shreenidhi.microfin.core.menu.domain.MenuItemRepository.MenuItemRow;
import com.shreenidhi.microfin.core.products.domain.LoanProductRepository;
import com.shreenidhi.microfin.ledger.domain.Direction;
import com.shreenidhi.microfin.ledger.domain.HandoverStatus;
import com.shreenidhi.microfin.ledger.domain.InstallmentStatus;
import com.shreenidhi.microfin.ledger.domain.InterestMethod;
import com.shreenidhi.microfin.ledger.domain.JournalEntryType;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import com.shreenidhi.microfin.ledger.domain.RepaymentFrequency;
import com.shreenidhi.microfin.ledger.domain.business.BusinessCashHandover;
import com.shreenidhi.microfin.ledger.domain.business.BusinessCashHandoverRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessJournalEntry;
import com.shreenidhi.microfin.ledger.domain.business.BusinessJournalEntryRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessJournalLine;
import com.shreenidhi.microfin.ledger.domain.business.BusinessJournalLineRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallment;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupCashHandover;
import com.shreenidhi.microfin.ledger.domain.group.GroupCashHandoverRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupJournalEntry;
import com.shreenidhi.microfin.ledger.domain.group.GroupJournalEntryRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccount;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanInstallment;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.handover.api.CutoverResult;
import com.shreenidhi.microfin.ledger.reversal.ReversalPermissions;
import com.shreenidhi.microfin.ledger.journal.JournalService;
import com.shreenidhi.microfin.ledger.journal.api.TrialBalance;
import com.shreenidhi.microfin.ledger.journal.api.TrialBalanceRow;
import com.shreenidhi.microfin.ledger.posting.CollectionPermissions;
import com.shreenidhi.microfin.ledger.posting.MigrationReceiptCommand;
import com.shreenidhi.microfin.ledger.posting.PostingService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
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
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Integration tests I1–I21 for T-37 cash handover and cash-in-hand limit. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, CashHandoverIntegrationTest.MutableClockConfig.class})
@ActiveProfiles("test")
class CashHandoverIntegrationTest {

    private static final Instant DAY1_INSTANT = Instant.parse("2026-02-20T05:00:00Z");
    private static final Instant DAY2_INSTANT = Instant.parse("2026-02-21T05:00:00Z");
    private static final LocalDate DISBURSED_ON = LocalDate.of(2026, 1, 15);
    private static final LocalDate DAY1 = LocalDate.of(2026, 2, 20);
    private static final LocalDate DAY2 = LocalDate.of(2026, 2, 21);

    @TestConfiguration(proxyBeanMethods = false)
    static class MutableClockConfig {
        @Bean
        @Primary
        MutableTestClock mutableTestClock() {
            return new MutableTestClock(DAY1_INSTANT);
        }
    }

    static class MutableTestClock extends Clock {
        private final AtomicReference<Instant> current;

        MutableTestClock(Instant initial) {
            this.current = new AtomicReference<>(initial);
        }

        void setInstant(Instant next) {
            current.set(next);
        }

        @Override
        public ZoneId getZone() {
            return AppTime.IST;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return Clock.fixed(current.get(), zone);
        }

        @Override
        public Instant instant() {
            return current.get();
        }
    }

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired MutableTestClock mutableClock;
    @Autowired MySQLContainer mysqlContainer;
    @Autowired JdbcTemplate appJdbc;
    @Autowired StateRepository stateRepository;
    @Autowired RegionRepository regionRepository;
    @Autowired BranchRepository branchRepository;
    @Autowired UserLoginRepository userLoginRepository;
    @Autowired UserRepository userRepository;
    @Autowired UserBranchRepository userBranchRepository;
    @Autowired UserRoleRepository userRoleRepository;
    @Autowired LoanProductRepository loanProductRepository;
    @Autowired ChartOfAccounts chartOfAccounts;
    @Autowired JournalService journalService;
    @Autowired PostingService postingService;
    @Autowired CashInHand cashInHand;
    @Autowired CashHandoverService cashHandoverService;
    @Autowired BusinessLoanAccountRepository businessAccounts;
    @Autowired BusinessLoanInstallmentRepository businessInstallments;
    @Autowired BusinessCashHandoverRepository businessHandovers;
    @Autowired BusinessJournalEntryRepository businessJournalEntries;
    @Autowired BusinessJournalLineRepository businessJournalLines;
    @Autowired GroupLoanAccountRepository groupAccounts;
    @Autowired GroupLoanInstallmentRepository groupInstallments;
    @Autowired GroupCashHandoverRepository groupHandovers;
    @Autowired GroupJournalEntryRepository groupJournalEntries;
    @Autowired AuditLogRepository auditLogRepository;
    @Autowired PermissionRepository permissionRepository;
    @Autowired RoleRepository roleRepository;
    @Autowired RolePermissionRepository rolePermissionRepository;
    @Autowired MenuItemRepository menuItemRepository;

    private Branch branch1;
    private Branch branch2;
    private User agentAlpha;
    private User agentBeta;
    private User cashierOne;
    private BusinessLoanAccount bizLoanB1;
    private BusinessLoanAccount bizLoanB2;
    private GroupLoanAccount grpLoanB1;

    @BeforeEach
    void setUp() {
        mutableClock.setInstant(DAY1_INSTANT);
        cleanAll();
        JobActor.set(SystemUser.ID);

        State state = new State();
        state.setCode("KA");
        state.setName("Karnataka");
        state = stateRepository.saveAndFlush(state);

        Region region = new Region();
        region.setStateId(state.getId());
        region.setCode("BLR");
        region.setName("Bengaluru");
        region = regionRepository.saveAndFlush(region);

        branch1 = createBranch(region.getId(), "B901", "Branch Nine Zero One");
        branch2 = createBranch(region.getId(), "B902", "Branch Nine Zero Two");

        agentAlpha = createStaff("agent.alpha", "Agent", "Alpha", branch1.getId());
        agentBeta = createStaff("agent.beta", "Agent", "Beta", branch2.getId());
        cashierOne = createStaff("cashier.one", "Cashier", "One", branch1.getId());

        Long blStdId = loanProductRepository.findByLoanTypeAndActiveTrueOrderByNameAsc(LoanType.BUSINESS).stream()
            .filter(p -> "BL-STD".equals(p.getCode()))
            .findFirst().orElseThrow().getId();
        Long glStdId = loanProductRepository.findByLoanTypeAndActiveTrueOrderByNameAsc(LoanType.GROUP).stream()
            .filter(p -> "GL-STD".equals(p.getCode()))
            .findFirst().orElseThrow().getId();

        bizLoanB1 = createBusinessLoan(9001L, "B901/25-26/00001", branch1.getId(), blStdId);
        bizLoanB2 = createBusinessLoan(9002L, "B902/25-26/00001", branch2.getId(), blStdId);
        grpLoanB1 = createGroupLoan(9003L, "G901/25-26/00001", branch1.getId(), glStdId);
    }

    @AfterEach
    void tearDown() {
        mutableClock.setInstant(DAY1_INSTANT);
        JobActor.clear();
        cleanAll();
    }

    private void cleanAll() {
        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        jdbc.update("UPDATE sn_core.app_setting SET setting_value = '0.00' WHERE setting_key = 'cash.limit_per_agent'");
        jdbc.update("DELETE FROM sn_business.agent_loan_assignment");
        for (String schema : List.of("sn_business", "sn_group")) {
            jdbc.update("DELETE FROM " + schema + ".receipt_reversal_request");
            jdbc.update("DELETE FROM " + schema + ".journal_line");
            jdbc.update("DELETE FROM " + schema + ".journal_entry WHERE reversal_of_entry_id IS NOT NULL");
            jdbc.update("DELETE FROM " + schema + ".journal_entry");
            jdbc.update("DELETE FROM " + schema + ".loan_allocation");
            jdbc.update("DELETE FROM " + schema + ".loan_receipt WHERE reverses_receipt_id IS NOT NULL");
            jdbc.update("DELETE FROM " + schema + ".loan_receipt");
            jdbc.update("DELETE FROM " + schema + ".cash_handover");
            jdbc.update("DELETE FROM " + schema + ".loan_charge WHERE reverses_charge_id IS NOT NULL");
            jdbc.update("DELETE FROM " + schema + ".loan_charge");
            jdbc.update("DELETE FROM " + schema + ".loan_installment");
            jdbc.update("DELETE FROM " + schema + ".loan_status_history");
            jdbc.update("DELETE FROM " + schema + ".loan_account");
        }
        jdbc.update("DELETE FROM sn_business.application_file");
        jdbc.update("DELETE FROM sn_business.guarantor");
        jdbc.update("DELETE FROM sn_business.guarantor_lock");
        jdbc.update("DELETE FROM sn_business.loan_application");
        jdbc.update("DELETE FROM sn_business.customer_file");
        jdbc.update("DELETE FROM sn_business.customer");
        jdbc.update("DELETE FROM sn_group.member_loan_application");
        jdbc.update("DELETE FROM sn_group.centre");
        jdbc.update("DELETE FROM sn_group.member");
        jdbc.update("DELETE FROM sn_core.audit_log");
        jdbc.update("DELETE FROM sn_core.number_sequence");
        jdbc.update("DELETE FROM sn_core.user_branch");
        jdbc.update("DELETE FROM sn_core.user_role WHERE user_id > 1");
        jdbc.update("DELETE FROM sn_core.users WHERE id > 1");
        jdbc.update("DELETE FROM sn_core.user_login WHERE id > 1");
        jdbc.update("DELETE FROM sn_core.branch");
        jdbc.update("DELETE FROM sn_core.region");
        jdbc.update("DELETE FROM sn_core.state");
    }

    @Test // I1
    void migrationV21SchemaAccountsPermissionsMenuAndAppPrivileges() {
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);

        for (String schema : List.of("sn_business", "sn_group")) {
            List<String> cols = migrateJdbc.queryForList(
                "SELECT column_name FROM information_schema.columns WHERE table_schema = ? AND table_name = 'cash_handover'",
                String.class, schema);
            assertThat(cols).contains("opening_balance", "declared_amount", "declared_at");

            String nullable = migrateJdbc.queryForObject(
                "SELECT is_nullable FROM information_schema.columns WHERE table_schema = ? AND table_name = 'journal_entry' AND column_name = 'loan_id'",
                String.class, schema);
            assertThat(nullable).isEqualTo("YES");

            Integer fkCount = migrateJdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.table_constraints WHERE table_schema = ? AND table_name = 'journal_entry' AND constraint_name = 'fk_journal_entry_loan' AND constraint_type = 'FOREIGN KEY'",
                Integer.class, schema);
            assertThat(fkCount).isEqualTo(1);

            assertThatThrownBy(() -> migrateJdbc.update(
                "INSERT INTO " + schema + ".cash_handover (agent_user_id, branch_id, handover_date, status, created_at, created_by) VALUES (1, 1, '2026-02-20', 'BAD', NOW(3), 1)"))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("ck_cash_handover_status");

            assertThatThrownBy(() -> migrateJdbc.update(
                "INSERT INTO " + schema + ".cash_handover (agent_user_id, branch_id, handover_date, cash_handed, status, created_at, created_by) VALUES (1, 1, '2026-02-20', -1.00, 'OPEN', NOW(3), 1)"))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("ck_cash_handover_amounts");

            assertThatThrownBy(() -> migrateJdbc.update(
                "INSERT INTO " + schema + ".cash_handover (agent_user_id, branch_id, handover_date, shortfall, status, created_at, created_by) VALUES (1, 1, '2026-02-20', -1.00, 'OPEN', NOW(3), 1)"))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("ck_cash_handover_amounts");

            assertThatThrownBy(() -> migrateJdbc.update(
                "INSERT INTO " + schema + ".cash_handover (agent_user_id, branch_id, handover_date, declared_amount, status, created_at, created_by) VALUES (1, 1, '2026-02-20', -1.00, 'OPEN', NOW(3), 1)"))
                .isInstanceOf(DataAccessException.class)
                .hasMessageContaining("ck_cash_handover_amounts");

            // ck_journal_entry_type accepts HANDOVER with loan_id = NULL
            migrateJdbc.update(
                "INSERT INTO " + schema + ".journal_entry (entry_date, entry_type, loan_id, source_table, source_id, description, posted_at, created_at, created_by) VALUES ('2026-02-20', 'HANDOVER', NULL, 'cash_handover', 90001, 'test handover', NOW(3), NOW(3), 1)");
            migrateJdbc.update(
                "DELETE FROM " + schema + ".journal_entry WHERE source_table = 'cash_handover' AND source_id = 90001");
        }

        // Account 1030 (ASSET)
        assertThat(chartOfAccounts.idOf(AccountCode.CASH_AT_BRANCH)).isPositive();
        String acctType = appJdbc.queryForObject(
            "SELECT account_type FROM sn_core.ledger_account WHERE code = '1030'", String.class);
        assertThat(acctType).isEqualTo("ASSET");

        // 3 permissions & ADMIN ALL grants
        Permission viewPerm = permissionRepository.findByCode(CashHandoverPermissions.CASH_HANDOVER_VIEW).orElseThrow();
        Permission submitPerm = permissionRepository.findByCode(CashHandoverPermissions.CASH_HANDOVER_SUBMIT).orElseThrow();
        Permission confirmPerm = permissionRepository.findByCode(CashHandoverPermissions.CASH_HANDOVER_CONFIRM).orElseThrow();

        assertThat(viewPerm.getKind()).isEqualTo(PermissionKind.SCREEN);
        assertThat(viewPerm.getParentId()).isNull();
        assertThat(viewPerm.isScopeApplies()).isTrue();

        assertThat(submitPerm.getKind()).isEqualTo(PermissionKind.BUTTON);
        assertThat(submitPerm.getParentId()).isEqualTo(viewPerm.getId());
        assertThat(submitPerm.isScopeApplies()).isFalse();

        assertThat(confirmPerm.getKind()).isEqualTo(PermissionKind.BUTTON);
        assertThat(confirmPerm.getParentId()).isEqualTo(viewPerm.getId());
        assertThat(confirmPerm.isScopeApplies()).isTrue();

        Role admin = roleRepository.findByCode("ADMIN").orElseThrow();
        Map<Long, RolePermission> adminGrants = rolePermissionRepository.findByRoleId(admin.getId()).stream()
            .collect(java.util.stream.Collectors.toMap(RolePermission::getPermissionId, p -> p));
        for (Permission p : List.of(viewPerm, submitPerm, confirmPerm)) {
            assertThat(adminGrants.get(p.getId()).getScope()).isEqualTo(DataScope.ALL);
        }

        // Menu item under parent collection
        MenuItemRow menuItem = menuItemRepository.findAllWithPermissionCode().stream()
            .filter(m -> "cash-handover".equals(m.getKey()))
            .findFirst().orElseThrow();
        MenuItemRow collectionParent = menuItemRepository.findAllWithPermissionCode().stream()
            .filter(m -> "collection".equals(m.getKey()))
            .findFirst().orElseThrow();
        assertThat(menuItem.getParentId()).isEqualTo(collectionParent.getId());
        assertThat(menuItem.getPath()).isEqualTo("/app/collection/cash-handover");
        assertThat(menuItem.getIcon()).isEqualTo("wallet");
        assertThat(menuItem.getSortOrder()).isEqualTo(405);
        assertThat(menuItem.isPhoneBarAllowed()).isTrue();

        // sn_app still cannot UPDATE loan_receipt or journal_entry (insert-only A2)
        for (String schema : List.of("sn_business", "sn_group")) {
            assertThatThrownBy(() -> appJdbc.update(
                "UPDATE " + schema + ".loan_receipt SET amount = 1.00 WHERE id = -1"))
                .isInstanceOf(DataAccessException.class);
            assertThatThrownBy(() -> appJdbc.update(
                "UPDATE " + schema + ".journal_entry SET description = 'x' WHERE id = -1"))
                .isInstanceOf(DataAccessException.class);
        }
    }

    @Test // I2–I7: worked example lifecycle, next-day opening carry, shortfalls, trial balance, audit
    void workedExampleLifecycleShortfallAndNextDayConfirm() throws Exception {
        Authentication alphaAuth = agentAuth(agentAlpha.getId(), branch1.getId(), LoanType.BUSINESS);
        Authentication cashierAuth = cashierAuth(cashierOne.getId(), Set.of(branch1.getId()), DataScope.BRANCH, LoanType.BUSINESS);

        // I2: 2 CASH receipts (1000 + 2500) + 1 UPI receipt (1200) -> /me shows 3500.00
        postReceipt(alphaAuth, bizLoanB1.getId(), "1000.00", "CASH", null);
        postReceipt(alphaAuth, bizLoanB1.getId(), "2500.00", "CASH", null);
        postReceipt(alphaAuth, bizLoanB1.getId(), "1200.00", "UPI", "UPI-T37-01");

        mockMvc.perform(get("/api/cash-handovers/me").with(authentication(alphaAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.cashInHand").value(3500.00))
            .andExpect(jsonPath("$.cashCollected").value(3500.00))
            .andExpect(jsonPath("$.openingBalance").value(0.00))
            .andExpect(jsonPath("$.receipts.length()").value(2));

        // I3: declare 3500, re-declare 3400 -> overwritten, audit UPDATE rows
        mockMvc.perform(put("/api/cash-handovers/me/declaration")
                .with(authentication(alphaAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"branchId": %d, "declaredAmount": 3500.00, "remarks": "First declaration"}
                    """.formatted(branch1.getId())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("OPEN"))
            .andExpect(jsonPath("$.declaredAmount").value(3500.00));

        mockMvc.perform(put("/api/cash-handovers/me/declaration")
                .with(authentication(alphaAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"branchId": %d, "declaredAmount": 3400.00, "remarks": "Updated count"}
                    """.formatted(branch1.getId())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("OPEN"))
            .andExpect(jsonPath("$.declaredAmount").value(3400.00));

        List<AuditLog> declareAudits = auditLogRepository.findAll().stream()
            .filter(a -> "cash_handover".equals(a.getTableName()) && a.getAction() == AuditAction.UPDATE)
            .toList();
        assertThat(declareAudits).hasSize(2);
        assertThat(declareAudits.get(1).getBeforeJson()).contains("3500");
        assertThat(declareAudits.get(1).getAfterJson()).contains("3400");
        BusinessCashHandover declaredDb = businessHandovers
            .findByAgentUserIdAndHandoverDate(agentAlpha.getId(), DAY1)
            .orElseThrow();
        assertThat(declaredDb.getStatus()).isEqualTo(HandoverStatus.OPEN);
        assertThat(declaredDb.getBranchId()).isEqualTo(branch1.getId());
        assertThat(declaredDb.getDeclaredAmount()).isEqualByComparingTo("3400.00");
        assertThat(declaredDb.getDeclaredAt()).isNotNull();
        assertThat(declaredDb.getRemarks()).isEqualTo("Updated count");

        // I4: confirm 3000.00 against expected 3500.00 -> SHORT 500.00
        MvcResult confirmRes = mockMvc.perform(post("/api/cash-handovers/confirm")
                .with(authentication(cashierAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"agentUserId": %d, "branchId": %d, "expectedAmount": 3500.00, "cashHanded": 3000.00, "remarks": "Left 500 at home"}
                    """.formatted(agentAlpha.getId(), branch1.getId())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("SHORT"))
            .andExpect(jsonPath("$.openingBalance").value(0.00))
            .andExpect(jsonPath("$.cashCollected").value(3500.00))
            .andExpect(jsonPath("$.shortfall").value(500.00))
            .andReturn();

        long handoverIdDay1 = objectMapper.readTree(confirmRes.getResponse().getContentAsString()).get("id").asLong();

        List<BusinessJournalEntry> entries = businessJournalEntries.findAll().stream()
            .filter(e -> e.getEntryType() == JournalEntryType.HANDOVER)
            .toList();
        assertThat(entries).hasSize(1);
        BusinessJournalEntry handoverEntry = entries.getFirst();
        assertThat(handoverEntry.getLoanId()).isNull();
        assertThat(handoverEntry.getSourceTable()).isEqualTo("cash_handover");
        assertThat(handoverEntry.getSourceId()).isEqualTo(handoverIdDay1);
        assertThat(handoverEntry.getDescription()).contains("Agent Alpha").contains("20-02-2026").contains("B901");

        List<BusinessJournalLine> lines = businessJournalLines.findByEntryIdOrderByLineNoAsc(handoverEntry.getId());
        assertThat(lines).hasSize(2);
        assertThat(lines.get(0).getAccountId()).isEqualTo(chartOfAccounts.idOf(AccountCode.CASH_AT_BRANCH));
        assertThat(lines.get(0).getDirection()).isEqualTo(Direction.DEBIT);
        assertThat(lines.get(0).getAmount()).isEqualByComparingTo("3000.00");
        assertThat(lines.get(0).getAgentUserId()).isNull();
        assertThat(lines.get(1).getAccountId()).isEqualTo(chartOfAccounts.idOf(AccountCode.CASH_IN_HAND));
        assertThat(lines.get(1).getDirection()).isEqualTo(Direction.CREDIT);
        assertThat(lines.get(1).getAmount()).isEqualByComparingTo("3000.00");
        assertThat(lines.get(1).getAgentUserId()).isEqualTo(agentAlpha.getId());

        assertThat(cashInHand.inSchema(LoanType.BUSINESS, agentAlpha.getId(), DAY1))
            .isEqualByComparingTo("500.00");

        TrialBalance tb = journalService.trialBalance(LoanType.BUSINESS, DAY1);
        assertThat(tb.totalDebit()).isEqualByComparingTo(tb.totalCredit());
        assertThat(balanceOf(tb, AccountCode.CASH_AT_BRANCH)).isEqualByComparingTo("3000.00");

        List<AuditLog> postAudits = auditLogRepository.findAll().stream()
            .filter(a -> "cash_handover".equals(a.getTableName()) && a.getAction() == AuditAction.POST)
            .toList();
        assertThat(postAudits).hasSize(1);
        assertThat(postAudits.get(0).getReason()).isEqualTo("Left 500 at home");
        assertThat(postAudits.get(0).getAfterJson())
            .contains("SHORT")
            .contains("3000")
            .contains("500")
            .contains(String.valueOf(handoverEntry.getId()));

        BusinessCashHandover confirmedDb = businessHandovers.findById(handoverIdDay1).orElseThrow();
        assertThat(confirmedDb.getOpeningBalance()).isEqualByComparingTo("0.00");
        assertThat(confirmedDb.getCashCollected()).isEqualByComparingTo("3500.00");
        assertThat(confirmedDb.getCashHanded()).isEqualByComparingTo("3000.00");
        assertThat(confirmedDb.getShortfall()).isEqualByComparingTo("500.00");
        assertThat(confirmedDb.getStatus()).isEqualTo(HandoverStatus.SHORT);
        assertThat(confirmedDb.getReceivedBy()).isEqualTo(cashierOne.getId());
        assertThat(confirmedDb.getReceivedAt()).isNotNull();

        // History detail GET /{id} and filtered GET /api/cash-handovers + 400 range guard
        mockMvc.perform(get("/api/cash-handovers/{id}", handoverIdDay1).with(authentication(cashierAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.handover.id").value(handoverIdDay1))
            .andExpect(jsonPath("$.handover.status").value("SHORT"))
            .andExpect(jsonPath("$.receipts.length()").value(2))
            .andExpect(jsonPath("$.journalEntryId").value(handoverEntry.getId()));

        mockMvc.perform(get("/api/cash-handovers")
                .param("from", DAY1.toString())
                .param("to", DAY1.toString())
                .param("status", "SHORT")
                .param("branchId", String.valueOf(branch1.getId()))
                .param("agentUserId", String.valueOf(agentAlpha.getId()))
                .with(authentication(cashierAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.content[0].id").value(handoverIdDay1));

        mockMvc.perform(get("/api/cash-handovers")
                .param("from", DAY2.toString())
                .param("to", DAY1.toString())
                .with(authentication(cashierAuth)))
            .andExpect(status().isBadRequest());

        // I5: repeat confirm and re-declare both return 409 HANDOVER_ALREADY_CONFIRMED
        mockMvc.perform(post("/api/cash-handovers/confirm")
                .with(authentication(cashierAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"agentUserId": %d, "branchId": %d, "expectedAmount": 500.00, "cashHanded": 500.00}
                    """.formatted(agentAlpha.getId(), branch1.getId())))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("HANDOVER_ALREADY_CONFIRMED"));

        mockMvc.perform(put("/api/cash-handovers/me/declaration")
                .with(authentication(alphaAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"branchId": %d, "declaredAmount": 500.00}
                    """.formatted(branch1.getId())))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("HANDOVER_ALREADY_CONFIRMED"));

        // I7 (after I4): shortfalls lists agentAlpha with 500.00
        mockMvc.perform(get("/api/cash-handovers/shortfalls").with(authentication(cashierAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].agentUserId").value(agentAlpha.getId()))
            .andExpect(jsonPath("$[0].shortfall").value(500.00))
            .andExpect(jsonPath("$[0].cashInHandToday").value(500.00));

        // I6: advance clock +1 day, collect 2000.00, declare (OPEN) -> shortfall MUST stay visible behind OPEN row!
        mutableClock.setInstant(DAY2_INSTANT);
        postReceipt(alphaAuth, bizLoanB1.getId(), "2000.00", "CASH", null);

        mockMvc.perform(put("/api/cash-handovers/me/declaration")
                .with(authentication(alphaAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"branchId": %d, "declaredAmount": 2500.00, "remarks": "Day 2 agent count"}
                    """.formatted(branch1.getId())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("OPEN"));

        mockMvc.perform(get("/api/cash-handovers/shortfalls").with(authentication(cashierAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].agentUserId").value(agentAlpha.getId()))
            .andExpect(jsonPath("$[0].shortfall").value(500.00))
            .andExpect(jsonPath("$[0].cashInHandToday").value(2500.00));

        mockMvc.perform(get("/api/cash-handovers/today")
                .param("branchId", String.valueOf(branch1.getId()))
                .with(authentication(cashierAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[?(@.agentUserId==%d)].openingBalance".formatted(agentAlpha.getId())).value(500.00))
            .andExpect(jsonPath("$[?(@.agentUserId==%d)].cashCollected".formatted(agentAlpha.getId())).value(2000.00))
            .andExpect(jsonPath("$[?(@.agentUserId==%d)].expected".formatted(agentAlpha.getId())).value(2500.00));

        MvcResult day2Confirm = mockMvc.perform(post("/api/cash-handovers/confirm")
                .with(authentication(cashierAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"agentUserId": %d, "branchId": %d, "expectedAmount": 2500.00, "cashHanded": 2500.00}
                    """.formatted(agentAlpha.getId(), branch1.getId())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("CONFIRMED"))
            .andExpect(jsonPath("$.openingBalance").value(500.00))
            .andExpect(jsonPath("$.cashCollected").value(2000.00))
            .andExpect(jsonPath("$.shortfall").value(0.00))
            .andReturn();

        long handoverIdDay2 = objectMapper.readTree(day2Confirm.getResponse().getContentAsString()).get("id").asLong();
        // Confirmer omitted remarks -> audit POST reason must be null (not agent's declaration remarks)
        AuditLog day2PostAudit = auditLogRepository.findAll().stream()
            .filter(a -> "cash_handover".equals(a.getTableName())
                && handoverIdDay2 == a.getRowId()
                && a.getAction() == AuditAction.POST)
            .findFirst().orElseThrow();
        assertThat(day2PostAudit.getReason()).isNull();

        assertThat(cashInHand.inSchema(LoanType.BUSINESS, agentAlpha.getId(), DAY2)).isEqualByComparingTo("0.00");

        // I7 (after I6): shortfalls is now empty
        mockMvc.perform(get("/api/cash-handovers/shortfalls").with(authentication(cashierAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(0));
    }

    @Test // I8–I11: stale expected, exceeds expected, nothing to hand over, shortfall remarks, self confirm, scope/agent
    void confirmationValidationConflictsAndScopeGuards() throws Exception {
        Authentication alphaAuth = agentAuth(agentAlpha.getId(), branch1.getId(), LoanType.BUSINESS);
        Authentication cashierAuth = cashierAuth(cashierOne.getId(), Set.of(branch1.getId()), DataScope.BRANCH, LoanType.BUSINESS);

        // I9: nothing to hand over when expected == 0
        mockMvc.perform(post("/api/cash-handovers/confirm")
                .with(authentication(cashierAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"agentUserId": %d, "branchId": %d, "expectedAmount": 0.00, "cashHanded": 0.00}
                    """.formatted(agentAlpha.getId(), branch1.getId())))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("NOTHING_TO_HAND_OVER"));

        // Post receipt 1000, then another 500 -> stale expectedAmount 1000 returns 409 HANDOVER_EXPECTED_CHANGED
        postReceipt(alphaAuth, bizLoanB1.getId(), "1000.00", "CASH", null);
        postReceipt(alphaAuth, bizLoanB1.getId(), "500.00", "CASH", null);

        // I8: stale expectedAmount
        mockMvc.perform(post("/api/cash-handovers/confirm")
                .with(authentication(cashierAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"agentUserId": %d, "branchId": %d, "expectedAmount": 1000.00, "cashHanded": 1000.00}
                    """.formatted(agentAlpha.getId(), branch1.getId())))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("HANDOVER_EXPECTED_CHANGED"))
            .andExpect(jsonPath("$.currentExpected").value(1500.00));
        assertThat(businessHandovers.findByAgentUserIdAndHandoverDate(agentAlpha.getId(), DAY1)).isEmpty();

        // I9: handed > expected
        mockMvc.perform(post("/api/cash-handovers/confirm")
                .with(authentication(cashierAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"agentUserId": %d, "branchId": %d, "expectedAmount": 1500.00, "cashHanded": 1600.00}
                    """.formatted(agentAlpha.getId(), branch1.getId())))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("HANDOVER_EXCEEDS_EXPECTED"));

        // I9: SHORT without remarks -> 400 SHORTFALL_REMARKS_REQUIRED
        mockMvc.perform(post("/api/cash-handovers/confirm")
                .with(authentication(cashierAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"agentUserId": %d, "branchId": %d, "expectedAmount": 1500.00, "cashHanded": 1000.00, "remarks": "ab"}
                    """.formatted(agentAlpha.getId(), branch1.getId())))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("SHORTFALL_REMARKS_REQUIRED"));

        // I10: confirm own cash -> 403 HANDOVER_SELF_CONFIRM
        Authentication selfAdmin = AccessAuthentications.from(
            new AccessClaims(agentAlpha.getId(), LoanType.BUSINESS, Set.of(branch1.getId()), Map.of(
                CashHandoverPermissions.CASH_HANDOVER_VIEW, DataScope.ALL,
                CashHandoverPermissions.CASH_HANDOVER_CONFIRM, DataScope.ALL)),
            "agent.alpha", "Agent Alpha");
        mockMvc.perform(post("/api/cash-handovers/confirm")
                .with(authentication(selfAdmin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"agentUserId": %d, "branchId": %d, "expectedAmount": 1500.00, "cashHanded": 1500.00}
                    """.formatted(agentAlpha.getId(), branch1.getId())))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("HANDOVER_SELF_CONFIRM"));

        // Rule 9 (owner review 2026-12-21): confirm scope OWN -> 403, even for an own branch
        Authentication ownConfirmer = cashierAuth(cashierOne.getId(), Set.of(branch1.getId()), DataScope.OWN, LoanType.BUSINESS);
        mockMvc.perform(post("/api/cash-handovers/confirm")
                .with(authentication(ownConfirmer))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"agentUserId": %d, "branchId": %d, "expectedAmount": 1500.00, "cashHanded": 1500.00}
                    """.formatted(agentAlpha.getId(), branch1.getId())))
            .andExpect(status().isForbidden());
        assertThat(businessHandovers.findByAgentUserIdAndHandoverDate(agentAlpha.getId(), DAY1)).isEmpty();

        // I11: branch outside scope -> 403; agent not in branch -> 400 AGENT_INVALID
        mockMvc.perform(post("/api/cash-handovers/confirm")
                .with(authentication(cashierAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"agentUserId": %d, "branchId": %d, "expectedAmount": 1500.00, "cashHanded": 1500.00}
                    """.formatted(agentBeta.getId(), branch2.getId())))
            .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/cash-handovers/confirm")
                .with(authentication(cashierAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"agentUserId": %d, "branchId": %d, "expectedAmount": 1500.00, "cashHanded": 1500.00}
                    """.formatted(agentBeta.getId(), branch1.getId())))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("AGENT_INVALID"));
    }

    @Test // I12–I15: cash.limit_per_agent across single schema, both schemas, record_for_other, and replay
    void cashInHandLimitEnforcedAcrossSchemasAndSkippedInReplay() throws Exception {
        setLimit("5000.00");

        Authentication alphaBizAuth = agentAuth(agentAlpha.getId(), branch1.getId(), LoanType.BUSINESS);
        Authentication alphaGrpAuth = agentAuth(agentAlpha.getId(), branch1.getId(), LoanType.GROUP);
        Authentication cashierRecOtherAuth = AccessAuthentications.from(
            new AccessClaims(cashierOne.getId(), LoanType.BUSINESS, Set.of(branch1.getId()), Map.of(
                CollectionPermissions.COLLECTION_RECORD, DataScope.BRANCH,
                CollectionPermissions.COLLECTION_RECORD_FOR_OTHER, DataScope.BRANCH,
                CashHandoverPermissions.CASH_HANDOVER_VIEW, DataScope.BRANCH,
                CashHandoverPermissions.CASH_HANDOVER_CONFIRM, DataScope.BRANCH)),
            "cashier.one", "Cashier One");

        // I12: hold 4500, CASH 800 -> 409 CASH_LIMIT_EXCEEDED; UPI 800 -> 201; after handover CASH 800 -> 201
        postReceipt(alphaBizAuth, bizLoanB1.getId(), "4500.00", "CASH", null);
        Integer receiptsBeforeRefused = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_business.loan_receipt", Integer.class);

        mockMvc.perform(post("/api/loans/{id}/receipts", bizLoanB1.getId())
                .with(authentication(alphaBizAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId": "%s", "amount": 800.00, "mode": "CASH"}
                    """.formatted(UUID.randomUUID())))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("CASH_LIMIT_EXCEEDED"))
            .andExpect(jsonPath("$.held").value(4500.00))
            .andExpect(jsonPath("$.limit").value(5000.00))
            .andExpect(jsonPath("$.amount").value(800.00));

        assertThat(appJdbc.queryForObject("SELECT COUNT(*) FROM sn_business.loan_receipt", Integer.class))
            .isEqualTo(receiptsBeforeRefused);

        // I14: record_for_other checks agentAlpha's cash, not cashierOne's
        mockMvc.perform(post("/api/loans/{id}/receipts", bizLoanB1.getId())
                .with(authentication(cashierRecOtherAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId": "%s", "amount": 800.00, "mode": "CASH", "collectedBy": %d}
                    """.formatted(UUID.randomUUID(), agentAlpha.getId())))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("CASH_LIMIT_EXCEEDED"))
            .andExpect(jsonPath("$.held").value(4500.00));

        // UPI still accepted
        postReceipt(alphaBizAuth, bizLoanB1.getId(), "800.00", "UPI", "UPI-LIMIT-OK");

        // Hand over 4500 on DAY1 -> CASH 800 now succeeds
        mockMvc.perform(post("/api/cash-handovers/confirm")
                .with(authentication(cashierRecOtherAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"agentUserId": %d, "branchId": %d, "expectedAmount": 4500.00, "cashHanded": 4500.00}
                    """.formatted(agentAlpha.getId(), branch1.getId())))
            .andExpect(status().isOk());
        postReceipt(alphaBizAuth, bizLoanB1.getId(), "800.00", "CASH", null);

        // Advance to DAY2 to hand over 800, then test I13: 3000 business + 1500 group, group CASH 600 -> 409
        mutableClock.setInstant(DAY2_INSTANT);
        mockMvc.perform(post("/api/cash-handovers/confirm")
                .with(authentication(cashierRecOtherAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"agentUserId": %d, "branchId": %d, "expectedAmount": 800.00, "cashHanded": 800.00}
                    """.formatted(agentAlpha.getId(), branch1.getId())))
            .andExpect(status().isOk());

        postReceipt(alphaBizAuth, bizLoanB1.getId(), "3000.00", "CASH", null);
        postReceipt(alphaGrpAuth, grpLoanB1.getId(), "1500.00", "CASH", null);

        mockMvc.perform(post("/api/loans/{id}/receipts", grpLoanB1.getId())
                .with(authentication(alphaGrpAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId": "%s", "amount": 600.00, "mode": "CASH"}
                    """.formatted(UUID.randomUUID())))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("CASH_LIMIT_EXCEEDED"))
            .andExpect(jsonPath("$.held").value(4500.00));

        // I15: replay CASH over the limit succeeds
        postingService.replay(LoanType.BUSINESS, new MigrationReceiptCommand(
            bizLoanB1.getId(), "mig-t37-i15", new BigDecimal("2000.00"), "CASH", null, false,
            DAY2, agentAlpha.getId(), null, null, "legacy-rcpt-1"));
        assertThat(cashInHand.total(agentAlpha.getId(), DAY2)).isEqualByComparingTo("6500.00");
    }

    @Test // I16: closeMigratedCash closes positive balances idempotently
    void closeMigratedCashClosesPositiveAgentsIdempotently() {
        LocalDate cutover = LocalDate.of(2026, 2, 19);
        postingService.replay(LoanType.BUSINESS, new MigrationReceiptCommand(
            bizLoanB1.getId(), "mig-t37-a1", new BigDecimal("1000.00"), "CASH", null, false,
            cutover, agentAlpha.getId(), null, null, "leg-1"));
        postingService.replay(LoanType.BUSINESS, new MigrationReceiptCommand(
            bizLoanB1.getId(), "mig-t37-a2", new BigDecimal("500.00"), "CASH", null, false,
            cutover, agentAlpha.getId(), null, null, "leg-2"));
        postingService.replay(LoanType.BUSINESS, new MigrationReceiptCommand(
            bizLoanB2.getId(), "mig-t37-b1", new BigDecimal("2200.00"), "CASH", null, false,
            cutover, agentBeta.getId(), null, null, "leg-3"));

        // Seed a negative CASH_IN_HAND balance for cashierOne on cutover -> skippedNegative == 1
        BusinessJournalEntry negEntry = new BusinessJournalEntry();
        negEntry.setEntryDate(cutover);
        negEntry.setEntryType(JournalEntryType.CHARGE);
        negEntry.setLoanId(bizLoanB1.getId());
        negEntry.setSourceTable("loan_receipt");
        negEntry.setSourceId(9999L);
        negEntry.setDescription("Synthetic negative balance for cutover skip test");
        negEntry.setPostedAt(AppTime.now(mutableClock));
        negEntry = businessJournalEntries.saveAndFlush(negEntry);

        BusinessJournalLine drBranch = new BusinessJournalLine();
        drBranch.setEntryId(negEntry.getId());
        drBranch.setLineNo(1);
        drBranch.setAccountId(chartOfAccounts.idOf(AccountCode.CASH_AT_BRANCH));
        drBranch.setDirection(Direction.DEBIT);
        drBranch.setAmount(new BigDecimal("200.00"));
        businessJournalLines.saveAndFlush(drBranch);

        BusinessJournalLine crAgent = new BusinessJournalLine();
        crAgent.setEntryId(negEntry.getId());
        crAgent.setLineNo(2);
        crAgent.setAccountId(chartOfAccounts.idOf(AccountCode.CASH_IN_HAND));
        crAgent.setDirection(Direction.CREDIT);
        crAgent.setAmount(new BigDecimal("200.00"));
        crAgent.setAgentUserId(cashierOne.getId());
        businessJournalLines.saveAndFlush(crAgent);

        // Positive CASH_IN_HAND for a user with no receipt (e.g. a cash disbursement line) -> skipped, not fatal
        BusinessJournalEntry noReceiptEntry = new BusinessJournalEntry();
        noReceiptEntry.setEntryDate(cutover);
        noReceiptEntry.setEntryType(JournalEntryType.CHARGE);
        noReceiptEntry.setLoanId(bizLoanB1.getId());
        noReceiptEntry.setSourceTable("loan_receipt");
        noReceiptEntry.setSourceId(9998L);
        noReceiptEntry.setDescription("Synthetic positive balance without a receipt");
        noReceiptEntry.setPostedAt(AppTime.now(mutableClock));
        noReceiptEntry = businessJournalEntries.saveAndFlush(noReceiptEntry);

        BusinessJournalLine drNoReceipt = new BusinessJournalLine();
        drNoReceipt.setEntryId(noReceiptEntry.getId());
        drNoReceipt.setLineNo(1);
        drNoReceipt.setAccountId(chartOfAccounts.idOf(AccountCode.CASH_IN_HAND));
        drNoReceipt.setDirection(Direction.DEBIT);
        drNoReceipt.setAmount(new BigDecimal("300.00"));
        drNoReceipt.setAgentUserId(agentBeta.getId() + 1000L);
        businessJournalLines.saveAndFlush(drNoReceipt);

        BusinessJournalLine crNoReceipt = new BusinessJournalLine();
        crNoReceipt.setEntryId(noReceiptEntry.getId());
        crNoReceipt.setLineNo(2);
        crNoReceipt.setAccountId(chartOfAccounts.idOf(AccountCode.CASH_AT_BRANCH));
        crNoReceipt.setDirection(Direction.CREDIT);
        crNoReceipt.setAmount(new BigDecimal("300.00"));
        businessJournalLines.saveAndFlush(crNoReceipt);

        CutoverResult first = cashHandoverService.closeMigratedCash(LoanType.BUSINESS, cutover);
        assertThat(first.agents()).isEqualTo(2);
        assertThat(first.total()).isEqualByComparingTo("3700.00");
        assertThat(first.skippedNegative()).isEqualTo(1);
        assertThat(first.skippedNoReceipt()).isEqualTo(1);

        List<BusinessCashHandover> rows = businessHandovers.findAll();
        assertThat(rows).hasSize(2);
        assertThat(rows).allSatisfy(r -> {
            assertThat(r.getStatus()).isEqualTo(HandoverStatus.CONFIRMED);
            assertThat(r.getRemarks()).isEqualTo("Migration cut-over");
            assertThat(r.getReceivedBy()).isEqualTo(SystemUser.ID);
        });
        assertThat(businessJournalEntries.findAll().stream()
            .filter(e -> e.getEntryType() == JournalEntryType.HANDOVER)
            .toList()).hasSize(2);
        assertThat(cashInHand.inSchema(LoanType.BUSINESS, agentAlpha.getId(), cutover)).isEqualByComparingTo("0.00");
        assertThat(cashInHand.inSchema(LoanType.BUSINESS, agentBeta.getId(), cutover)).isEqualByComparingTo("0.00");
        assertThat(cashInHand.inSchema(LoanType.BUSINESS, cashierOne.getId(), cutover)).isEqualByComparingTo("-200.00");

        CutoverResult second = cashHandoverService.closeMigratedCash(LoanType.BUSINESS, cutover);
        assertThat(second.agents()).isZero();
        assertThat(businessHandovers.findAll()).hasSize(2);
    }

    @Test // I22: T-38 CASH reversal after handover lowers cash in hand; negative -> NOTHING_TO_HAND_OVER
    void reversalAfterHandoverLowersCashInHand() throws Exception {
        Authentication maker = AccessAuthentications.from(
            new AccessClaims(agentAlpha.getId(), LoanType.BUSINESS, Set.of(branch1.getId()), Map.of(
                CollectionPermissions.COLLECTION_RECORD, DataScope.BRANCH,
                CollectionPermissions.COLLECTION_VIEW, DataScope.BRANCH,
                ReversalPermissions.COLLECTION_REVERSAL_VIEW, DataScope.BRANCH,
                ReversalPermissions.COLLECTION_REVERSAL_REQUEST, DataScope.BRANCH)),
            "agent.alpha", "Agent Alpha");
        Authentication checker = AccessAuthentications.from(
            new AccessClaims(cashierOne.getId(), LoanType.BUSINESS, Set.of(branch1.getId()), Map.of(
                CashHandoverPermissions.CASH_HANDOVER_VIEW, DataScope.BRANCH,
                CashHandoverPermissions.CASH_HANDOVER_CONFIRM, DataScope.BRANCH,
                ReversalPermissions.COLLECTION_REVERSAL_VIEW, DataScope.BRANCH,
                ReversalPermissions.COLLECTION_REVERSAL_APPROVE, DataScope.BRANCH)),
            "cashier.one", "Cashier One");

        String receiptJson = mockMvc.perform(post("/api/loans/{id}/receipts", bizLoanB1.getId())
                .with(authentication(maker))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId": "%s", "amount": 1000.00, "mode": "CASH", "reference": null}
                    """.formatted(UUID.randomUUID())))
            .andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString();
        long receiptId = objectMapper.readTree(receiptJson).get("id").asLong();

        mockMvc.perform(post("/api/cash-handovers/confirm")
                .with(authentication(checker))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"agentUserId": %d, "branchId": %d, "expectedAmount": 1000.00, "cashHanded": 1000.00}
                    """.formatted(agentAlpha.getId(), branch1.getId())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("CONFIRMED"));
        assertThat(cashInHand.inSchema(LoanType.BUSINESS, agentAlpha.getId(), DAY1)).isEqualByComparingTo("0.00");

        String requestJson = mockMvc.perform(post("/api/receipts/{id}/reversal-requests", receiptId)
                .with(authentication(maker))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"kind": "CORRECTION", "reason": "Recorded against the wrong loan"}
                    """))
            .andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString();
        long requestId = objectMapper.readTree(requestJson).get("id").asLong();

        mockMvc.perform(post("/api/receipt-reversals/{id}/approve", requestId)
                .with(authentication(checker))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"note": "Checked with the branch"}
                    """))
            .andExpect(status().isOk());

        // The reversal credits the agent's CASH_IN_HAND by the receipt amount: 0.00 - 1000.00
        assertThat(cashInHand.inSchema(LoanType.BUSINESS, agentAlpha.getId(), DAY1)).isEqualByComparingTo("-1000.00");
        TrialBalance tb = journalService.trialBalance(LoanType.BUSINESS, DAY1);
        assertThat(tb.totalDebit()).isEqualByComparingTo(tb.totalCredit());

        // Next day: the negative figure is shown and blocks a confirmation
        mutableClock.setInstant(DAY2_INSTANT);
        mockMvc.perform(get("/api/cash-handovers/today")
                .with(authentication(checker))
                .param("branchId", branch1.getId().toString()))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[?(@.agentUserId == %d)].expected".formatted(agentAlpha.getId())).value(-1000.00));
        mockMvc.perform(post("/api/cash-handovers/confirm")
                .with(authentication(checker))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"agentUserId": %d, "branchId": %d, "expectedAmount": -1000.00, "cashHanded": 0.00}
                    """.formatted(agentAlpha.getId(), branch1.getId())))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("NOTHING_TO_HAND_OVER"));
        assertThat(businessHandovers.findByAgentUserIdAndHandoverDate(agentAlpha.getId(), DAY2)).isEmpty();
    }

    @Test // I17, I18, I19, I21: scopes, group workspace isolation, and 403 per endpoint
    void scopesGroupWorkspaceAndForbiddenEndpoints() throws Exception {
        Authentication alphaBizAuth = agentAuth(agentAlpha.getId(), branch1.getId(), LoanType.BUSINESS);
        Authentication betaBizAuth = agentAuth(agentBeta.getId(), branch2.getId(), LoanType.BUSINESS);
        Authentication cashierB1Auth = cashierAuth(cashierOne.getId(), Set.of(branch1.getId()), DataScope.BRANCH, LoanType.BUSINESS);
        Authentication adminAllAuth = AccessAuthentications.from(
            new AccessClaims(cashierOne.getId(), LoanType.BUSINESS, Set.of(branch1.getId()), Map.of(
                CashHandoverPermissions.CASH_HANDOVER_VIEW, DataScope.ALL)),
            "admin.view", "Admin View");

        postReceipt(alphaBizAuth, bizLoanB1.getId(), "1000.00", "CASH", null);
        postReceipt(betaBizAuth, bizLoanB2.getId(), "1200.00", "CASH", null);

        MvcResult resA = mockMvc.perform(put("/api/cash-handovers/me/declaration")
                .with(authentication(alphaBizAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"branchId": %d, "declaredAmount": 1000.00}
                    """.formatted(branch1.getId())))
            .andExpect(status().isOk())
            .andReturn();
        long rowAId = objectMapper.readTree(resA.getResponse().getContentAsString()).get("id").asLong();

        MvcResult resB = mockMvc.perform(put("/api/cash-handovers/me/declaration")
                .with(authentication(betaBizAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"branchId": %d, "declaredAmount": 1200.00}
                    """.formatted(branch2.getId())))
            .andExpect(status().isOk())
            .andReturn();
        long rowBId = objectMapper.readTree(resB.getResponse().getContentAsString()).get("id").asLong();

        // I17: ALL sees 2, BRANCH sees 1 (B901), OWN sees 1 (own), OWN GET /{rowBId} -> 404
        mockMvc.perform(get("/api/cash-handovers").with(authentication(adminAllAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(2));

        mockMvc.perform(get("/api/cash-handovers").with(authentication(cashierB1Auth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.content[0].id").value(rowAId));

        mockMvc.perform(get("/api/cash-handovers").with(authentication(alphaBizAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.content[0].id").value(rowAId));

        mockMvc.perform(get("/api/cash-handovers/{id}", rowBId).with(authentication(alphaBizAuth)))
            .andExpect(status().isNotFound());

        // I18: /today as OWN -> 403
        mockMvc.perform(get("/api/cash-handovers/today")
                .param("branchId", String.valueOf(branch1.getId()))
                .with(authentication(alphaBizAuth)))
            .andExpect(status().isForbidden());

        // I21: 403 per endpoint without the required action
        Authentication noPermAuth = AccessAuthentications.from(
            new AccessClaims(cashierOne.getId(), LoanType.BUSINESS, Set.of(branch1.getId()), Map.of("home.view", DataScope.ALL)),
            "no.perm", "No Perm");
        mockMvc.perform(get("/api/cash-handovers/me").with(authentication(noPermAuth))).andExpect(status().isForbidden());
        mockMvc.perform(put("/api/cash-handovers/me/declaration").with(authentication(noPermAuth))
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/cash-handovers/today").param("branchId", String.valueOf(branch1.getId()))
                .with(authentication(noPermAuth))).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/cash-handovers/confirm").with(authentication(noPermAuth))
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/cash-handovers/shortfalls").with(authentication(noPermAuth))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/cash-handovers").with(authentication(noPermAuth))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/cash-handovers/{id}", rowAId).with(authentication(noPermAuth))).andExpect(status().isForbidden());
    }

    @Test // I19: full I2–I4 lifecycle in sn_group without writing to sn_business
    void groupWorkspaceLifecycleAndIsolation() throws Exception {
        Authentication alphaGrpAuth = agentAuth(agentAlpha.getId(), branch1.getId(), LoanType.GROUP);
        Authentication cashierGrpAuth = cashierAuth(cashierOne.getId(), Set.of(branch1.getId()), DataScope.BRANCH, LoanType.GROUP);

        postReceipt(alphaGrpAuth, grpLoanB1.getId(), "1000.00", "CASH", null);
        postReceipt(alphaGrpAuth, grpLoanB1.getId(), "2500.00", "CASH", null);
        postReceipt(alphaGrpAuth, grpLoanB1.getId(), "1200.00", "UPI", "GRP-UPI-01");

        mockMvc.perform(get("/api/cash-handovers/me").with(authentication(alphaGrpAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.cashInHand").value(3500.00))
            .andExpect(jsonPath("$.cashCollected").value(3500.00))
            .andExpect(jsonPath("$.receipts.length()").value(2));

        mockMvc.perform(put("/api/cash-handovers/me/declaration")
                .with(authentication(alphaGrpAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"branchId": %d, "declaredAmount": 3500.00, "remarks": "Group cash count"}
                    """.formatted(branch1.getId())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("OPEN"))
            .andExpect(jsonPath("$.declaredAmount").value(3500.00));

        assertThat(auditLogRepository.findAll().stream()
            .filter(a -> "sn_group".equals(a.getSchemaName())
                && "cash_handover".equals(a.getTableName())
                && a.getAction() == AuditAction.UPDATE)
            .toList()).hasSize(1);

        mockMvc.perform(post("/api/cash-handovers/confirm")
                .with(authentication(cashierGrpAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"agentUserId": %d, "branchId": %d, "expectedAmount": 3500.00, "cashHanded": 3000.00, "remarks": "Left 500 in group bag"}
                    """.formatted(agentAlpha.getId(), branch1.getId())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("SHORT"))
            .andExpect(jsonPath("$.shortfall").value(500.00));

        assertThat(groupHandovers.findAll()).hasSize(1);
        assertThat(groupHandovers.findAll().getFirst().getShortfall()).isEqualByComparingTo("500.00");
        List<GroupJournalEntry> groupEntries = groupJournalEntries.findAll().stream()
            .filter(e -> e.getEntryType() == JournalEntryType.HANDOVER)
            .toList();
        assertThat(groupEntries).hasSize(1);
        assertThat(groupEntries.getFirst().getLoanId()).isNull();
        assertThat(auditLogRepository.findAll().stream()
            .filter(a -> "sn_group".equals(a.getSchemaName())
                && "cash_handover".equals(a.getTableName())
                && a.getAction() == AuditAction.POST)
            .toList()).hasSize(1);

        assertThat(businessHandovers.findAll()).isEmpty();
        assertThat(businessJournalEntries.findAll().stream()
            .filter(e -> e.getEntryType() == JournalEntryType.HANDOVER).toList()).isEmpty();
    }

    @Test // I20: concurrent confirm threads (no row yet) -> one 200, one 409, one HANDOVER entry
    void concurrentConfirmThreadsAllowOnlyOneConfirm() throws Exception {
        Authentication alphaAuth = agentAuth(agentAlpha.getId(), branch1.getId(), LoanType.BUSINESS);
        postReceipt(alphaAuth, bizLoanB1.getId(), "1500.00", "CASH", null);

        Authentication c1 = cashierAuth(cashierOne.getId(), Set.of(branch1.getId()), DataScope.ALL, LoanType.BUSINESS);
        Authentication c2 = cashierAuth(agentBeta.getId(), Set.of(branch1.getId()), DataScope.ALL, LoanType.BUSINESS);

        String body = """
            {"agentUserId": %d, "branchId": %d, "expectedAmount": 1500.00, "cashHanded": 1500.00}
            """.formatted(agentAlpha.getId(), branch1.getId());

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> task1 = () -> runConfirm(c1, body, ready, go);
            Callable<Integer> task2 = () -> runConfirm(c2, body, ready, go);
            Future<Integer> f1 = pool.submit(task1);
            Future<Integer> f2 = pool.submit(task2);
            ready.await();
            go.countDown();
            List<Integer> statuses = List.of(f1.get(), f2.get());
            assertThat(statuses).containsExactlyInAnyOrder(200, 409);
        } finally {
            pool.shutdownNow();
        }

        List<BusinessJournalEntry> entries = businessJournalEntries.findAll().stream()
            .filter(e -> e.getEntryType() == JournalEntryType.HANDOVER)
            .toList();
        assertThat(entries).hasSize(1);
    }

    @Test // I20b: declare first, then two cashiers confirm concurrently -> one 200, one 409 HANDOVER_ALREADY_CONFIRMED
    void concurrentConfirmAfterDeclareAllowsOnlyOneConfirm() throws Exception {
        Authentication alphaAuth = agentAuth(agentAlpha.getId(), branch1.getId(), LoanType.BUSINESS);
        postReceipt(alphaAuth, bizLoanB1.getId(), "1500.00", "CASH", null);

        mockMvc.perform(put("/api/cash-handovers/me/declaration")
                .with(authentication(alphaAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"branchId": %d, "declaredAmount": 1500.00, "remarks": "Ready for handover"}
                    """.formatted(branch1.getId())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("OPEN"));

        Authentication c1 = cashierAuth(cashierOne.getId(), Set.of(branch1.getId()), DataScope.ALL, LoanType.BUSINESS);
        Authentication c2 = cashierAuth(agentBeta.getId(), Set.of(branch1.getId()), DataScope.ALL, LoanType.BUSINESS);

        String body = """
            {"agentUserId": %d, "branchId": %d, "expectedAmount": 1500.00, "cashHanded": 1500.00}
            """.formatted(agentAlpha.getId(), branch1.getId());

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<MvcResult> f1 = pool.submit(() -> runConfirmResult(c1, body, ready, go));
            Future<MvcResult> f2 = pool.submit(() -> runConfirmResult(c2, body, ready, go));
            ready.await();
            go.countDown();
            List<MvcResult> results = List.of(f1.get(), f2.get());
            List<Integer> statuses = results.stream().map(r -> r.getResponse().getStatus()).toList();
            assertThat(statuses).containsExactlyInAnyOrder(200, 409);
            MvcResult conflict = results.stream()
                .filter(r -> r.getResponse().getStatus() == 409)
                .findFirst().orElseThrow();
            assertThat(objectMapper.readTree(conflict.getResponse().getContentAsString()).get("code").asString())
                .isEqualTo("HANDOVER_ALREADY_CONFIRMED");
        } finally {
            pool.shutdownNow();
        }

        assertThat(businessJournalEntries.findAll().stream()
            .filter(e -> e.getEntryType() == JournalEntryType.HANDOVER)
            .toList()).hasSize(1);
        BusinessCashHandover row = businessHandovers.findByAgentUserIdAndHandoverDate(agentAlpha.getId(), DAY1)
            .orElseThrow();
        assertThat(row.getStatus()).isEqualTo(HandoverStatus.CONFIRMED);
        assertThat(row.getCashHanded()).isEqualByComparingTo("1500.00");
    }

    @Test // I20c: declare and confirm run concurrently -> row ends CONFIRMED with figures intact, never reset to OPEN
    void concurrentDeclareAndConfirmNeverResetsConfirmedRow() throws Exception {
        Authentication alphaAuth = agentAuth(agentAlpha.getId(), branch1.getId(), LoanType.BUSINESS);
        postReceipt(alphaAuth, bizLoanB1.getId(), "1500.00", "CASH", null);

        mockMvc.perform(put("/api/cash-handovers/me/declaration")
                .with(authentication(alphaAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"branchId": %d, "declaredAmount": 1400.00, "remarks": "Initial count"}
                    """.formatted(branch1.getId())))
            .andExpect(status().isOk());

        Authentication cashierAuth = cashierAuth(cashierOne.getId(), Set.of(branch1.getId()), DataScope.ALL, LoanType.BUSINESS);
        String declareBody = """
            {"branchId": %d, "declaredAmount": 1500.00, "remarks": "Updated concurrent count"}
            """.formatted(branch1.getId());
        String confirmBody = """
            {"agentUserId": %d, "branchId": %d, "expectedAmount": 1500.00, "cashHanded": 1500.00}
            """.formatted(agentAlpha.getId(), branch1.getId());

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<MvcResult> fDeclare = pool.submit(() -> runDeclareResult(alphaAuth, declareBody, ready, go));
            Future<MvcResult> fConfirm = pool.submit(() -> runConfirmResult(cashierAuth, confirmBody, ready, go));
            ready.await();
            go.countDown();
            MvcResult declareRes = fDeclare.get();
            MvcResult confirmRes = fConfirm.get();
            assertThat(confirmRes.getResponse().getStatus()).isEqualTo(200);
            int declareStatus = declareRes.getResponse().getStatus();
            assertThat(declareStatus).isIn(200, 409);
            if (declareStatus == 409) {
                assertThat(objectMapper.readTree(declareRes.getResponse().getContentAsString()).get("code").asString())
                    .isEqualTo("HANDOVER_ALREADY_CONFIRMED");
            }
        } finally {
            pool.shutdownNow();
        }

        BusinessCashHandover row = businessHandovers.findByAgentUserIdAndHandoverDate(agentAlpha.getId(), DAY1)
            .orElseThrow();
        assertThat(row.getStatus()).isEqualTo(HandoverStatus.CONFIRMED);
        assertThat(row.getCashCollected()).isEqualByComparingTo("1500.00");
        assertThat(row.getCashHanded()).isEqualByComparingTo("1500.00");
        assertThat(row.getShortfall()).isEqualByComparingTo("0.00");
        assertThat(row.getReceivedBy()).isEqualTo(cashierOne.getId());
        assertThat(businessJournalEntries.findAll().stream()
            .filter(e -> e.getEntryType() == JournalEntryType.HANDOVER)
            .toList()).hasSize(1);
    }

    @Test // I20d: two declarations at once with no row yet (double tap) -> both 200, exactly one OPEN row
    void concurrentFirstDeclarationsCreateOneRowWithoutError() throws Exception {
        Authentication alphaAuth = agentAuth(agentAlpha.getId(), branch1.getId(), LoanType.BUSINESS);
        postReceipt(alphaAuth, bizLoanB1.getId(), "1500.00", "CASH", null);
        String body = """
            {"branchId": %d, "declaredAmount": 1500.00, "remarks": "Double tap"}
            """.formatted(branch1.getId());

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<MvcResult> f1 = pool.submit(() -> runDeclareResult(alphaAuth, body, ready, go));
            Future<MvcResult> f2 = pool.submit(() -> runDeclareResult(alphaAuth, body, ready, go));
            ready.await();
            go.countDown();
            assertThat(List.of(f1.get().getResponse().getStatus(), f2.get().getResponse().getStatus()))
                .containsExactly(200, 200);
        } finally {
            pool.shutdownNow();
        }

        assertThat(businessHandovers.findAll()).hasSize(1);
        BusinessCashHandover row = businessHandovers.findByAgentUserIdAndHandoverDate(agentAlpha.getId(), DAY1)
            .orElseThrow();
        assertThat(row.getStatus()).isEqualTo(HandoverStatus.OPEN);
        assertThat(row.getDeclaredAmount()).isEqualByComparingTo("1500.00");
        assertThat(row.getCreatedBy()).isEqualTo(agentAlpha.getId());
    }

    @Test // I20e: declare and confirm at once with no row yet -> confirm 200, declare 200 or 409, one HANDOVER entry
    void concurrentFirstDeclareAndConfirmWithoutRowSucceeds() throws Exception {
        Authentication alphaAuth = agentAuth(agentAlpha.getId(), branch1.getId(), LoanType.BUSINESS);
        postReceipt(alphaAuth, bizLoanB1.getId(), "1500.00", "CASH", null);
        Authentication cashierAuth = cashierAuth(cashierOne.getId(), Set.of(branch1.getId()), DataScope.ALL, LoanType.BUSINESS);
        String declareBody = """
            {"branchId": %d, "declaredAmount": 1500.00, "remarks": "First action of the day"}
            """.formatted(branch1.getId());
        String confirmBody = """
            {"agentUserId": %d, "branchId": %d, "expectedAmount": 1500.00, "cashHanded": 1500.00}
            """.formatted(agentAlpha.getId(), branch1.getId());

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<MvcResult> fDeclare = pool.submit(() -> runDeclareResult(alphaAuth, declareBody, ready, go));
            Future<MvcResult> fConfirm = pool.submit(() -> runConfirmResult(cashierAuth, confirmBody, ready, go));
            ready.await();
            go.countDown();
            assertThat(fConfirm.get().getResponse().getStatus()).isEqualTo(200);
            MvcResult declareRes = fDeclare.get();
            assertThat(declareRes.getResponse().getStatus()).isIn(200, 409);
            if (declareRes.getResponse().getStatus() == 409) {
                assertThat(objectMapper.readTree(declareRes.getResponse().getContentAsString()).get("code").asString())
                    .isEqualTo("HANDOVER_ALREADY_CONFIRMED");
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(businessHandovers.findAll()).hasSize(1);
        BusinessCashHandover row = businessHandovers.findByAgentUserIdAndHandoverDate(agentAlpha.getId(), DAY1)
            .orElseThrow();
        assertThat(row.getStatus()).isEqualTo(HandoverStatus.CONFIRMED);
        assertThat(row.getCashHanded()).isEqualByComparingTo("1500.00");
        assertThat(businessJournalEntries.findAll().stream()
            .filter(e -> e.getEntryType() == JournalEntryType.HANDOVER)
            .toList()).hasSize(1);
    }

    private MvcResult runConfirmResult(Authentication auth, String body, CountDownLatch ready, CountDownLatch go) throws Exception {
        ready.countDown();
        go.await();
        return mockMvc.perform(post("/api/cash-handovers/confirm")
                .with(authentication(auth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andReturn();
    }

    private MvcResult runDeclareResult(Authentication auth, String body, CountDownLatch ready, CountDownLatch go) throws Exception {
        ready.countDown();
        go.await();
        return mockMvc.perform(put("/api/cash-handovers/me/declaration")
                .with(authentication(auth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andReturn();
    }

    private int runConfirm(Authentication auth, String body, CountDownLatch ready, CountDownLatch go) throws Exception {
        ready.countDown();
        go.await();
        return mockMvc.perform(post("/api/cash-handovers/confirm")
                .with(authentication(auth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andReturn().getResponse().getStatus();
    }

    private void postReceipt(Authentication auth, Long loanId, String amount, String mode, String ref) throws Exception {
        String refJson = ref == null ? "null" : "\"" + ref + "\"";
        mockMvc.perform(post("/api/loans/{id}/receipts", loanId)
                .with(authentication(auth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId": "%s", "amount": %s, "mode": "%s", "reference": %s}
                    """.formatted(UUID.randomUUID(), amount, mode, refJson)))
            .andExpect(status().isCreated());
    }

    private void setLimit(String limit) {
        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        jdbc.update("UPDATE sn_core.app_setting SET setting_value = ? WHERE setting_key = 'cash.limit_per_agent'", limit);
    }

    private static BigDecimal balanceOf(TrialBalance tb, AccountCode code) {
        return tb.rows().stream()
            .filter(r -> code.code().equals(r.accountCode()))
            .map(TrialBalanceRow::balance)
            .findFirst().orElseThrow();
    }

    private static Authentication agentAuth(Long userId, Long branchId, LoanType loanType) {
        return AccessAuthentications.from(
            new AccessClaims(userId, loanType, Set.of(branchId), Map.of(
                CollectionPermissions.COLLECTION_RECORD, DataScope.BRANCH,
                CollectionPermissions.COLLECTION_VIEW, DataScope.BRANCH,
                CashHandoverPermissions.CASH_HANDOVER_VIEW, DataScope.OWN,
                CashHandoverPermissions.CASH_HANDOVER_SUBMIT, DataScope.OWN)),
            "agent." + userId, "Agent " + userId);
    }

    private static Authentication cashierAuth(Long userId, Set<Long> branchIds, DataScope scope, LoanType loanType) {
        return AccessAuthentications.from(
            new AccessClaims(userId, loanType, branchIds, Map.of(
                CashHandoverPermissions.CASH_HANDOVER_VIEW, scope,
                CashHandoverPermissions.CASH_HANDOVER_CONFIRM, scope)),
            "cashier." + userId, "Cashier " + userId);
    }

    private Branch createBranch(Long regionId, String code, String name) {
        Branch b = new Branch();
        b.setRegionId(regionId);
        b.setCode(code);
        b.setName(name);
        b.setLoanType(RoleLoanType.BOTH);
        b.setReceiptPrefix(code);
        b.setActive(true);
        return branchRepository.saveAndFlush(b);
    }

    private User createStaff(String username, String firstName, String lastName, Long branchId) {
        UserLogin login = new UserLogin();
        login.setUsername(username);
        login.setPasswordHash("!unused!");
        login.setMustResetPassword(false);
        login.setActive(true);
        login = userLoginRepository.saveAndFlush(login);

        User user = new User();
        user.setLoginId(login.getId());
        user.setFirstName(firstName);
        user.setLastName(lastName);
        user.setActive(true);
        user = userRepository.saveAndFlush(user);

        UserBranch ub = new UserBranch();
        ub.setUserId(user.getId());
        ub.setBranchId(branchId);
        ub.setPrimaryBranch(true);
        userBranchRepository.saveAndFlush(ub);

        Long staffUserId = user.getId();
        roleRepository.findByCode("ADMIN").ifPresent(adminRole -> {
            UserRole ur = new UserRole();
            ur.setUserId(staffUserId);
            ur.setRoleId(adminRole.getId());
            userRoleRepository.saveAndFlush(ur);
        });
        return user;
    }

    private BusinessLoanAccount createBusinessLoan(Long appId, String loanNumber, Long branchId, Long productId) {
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        long borrowerId = TestCustomers.insert(migrateJdbc, branchId);
        BusinessLoanAccount loan = new BusinessLoanAccount();
        loan.setApplicationId(TestBusinessApplications.insert(migrateJdbc, borrowerId, branchId));
        loan.setLoanNumber(loanNumber);
        loan.setBorrowerId(borrowerId);
        loan.setBranchId(branchId);
        loan.setProductId(productId);
        loan.setPrincipal(new BigDecimal("20000.00"));
        loan.setInterestRate(new BigDecimal("1.5000"));
        loan.setRateBasis(RateBasis.MONTHLY);
        loan.setInterestMethod(InterestMethod.FLAT);
        loan.setTenureMonths(6);
        loan.setRepaymentFrequency(RepaymentFrequency.MONTHLY);
        loan.setTotalInterest(new BigDecimal("1800.00"));
        loan.setTotalReceivable(new BigDecimal("21800.00"));
        loan.setInstalmentAmount(new BigDecimal("21800.00"));
        loan.setInstalmentCount(1);
        loan.setDisbursedOn(DISBURSED_ON);
        loan.setStartDate(DISBURSED_ON.plusDays(1));
        loan.setEndDate(DAY1);
        loan.setStatus(LoanStatus.ACTIVE);
        loan.setStatusChangedAt(AppTime.now(mutableClock));
        loan.setCachedOutstanding(Money.scale(new BigDecimal("21800.00")));
        BusinessLoanAccount saved = businessAccounts.saveAndFlush(loan);

        BusinessLoanInstallment inst = new BusinessLoanInstallment();
        inst.setLoanId(saved.getId());
        inst.setSeqNo(1);
        inst.setDueDate(DAY1);
        inst.setPrincipalDue(new BigDecimal("20000.00"));
        inst.setInterestDue(new BigDecimal("1800.00"));
        inst.setAmountDue(new BigDecimal("21800.00"));
        inst.setPaidAmount(BigDecimal.ZERO);
        inst.setStatus(InstallmentStatus.PENDING);
        businessInstallments.saveAndFlush(inst);
        return saved;
    }

    private GroupLoanAccount createGroupLoan(Long appId, String loanNumber, Long branchId, Long productId) {
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        long memberId = TestGroupApplications.insertMember(migrateJdbc, branchId);
        long realAppId = TestGroupApplications.insert(migrateJdbc, memberId, branchId, productId);
        GroupLoanAccount loan = new GroupLoanAccount();
        loan.setApplicationId(realAppId);
        loan.setLoanNumber(loanNumber);
        loan.setBorrowerId(memberId);
        loan.setBranchId(branchId);
        loan.setProductId(productId);
        loan.setPrincipal(new BigDecimal("10000.00"));
        loan.setInterestRate(new BigDecimal("1.5000"));
        loan.setRateBasis(RateBasis.MONTHLY);
        loan.setInterestMethod(InterestMethod.FLAT);
        loan.setTenureMonths(6);
        loan.setRepaymentFrequency(RepaymentFrequency.MONTHLY);
        loan.setTotalInterest(new BigDecimal("900.00"));
        loan.setTotalReceivable(new BigDecimal("10900.00"));
        loan.setInstalmentAmount(new BigDecimal("10900.00"));
        loan.setInstalmentCount(1);
        loan.setDisbursedOn(DISBURSED_ON);
        loan.setStartDate(DISBURSED_ON.plusDays(1));
        loan.setEndDate(DAY1);
        loan.setStatus(LoanStatus.ACTIVE);
        loan.setStatusChangedAt(AppTime.now(mutableClock));
        loan.setCachedOutstanding(Money.scale(new BigDecimal("10900.00")));
        GroupLoanAccount saved = groupAccounts.saveAndFlush(loan);

        GroupLoanInstallment inst = new GroupLoanInstallment();
        inst.setLoanId(saved.getId());
        inst.setSeqNo(1);
        inst.setDueDate(DAY1);
        inst.setPrincipalDue(new BigDecimal("10000.00"));
        inst.setInterestDue(new BigDecimal("900.00"));
        inst.setAmountDue(new BigDecimal("10900.00"));
        inst.setPaidAmount(BigDecimal.ZERO);
        inst.setStatus(InstallmentStatus.PENDING);
        groupInstallments.saveAndFlush(inst);
        return saved;
    }
}
