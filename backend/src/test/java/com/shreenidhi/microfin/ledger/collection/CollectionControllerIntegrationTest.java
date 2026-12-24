package com.shreenidhi.microfin.ledger.collection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.business.agents.domain.AgentLoanAssignment;
import com.shreenidhi.microfin.business.agents.domain.AgentLoanAssignmentRepository;
import com.shreenidhi.microfin.business.agents.domain.AssignmentEndReason;
import com.shreenidhi.microfin.business.agents.domain.AssignmentKind;
import com.shreenidhi.microfin.business.applications.TestBusinessApplications;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.AccessAuthentications;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.core.auth.AccountPermissions;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.accounts.ChartOfAccounts;
import com.shreenidhi.microfin.core.accounts.api.AccountCode;
import com.shreenidhi.microfin.core.identity.domain.Role;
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
import com.shreenidhi.microfin.core.products.domain.LoanProductRepository;
import com.shreenidhi.microfin.ledger.domain.AllocationKind;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.Direction;
import com.shreenidhi.microfin.ledger.domain.InstallmentStatus;
import com.shreenidhi.microfin.ledger.domain.InterestMethod;
import com.shreenidhi.microfin.ledger.domain.JournalEntryType;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import com.shreenidhi.microfin.ledger.domain.ReceiptStatus;
import com.shreenidhi.microfin.ledger.domain.RepaymentFrequency;
import com.shreenidhi.microfin.ledger.domain.business.BusinessJournalEntry;
import com.shreenidhi.microfin.ledger.domain.business.BusinessJournalEntryRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessJournalLine;
import com.shreenidhi.microfin.ledger.domain.business.BusinessJournalLineRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAllocation;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAllocationRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanCharge;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanChargeRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallment;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanReceipt;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanReceiptRepository;
import com.shreenidhi.microfin.group.applications.TestGroupApplications;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccount;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanInstallment;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanReceipt;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanReceiptRepository;
import com.shreenidhi.microfin.ledger.posting.CollectionPermissions;
import jakarta.persistence.EntityManagerFactory;
import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Integration tests I2–I11 for Collection screen endpoints. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class CollectionControllerIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired MySQLContainer mysqlContainer;
    @Autowired EntityManagerFactory entityManagerFactory;
    @Autowired Clock clock;
    @Autowired ChartOfAccounts chartOfAccounts;

    @Autowired StateRepository stateRepository;
    @Autowired RegionRepository regionRepository;
    @Autowired BranchRepository branchRepository;
    @Autowired UserLoginRepository userLoginRepository;
    @Autowired UserRepository userRepository;
    @Autowired UserBranchRepository userBranchRepository;
    @Autowired UserRoleRepository userRoleRepository;
    @Autowired RoleRepository roleRepository;
    @Autowired LoanProductRepository loanProductRepository;
    @Autowired AgentLoanAssignmentRepository assignmentRepository;

    @Autowired BusinessLoanAccountRepository bizAccounts;
    @Autowired BusinessLoanInstallmentRepository bizInstallments;
    @Autowired BusinessLoanChargeRepository bizCharges;
    @Autowired BusinessLoanReceiptRepository bizReceipts;
    @Autowired BusinessLoanAllocationRepository bizAllocations;
    @Autowired BusinessJournalEntryRepository bizJournalEntries;
    @Autowired BusinessJournalLineRepository bizJournalLines;

    @Autowired GroupLoanAccountRepository grpAccounts;
    @Autowired GroupLoanInstallmentRepository grpInstallments;
    @Autowired GroupLoanReceiptRepository grpReceipts;

    private JdbcTemplate jdbc;
    private LocalDate today;
    private Branch branch1;
    private Branch branch2;
    private User agent1;
    private User agent2;
    private User inactiveAgent;
    private Long bizProdId;
    private Long grpProdId;

    @BeforeEach
    void setUp() {
        jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        cleanAll();
        JobActor.set(SystemUser.ID);
        today = AppTime.today(clock);

        State state = new State();
        state.setCode("KA");
        state.setName("Karnataka");
        state = stateRepository.saveAndFlush(state);

        Region region = new Region();
        region.setStateId(state.getId());
        region.setCode("BLR");
        region.setName("Bengaluru");
        region = regionRepository.saveAndFlush(region);

        branch1 = createBranch(region.getId(), "B001", "Bengaluru Main", RoleLoanType.BOTH);
        branch2 = createBranch(region.getId(), "B002", "Mysuru Branch", RoleLoanType.BOTH);

        agent1 = createStaff("t20.a1", "Arjun", "One", branch1.getId(), true);
        agent2 = createStaff("t20.a2", "Bala", "Two", branch1.getId(), true);
        inactiveAgent = createStaff("t20.off", "Inactive", "Agent", branch1.getId(), false);

        bizProdId = loanProductRepository.findByLoanTypeAndActiveTrueOrderByNameAsc(LoanType.BUSINESS)
            .getFirst().getId();
        grpProdId = loanProductRepository.findByLoanTypeAndActiveTrueOrderByNameAsc(LoanType.GROUP)
            .getFirst().getId();
    }

    @AfterEach
    void tearDown() {
        JobActor.clear();
        // I9 gives the system user a role and a branch; other test classes share this database
        jdbc.update("DELETE ur FROM sn_core.user_role ur JOIN sn_core.roles r ON r.id = ur.role_id WHERE r.code = 'T20_COLLECTOR'");
        jdbc.update("DELETE FROM sn_core.user_branch WHERE user_id = ?", SystemUser.ID);
    }

    @Test // I2 + I3
    void enforcesScopesOwnOutsideBranchCashInHandAndMatchesDuesMathWithinQueryBudget() throws Exception {
        Long c1 = insertCustomer("CUST-101", "Asha Devi", "9845011122", branch1.getId(), 1);
        Long c2 = insertCustomer("CUST-102", "Ravi Kumar", "9845022233", branch2.getId(), 2);

        // Loan 1 in branch1: overdue EMI + today EMI + penalty + partial receipt today -> PARTIAL
        BusinessLoanAccount l1 = saveBizLoan("BL-101", c1, branch1.getId(), LoanStatus.OVERDUE, today.plusDays(30));
        BusinessLoanInstallment l1i1 = saveInst(l1.getId(), 1, today.minusDays(5), "1000.00", "200.00", InstallmentStatus.OVERDUE);
        saveInst(l1.getId(), 2, today, "1000.00", "0.00", InstallmentStatus.PENDING);
        saveCharge(l1.getId(), ChargeType.PENALTY, "50.00", today.minusDays(2), null);
        BusinessLoanReceipt rTodayCash = saveReceipt(l1.getId(), "RCP-201", "200.00", today, PaymentMode.CASH,
            agent1.getId(), null);
        saveAlloc(rTodayCash.getId(), l1i1.getId(), AllocationKind.PRINCIPAL, "200.00");

        // Loan 2 in branch2 (outside agent1's branchIds): agent1 holds it via cover -> OWN sees it
        BusinessLoanAccount l2 = saveBizLoan("BL-102", c2, branch2.getId(), LoanStatus.ACTIVE, today.plusDays(20));
        saveInst(l2.getId(), 1, today, "750.00", "0.00", InstallmentStatus.PENDING);
        // UPI receipt today does not enter cashCollectedByMeToday; prior-day CASH reversal today subtracts from CashInHand
        saveReceipt(l2.getId(), "RCP-202", "100.00", today, PaymentMode.UPI, agent1.getId(), null);

        assign(l1.getId(), agent1.getId(), AssignmentKind.PERMANENT, today.minusDays(10), null);
        assign(l2.getId(), agent1.getId(), AssignmentKind.TEMPORARY, today.minusDays(2), today.plusDays(2));

        // Seed CASH_IN_HAND journal lines on today for agent1: +200.00 debit, -50.00 credit (prior-day CASH reversal) = 150.00
        long cashAcctId = chartOfAccounts.idOf(AccountCode.CASH_IN_HAND);
        saveCashJournal(today, l1.getId(), agent1.getId(), cashAcctId, Direction.DEBIT, "200.00", "j1", 101L);
        saveCashJournal(today, l2.getId(), agent1.getId(), cashAcctId, Direction.CREDIT, "50.00", "j2", 102L);

        Authentication allAuth = auth(agent1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
            Map.of(CollectionPermissions.COLLECTION_VIEW, DataScope.ALL));
        Authentication branchAuth = auth(agent1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
            Map.of(CollectionPermissions.COLLECTION_VIEW, DataScope.BRANCH));
        Authentication ownAuth = auth(agent1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
            Map.of(CollectionPermissions.COLLECTION_VIEW, DataScope.OWN));

        // ALL sees both branches
        mockMvc.perform(get("/api/collection/dues").with(authentication(allAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(2));

        // BRANCH sees branch1 only, 403 on foreign branch2
        mockMvc.perform(get("/api/collection/dues").with(authentication(branchAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.content[0].loanNumber").value("BL-101"));
        mockMvc.perform(get("/api/collection/dues").param("branchId", branch2.getId().toString())
                .with(authentication(branchAuth)))
            .andExpect(status().isForbidden());

        // I2: summary follows the same scope (ALL = both branches, BRANCH = branch1, foreign branch -> 403)
        mockMvc.perform(get("/api/collection/summary").with(authentication(allAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.loansDueCount").value(2))
            .andExpect(jsonPath("$.totalDue").value(2600.00));
        mockMvc.perform(get("/api/collection/summary").with(authentication(branchAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.loansDueCount").value(1))
            .andExpect(jsonPath("$.totalDue").value(1850.00));
        mockMvc.perform(get("/api/collection/summary").param("branchId", branch2.getId().toString())
                .with(authentication(branchAuth)))
            .andExpect(status().isForbidden());

        // Rule 2: an OWN user's branchId only narrows the held set, never 403 (also for a branch outside branchIds())
        mockMvc.perform(get("/api/collection/dues").param("branchId", branch2.getId().toString())
                .with(authentication(ownAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.content[0].loanNumber").value("BL-102"));
        mockMvc.perform(get("/api/collection/dues").param("branchId", branch1.getId().toString())
                .with(authentication(ownAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.content[0].loanNumber").value("BL-101"));
        mockMvc.perform(get("/api/collection/summary").param("branchId", branch2.getId().toString())
                .with(authentication(ownAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.loansDueCount").value(1))
            .andExpect(jsonPath("$.totalDue").value(750.00));

        // OWN holds-only sees l1 AND foreign-branch l2; cashCollectedByMeToday = 150.00 (excludes UPI)
        mockMvc.perform(get("/api/collection/summary").with(authentication(ownAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.loansDueCount").value(2))
            .andExpect(jsonPath("$.cashCollectedByMeToday").value(150.00));

        MvcResult ownDuesRes = mockMvc.perform(get("/api/collection/dues").with(authentication(ownAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(2))
            .andExpect(jsonPath("$.content[0].loanNumber").value("BL-101"))
            .andExpect(jsonPath("$.content[0].collectionStatus").value("PARTIAL"))
            .andExpect(jsonPath("$.content[0].overdueEarlierDue").value(800.00))
            .andExpect(jsonPath("$.content[0].todayEmiDue").value(1000.00))
            .andExpect(jsonPath("$.content[0].penaltyDue").value(50.00))
            .andExpect(jsonPath("$.content[0].totalDue").value(1850.00))
            .andReturn();

        // I3: exact parity with GET /api/loans/{id}/dues
        Authentication duesAuth = auth(agent1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
            Map.of(CollectionPermissions.COLLECTION_RECORD, DataScope.ALL));
        JsonNode ownRows = objectMapper.readTree(ownDuesRes.getResponse().getContentAsString()).get("content");
        assertThat(ownRows.size()).isEqualTo(2);
        for (JsonNode rowJson : ownRows) {
            MvcResult singleDuesRes = mockMvc.perform(
                    get("/api/loans/{id}/dues", rowJson.get("loanId").asLong()).with(authentication(duesAuth)))
                .andExpect(status().isOk())
                .andReturn();
            JsonNode singleJson = objectMapper.readTree(singleDuesRes.getResponse().getContentAsString());
            assertThat(rowJson.get("totalDue").decimalValue())
                .isEqualByComparingTo(singleJson.get("totalDue").decimalValue());
            assertThat(rowJson.get("maxCollectible").decimalValue())
                .isEqualByComparingTo(singleJson.get("maxCollectible").decimalValue());
        }

        // I3: 100-row page stays <= 12 prepared SQL statements
        seedBulkBusinessLoans(98, branch1.getId(), c1);
        Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();
        try {
            mockMvc.perform(get("/api/collection/dues").param("size", "100").with(authentication(allAuth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(100));
            assertThat(stats.getPrepareStatementCount()).isLessThanOrEqualTo(12L);
        } finally {
            stats.setStatisticsEnabled(false);
        }
    }

    @Test // I4 + I5 + I6
    void handlesTerminalTodayLoansReversalsSearchStatusesSortAndSummaryCounts() throws Exception {
        Long cFormula = insertCustomer("CUST-201", "Meena Rani", "9845123456", branch1.getId(), 10);
        Long cOther = insertCustomer("CUST-202", "Suresh Patel", "9845999888", branch2.getId(), 11);

        // 1. CLOSED today -> PAID_TODAY, totalDue = 0
        BusinessLoanAccount closedToday = saveBizLoan("CL-001", cFormula, branch1.getId(), LoanStatus.CLOSED, today.plusDays(10));
        saveInst(closedToday.getId(), 1, today, "500.00", "500.00", InstallmentStatus.PAID);
        saveReceipt(closedToday.getId(), "RCP-C1", "500.00", today, PaymentMode.CASH, agent1.getId(), null);

        // 2. FORECLOSED today with remaining rebate balance on instalment -> 0.00 due/outstanding, PAID_TODAY
        BusinessLoanAccount fclToday = saveBizLoan("FC-001", cFormula, branch1.getId(), LoanStatus.FORECLOSED, today.plusDays(60));
        saveInst(fclToday.getId(), 1, today.plusDays(30), "1000.00", "0.00", InstallmentStatus.PENDING);
        saveCharge(fclToday.getId(), ChargeType.REBATE, "-1000.00", today, null);
        saveReceipt(fclToday.getId(), "RCP-F1", "400.00", today, PaymentMode.UPI, agent1.getId(), null);

        // 3. DUE (today EMI only) + back-dated receipt (today - 2) -> not in paidToday
        BusinessLoanAccount dueLoan = saveBizLoan("DU-001", cFormula, branch1.getId(), LoanStatus.ACTIVE, today.plusDays(30));
        saveInst(dueLoan.getId(), 1, today, "600.00", "0.00", InstallmentStatus.PENDING);
        saveReceipt(dueLoan.getId(), "RCP-BACK", "100.00", today.minusDays(2), PaymentMode.CASH, agent1.getId(), null);
        // I4 waiver: a fully waived penalty (T-10 WAIVER row reversing it) leaves no penaltyDue, so the loan stays DUE
        BusinessLoanCharge waived = saveCharge(dueLoan.getId(), ChargeType.PENALTY, "80.00", today.minusDays(1), null);
        saveCharge(dueLoan.getId(), ChargeType.WAIVER, "-80.00", today, waived.getId());

        // 4. Fee-only DUE -> DUE, in default list
        BusinessLoanAccount feeOnly = saveBizLoan("FE-001", cFormula, branch1.getId(), LoanStatus.ACTIVE, today.plusDays(30));
        saveInst(feeOnly.getId(), 1, today.plusDays(20), "500.00", "0.00", InstallmentStatus.PENDING);
        saveCharge(feeOnly.getId(), ChargeType.PROCESSING_FEE, "250.00", today, null);

        // 5. OVERDUE with same-day payment reversed today -> paidToday = 0, totalDue restored
        BusinessLoanAccount sameDayRevLoan = saveBizLoan("OV-001", cFormula, branch1.getId(), LoanStatus.OVERDUE, today.plusDays(30));
        saveInst(sameDayRevLoan.getId(), 1, today.minusDays(3), "900.00", "0.00", InstallmentStatus.OVERDUE);
        BusinessLoanReceipt rSame = saveReceipt(sameDayRevLoan.getId(), "RCP-SD", "900.00", today, PaymentMode.CASH, agent1.getId(), null);
        saveReceipt(sameDayRevLoan.getId(), "REV-SD", "-900.00", today, PaymentMode.CASH, agent1.getId(), rSame.getId());

        // 6. PARTIAL with prior-day receipt reversed today -> paidToday = 300 (> 0), priorDayReversedTodayAmount += 400
        BusinessLoanAccount priorRevLoan = saveBizLoan("PA-001", cFormula, branch1.getId(), LoanStatus.ACTIVE, today.plusDays(30));
        saveInst(priorRevLoan.getId(), 1, today, "1200.00", "300.00", InstallmentStatus.PARTLY_PAID);
        BusinessLoanReceipt rPrior = saveReceipt(priorRevLoan.getId(), "RCP-PR", "400.00", today.minusDays(3), PaymentMode.CASH, agent1.getId(), null);
        saveReceipt(priorRevLoan.getId(), "REV-PR", "-400.00", today, PaymentMode.CASH, agent1.getId(), rPrior.getId());
        saveReceipt(priorRevLoan.getId(), "RCP-PR2", "300.00", today, PaymentMode.CASH, agent1.getId(), null);

        // 7. ADVANCE: future instalment fully PAID
        BusinessLoanAccount advLoan = saveBizLoan("AD-001", cFormula, branch1.getId(), LoanStatus.ACTIVE, today.plusDays(60));
        saveInst(advLoan.getId(), 1, today.plusDays(15), "500.00", "500.00", InstallmentStatus.PAID);

        // 8. NOT_DUE in branch1
        BusinessLoanAccount notDueLoan = saveBizLoan("ND-001", cFormula, branch1.getId(), LoanStatus.ACTIVE, today.plusDays(60));
        saveInst(notDueLoan.getId(), 1, today.plusDays(10), "500.00", "0.00", InstallmentStatus.PENDING);

        // 9. Foreign branch prior-day reversal today -> must NOT enter branch1 user's reversedTodayAmount
        BusinessLoanAccount foreignLoan = saveBizLoan("FG-001", cOther, branch2.getId(), LoanStatus.ACTIVE, today.plusDays(30));
        saveInst(foreignLoan.getId(), 1, today, "500.00", "0.00", InstallmentStatus.PENDING);
        BusinessLoanReceipt rForeignOrig = saveReceipt(foreignLoan.getId(), "RCP-FG", "500.00", today.minusDays(4), PaymentMode.CASH, agent2.getId(), null);
        saveReceipt(foreignLoan.getId(), "REV-FG", "-500.00", today, PaymentMode.CASH, agent2.getId(), rForeignOrig.getId());

        assign(dueLoan.getId(), agent1.getId(), AssignmentKind.PERMANENT, today.minusDays(5), null);
        assign(feeOnly.getId(), agent1.getId(), AssignmentKind.PERMANENT, today.minusDays(5), null);

        Authentication branchAuth = auth(agent1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
            Map.of(CollectionPermissions.COLLECTION_VIEW, DataScope.BRANCH));

        // I4 + I6 summary over branch1: collectedToday = 500 + 400 + 300 = 1200; priorDayReversed = 400; reversedToday = 900 + 400 = 1300; netMovement = 800
        // Loans in branch1: CL-001(PAID_TODAY), FC-001(PAID_TODAY), DU-001(DUE), FE-001(DUE), OV-001(OVERDUE), PA-001(PARTIAL), AD-001(ADVANCE), ND-001(NOT_DUE)
        // Due/paid count = 6, collectedTodayCount = 3, pendingCount = 4
        mockMvc.perform(get("/api/collection/summary").with(authentication(branchAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.collectedToday").value(1200.00))
            .andExpect(jsonPath("$.priorDayReversedTodayAmount").value(400.00))
            .andExpect(jsonPath("$.reversedTodayAmount").value(1300.00))
            .andExpect(jsonPath("$.netMovementToday").value(800.00))
            .andExpect(jsonPath("$.loansDueCount").value(6))
            .andExpect(jsonPath("$.loansCollectedTodayCount").value(3))
            .andExpect(jsonPath("$.loansPendingCount").value(4));

        // I6 heldBy summary narrows counts to agent1's 2 loans (both DUE)
        mockMvc.perform(get("/api/collection/summary").param("heldBy", agent1.getId().toString())
                .with(authentication(branchAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.loansDueCount").value(2))
            .andExpect(jsonPath("$.loansPendingCount").value(2))
            .andExpect(jsonPath("$.loansCollectedTodayCount").value(0));

        // Default dues list returns those 6 default loans (excludes ADVANCE & NOT_DUE), sorted totalDue desc
        mockMvc.perform(get("/api/collection/dues").with(authentication(branchAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(6))
            .andExpect(jsonPath("$.content[0].loanNumber").value("OV-001")) // 900
            .andExpect(jsonPath("$.content[1].loanNumber").value("PA-001")) // 900
            .andExpect(jsonPath("$.content[?(@.loanNumber=='FE-001')].collectionStatus").value("DUE"))
            // closed today by the final payment
            .andExpect(jsonPath("$.content[?(@.loanNumber=='CL-001')].collectionStatus").value("PAID_TODAY"))
            .andExpect(jsonPath("$.content[?(@.loanNumber=='CL-001')].totalDue").value(0.0))
            .andExpect(jsonPath("$.content[?(@.loanNumber=='CL-001')].paidToday").value(500.0))
            // foreclosed today: the rebate left on the rows is not shown as due
            .andExpect(jsonPath("$.content[?(@.loanNumber=='FC-001')].totalDue").value(0.0))
            .andExpect(jsonPath("$.content[?(@.loanNumber=='FC-001')].instalmentOutstanding").value(0.0))
            .andExpect(jsonPath("$.content[?(@.loanNumber=='FC-001')].maxCollectible").value(0.0))
            .andExpect(jsonPath("$.content[?(@.loanNumber=='FC-001')].collectionStatus").value("PAID_TODAY"))
            // waived penalty: no penaltyDue, DUE (not OVERDUE); back-dated receipt is not paidToday
            .andExpect(jsonPath("$.content[?(@.loanNumber=='DU-001')].penaltyDue").value(0.0))
            .andExpect(jsonPath("$.content[?(@.loanNumber=='DU-001')].totalDue").value(600.0))
            .andExpect(jsonPath("$.content[?(@.loanNumber=='DU-001')].paidToday").value(0.0))
            .andExpect(jsonPath("$.content[?(@.loanNumber=='DU-001')].collectionStatus").value("DUE"))
            // same-day reversal nets paidToday to 0 and restores totalDue
            .andExpect(jsonPath("$.content[?(@.loanNumber=='OV-001')].paidToday").value(0.0))
            .andExpect(jsonPath("$.content[?(@.loanNumber=='OV-001')].totalDue").value(900.0))
            .andExpect(jsonPath("$.content[?(@.loanNumber=='OV-001')].collectionStatus").value("OVERDUE"))
            // prior-day reversal today never makes paidToday negative
            .andExpect(jsonPath("$.content[?(@.loanNumber=='PA-001')].paidToday").value(300.0))
            .andExpect(jsonPath("$.content[?(@.loanNumber=='PA-001')].collectionStatus").value("PARTIAL"));

        // I5: sort=overdueInstalments,desc puts the only loan with an overdue instalment first
        mockMvc.perform(get("/api/collection/dues").param("sort", "overdueInstalments,desc")
                .with(authentication(branchAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(6))
            .andExpect(jsonPath("$.content[0].loanNumber").value("OV-001"))
            .andExpect(jsonPath("$.content[0].overdueInstalments").value(1))
            .andExpect(jsonPath("$.content[1].overdueInstalments").value(0));

        // status=ALL includes ADVANCE and NOT_DUE (fast path sort loanNumber,asc)
        mockMvc.perform(get("/api/collection/dues")
                .param("status", "ALL")
                .param("sort", "loanNumber,asc")
                .with(authentication(branchAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(8))
            .andExpect(jsonPath("$.content[0].loanNumber").value("AD-001"))
            .andExpect(jsonPath("$.content[0].collectionStatus").value("ADVANCE"))
            .andExpect(jsonPath("$.content[?(@.loanNumber=='ND-001')].collectionStatus").value("NOT_DUE"));
        mockMvc.perform(get("/api/collection/dues").param("status", "NOT_DUE").with(authentication(branchAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.content[0].loanNumber").value("ND-001"));

        // I5: q by loan number and by customer number
        mockMvc.perform(get("/api/collection/dues").param("status", "ALL").param("q", "nd-001")
                .with(authentication(branchAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.content[0].loanNumber").value("ND-001"));
        mockMvc.perform(get("/api/collection/dues").param("status", "ALL").param("q", "CUST-201")
                .with(authentication(branchAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(8));
        mockMvc.perform(get("/api/collection/dues").param("status", "ALL").param("q", "CUST-202")
                .with(authentication(branchAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(0));

        // I5: q searches loanNumber, borrower name, phone prefix, custNo; invalid q -> 400
        mockMvc.perform(get("/api/collection/dues").param("status", "ALL").param("q", "9845123")
                .with(authentication(branchAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(8));
        mockMvc.perform(get("/api/collection/dues").param("q", "Meena")
                .with(authentication(branchAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(6));
        mockMvc.perform(get("/api/collection/dues").param("q", "98")
                .with(authentication(branchAuth)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_FILTER"));
        mockMvc.perform(get("/api/collection/dues").param("status", "DUE,OVERDUE")
                .with(authentication(branchAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(3));

        // Back-dated receipt appears in /history under today-2
        mockMvc.perform(get("/api/collection/history")
                .param("from", today.minusDays(5).toString())
                .param("to", today.toString())
                .param("q", "RCP-BACK")
                .with(authentication(branchAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test // I7 + I8
    void filtersHistoryByExactOwnHeldPeriodsAndBoundsStatementCountOn5000Receipts() throws Exception {
        Long c1 = insertCustomer("CUST-301", "Kavita Shah", "9845333444", branch1.getId(), 20);
        Long c2 = insertCustomer("CUST-302", "Nitin Rao", "9845333555", branch2.getId(), 21);

        BusinessLoanAccount loanX = saveBizLoan("HX-001", c1, branch1.getId(), LoanStatus.ACTIVE, today.plusDays(60));
        BusinessLoanAccount loanUnheldForeign = saveBizLoan("HX-002", c2, branch2.getId(), LoanStatus.ACTIVE, today.plusDays(60));

        // agent1 held loanX ONLY on [D-5, D-3]
        assignWithEnd(loanX.getId(), agent1.getId(), AssignmentKind.PERMANENT, today.minusDays(5), today.minusDays(3));

        // Receipts on loanX collected by agent2: D-6 (out), D-5..D-3 (in), D-1 (out)
        saveReceipt(loanX.getId(), "HX-D6", "100.00", today.minusDays(6), PaymentMode.CASH, agent2.getId(), null);
        BusinessLoanReceipt rIn = saveReceipt(loanX.getId(), "HX-D4", "200.00", today.minusDays(4), PaymentMode.CHEQUE, agent2.getId(), null);
        saveReceipt(loanX.getId(), "HX-REV", "-200.00", today.minusDays(3), PaymentMode.CHEQUE, agent2.getId(), rIn.getId());
        saveReceipt(loanX.getId(), "HX-D1", "300.00", today.minusDays(1), PaymentMode.CASH, agent2.getId(), null);

        // Receipt on unheld loan in foreign branch collected directly by agent1 -> appears for agent1 OWN
        saveReceipt(loanUnheldForeign.getId(), "HX-OWN", "150.00", today.minusDays(2), PaymentMode.UPI, agent1.getId(), null);

        Authentication ownAuth = auth(agent1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
            Map.of(CollectionPermissions.COLLECTION_VIEW, DataScope.OWN));
        Authentication branchAuth = auth(agent1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
            Map.of(CollectionPermissions.COLLECTION_VIEW, DataScope.BRANCH));

        // I7 exact dates: returns HX-OWN (D-2), HX-REV (D-3), HX-D4 (D-4); excludes HX-D6 & HX-D1
        mockMvc.perform(get("/api/collection/history")
                .param("from", today.minusDays(10).toString())
                .param("to", today.toString())
                .with(authentication(ownAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(3))
            .andExpect(jsonPath("$.content[0].receipt.receiptNumber").value("HX-OWN"))
            .andExpect(jsonPath("$.content[1].receipt.receiptNumber").value("HX-REV"))
            .andExpect(jsonPath("$.content[2].receipt.receiptNumber").value("HX-D4"))
            .andExpect(jsonPath("$.content[2].receipt.status").value("REVERSED"));

        // Rule 2: an OWN user's branchId narrows history too, never 403 (branch2 is outside branchIds())
        mockMvc.perform(get("/api/collection/history")
                .param("from", today.minusDays(10).toString())
                .param("to", today.toString())
                .param("branchId", branch2.getId().toString())
                .with(authentication(ownAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.content[0].receipt.receiptNumber").value("HX-OWN"));
        mockMvc.perform(get("/api/collection/history")
                .param("from", today.minusDays(10).toString())
                .param("to", today.toString())
                .param("branchId", branch1.getId().toString())
                .with(authentication(ownAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(2));

        // includeReversed=false omits HX-D4 and HX-REV -> leaves only HX-OWN
        mockMvc.perform(get("/api/collection/history")
                .param("includeReversed", "false")
                .with(authentication(ownAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.content[0].receipt.receiptNumber").value("HX-OWN"));

        // mode=CHEQUE filters, mode=FOO -> 400
        mockMvc.perform(get("/api/collection/history").param("mode", "CHEQUE").with(authentication(ownAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(2));
        mockMvc.perform(get("/api/collection/history").param("mode", "FOO").with(authentication(ownAuth)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_FILTER"));

        // OWN foreign collectedBy -> 403 SCOPE_NOT_ALLOWED; BRANCH foreign branchId -> 403
        mockMvc.perform(get("/api/collection/history").param("collectedBy", agent2.getId().toString())
                .with(authentication(ownAuth)))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("SCOPE_NOT_ALLOWED"));
        mockMvc.perform(get("/api/collection/history").param("branchId", branch2.getId().toString())
                .with(authentication(branchAuth)))
            .andExpect(status().isForbidden());

        // I8: 5,000 receipts across branch, 300 held loans with 400 held periods -> <= 12 statements (owner 2026-12-23:
        // spec §8.3 needs 11 constant statements per page) & <= pageSize receipt entity loads
        seedBulkHistory5000(branch1.getId(), c1, agent1.getId(), agent2.getId());
        Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();
        try {
            mockMvc.perform(get("/api/collection/history")
                    .param("from", today.minusDays(30).toString())
                    .param("to", today.toString())
                    .param("size", "20")
                    .with(authentication(ownAuth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(20));

            long receiptLoads = stats.getEntityStatistics(BusinessLoanReceipt.class.getName()).getLoadCount();
            assertThat(receiptLoads).isLessThanOrEqualTo(20L);
            assertThat(stats.getPrepareStatementCount()).isLessThanOrEqualTo(12L);
        } finally {
            stats.setStatisticsEnabled(false);
        }
    }

    @Test // I9 + I10 + I11
    void listsScopedCollectorsSupportsGroupFallbackAndEnforcesAuth() throws Exception {
        // Grant active collection.record role (BOTH) to agent1 only
        Role collectorRole = new Role();
        collectorRole.setCode("T20_COLLECTOR");
        collectorRole.setName("T20 Collector");
        collectorRole.setLoanType(RoleLoanType.BOTH);
        collectorRole.setActive(true);
        collectorRole = roleRepository.saveAndFlush(collectorRole);
        jdbc.update("""
            INSERT INTO sn_core.role_permission (role_id, permission_id, scope, created_at, created_by)
            SELECT ?, id, 'BRANCH', NOW(3), 1 FROM sn_core.permission WHERE code = 'collection.record'
            """, collectorRole.getId());
        UserRole ur1 = new UserRole();
        ur1.setUserId(agent1.getId());
        ur1.setRoleId(collectorRole.getId());
        userRoleRepository.saveAndFlush(ur1);

        UserRole ur2 = new UserRole();
        ur2.setUserId(inactiveAgent.getId());
        ur2.setRoleId(collectorRole.getId());
        userRoleRepository.saveAndFlush(ur2);

        // The system user holds the same role in the same branch and must still be left out
        jdbc.update("INSERT INTO sn_core.user_role (user_id, role_id, created_at, created_by) VALUES (?, ?, NOW(3), 1)",
            SystemUser.ID, collectorRole.getId());
        jdbc.update(
            "INSERT INTO sn_core.user_branch (user_id, branch_id, primary_branch, created_at, created_by) "
                + "VALUES (?, ?, 0, NOW(3), 1)",
            SystemUser.ID, branch1.getId());

        // I9: BRANCH own branch -> agent1 only (excludes inactive & system); foreign -> 403; no branchId -> 400
        Authentication branchAuth = auth(agent1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
            Map.of(CollectionPermissions.COLLECTION_VIEW, DataScope.BRANCH));
        mockMvc.perform(get("/api/collection/filters/collectors").param("branchId", branch1.getId().toString())
                .with(authentication(branchAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].id").value(agent1.getId()));
        mockMvc.perform(get("/api/collection/filters/collectors").param("branchId", branch2.getId().toString())
                .with(authentication(branchAuth)))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/collection/filters/collectors").with(authentication(branchAuth)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_FILTER"));

        // ALL user with zero user_branch rows -> all active workspace branches + any branch's collectors
        Authentication allNoBranchUser = auth(agent2.getId(), LoanType.BUSINESS, Set.of(),
            Map.of(CollectionPermissions.COLLECTION_VIEW, DataScope.ALL,
                   AccountPermissions.ACCOUNT_BRANCHES, DataScope.ALL));
        mockMvc.perform(get("/api/me/branches").param("permission", "collection.view")
                .with(authentication(allNoBranchUser)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(2));
        mockMvc.perform(get("/api/collection/filters/collectors").param("branchId", branch1.getId().toString())
                .with(authentication(allNoBranchUser)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1));

        // OWN -> []
        Authentication ownAuth = auth(agent1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
            Map.of(CollectionPermissions.COLLECTION_VIEW, DataScope.OWN));
        mockMvc.perform(get("/api/collection/filters/collectors").param("branchId", branch1.getId().toString())
                .with(authentication(ownAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(0));

        // I9 + I10: GROUP workspace collectors + GROUP dues/history BRANCH vs OWN
        // T-54: a group loan needs a real member and application (fk_loan_account_borrower / _application)
        long grpMemberId = TestGroupApplications.insertMember(jdbc, branch1.getId());
        long grpAppId = TestGroupApplications.insert(jdbc, grpMemberId, branch1.getId(), grpProdId);
        GroupLoanAccount grpLoan = new GroupLoanAccount();
        grpLoan.setApplicationId(grpAppId);
        grpLoan.setLoanNumber("GL-001");
        grpLoan.setBorrowerId(grpMemberId);
        grpLoan.setBranchId(branch1.getId());
        grpLoan.setProductId(grpProdId);
        grpLoan.setPrincipal(new BigDecimal("5000.00"));
        grpLoan.setInterestRate(new BigDecimal("1.5000"));
        grpLoan.setRateBasis(RateBasis.MONTHLY);
        grpLoan.setInterestMethod(InterestMethod.FLAT);
        grpLoan.setTenureMonths(6);
        grpLoan.setRepaymentFrequency(RepaymentFrequency.MONTHLY);
        grpLoan.setTotalInterest(BigDecimal.ZERO);
        grpLoan.setTotalReceivable(new BigDecimal("5000.00"));
        grpLoan.setInstalmentAmount(new BigDecimal("1000.00"));
        grpLoan.setInstalmentCount(5);
        grpLoan.setDisbursedOn(today.minusDays(30));
        grpLoan.setStartDate(today);
        grpLoan.setEndDate(today.plusDays(120));
        grpLoan.setStatus(LoanStatus.ACTIVE);
        grpLoan.setStatusChangedAt(LocalDateTime.of(today, java.time.LocalTime.NOON));
        grpLoan = grpAccounts.saveAndFlush(grpLoan);

        GroupLoanInstallment gi = new GroupLoanInstallment();
        gi.setLoanId(grpLoan.getId());
        gi.setSeqNo(1);
        gi.setDueDate(today);
        gi.setPrincipalDue(new BigDecimal("1000.00"));
        gi.setInterestDue(BigDecimal.ZERO);
        gi.setAmountDue(new BigDecimal("1000.00"));
        gi.setPaidAmount(BigDecimal.ZERO);
        gi.setStatus(InstallmentStatus.PENDING);
        grpInstallments.saveAndFlush(gi);

        GroupLoanReceipt gr = new GroupLoanReceipt();
        gr.setLoanId(grpLoan.getId());
        gr.setReceiptNumber("GRCP-1");
        gr.setRequestId("greq-1");
        gr.setReceiptDate(today.minusDays(1));
        gr.setRecordedAt(LocalDateTime.of(today.minusDays(1), java.time.LocalTime.NOON));
        gr.setAmount(new BigDecimal("250.00"));
        gr.setMode(PaymentMode.CASH);
        gr.setStatus(ReceiptStatus.POSTED);
        gr.setCollectedBy(agent1.getId());
        gr.setRecordedBy(agent1.getId());
        gr.setOutstandingAfter(BigDecimal.ZERO);
        gr.setInstalmentDueAfter(BigDecimal.ZERO);
        gr.setChargesDueAfter(BigDecimal.ZERO);
        grpReceipts.saveAndFlush(gr);

        Authentication grpBranch = auth(agent1.getId(), LoanType.GROUP, Set.of(branch1.getId()),
            Map.of(CollectionPermissions.COLLECTION_VIEW, DataScope.BRANCH));
        Authentication grpOwn = auth(agent1.getId(), LoanType.GROUP, Set.of(branch1.getId()),
            Map.of(CollectionPermissions.COLLECTION_VIEW, DataScope.OWN));

        mockMvc.perform(get("/api/collection/filters/collectors").param("branchId", branch1.getId().toString())
                .with(authentication(grpBranch)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1));
        mockMvc.perform(get("/api/collection/dues").with(authentication(grpBranch)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content[0].loanNumber").value("GL-001"))
            .andExpect(jsonPath("$.content[0].borrowerName").value(org.hamcrest.Matchers.matchesPattern("Member\\d+ Synthetic")))
            .andExpect(jsonPath("$.content[0].borrowerPhone").isNotEmpty())
            .andExpect(jsonPath("$.content[0].agentName").doesNotExist());
        // I10: q matches the loan number only; heldBy returns nothing before T-42
        mockMvc.perform(get("/api/collection/dues").param("q", "gl-001").with(authentication(grpBranch)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1));
        mockMvc.perform(get("/api/collection/dues").param("q", "Meena").with(authentication(grpBranch)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(get("/api/collection/dues").param("heldBy", agent1.getId().toString())
                .with(authentication(grpBranch)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(get("/api/collection/summary").param("heldBy", agent1.getId().toString())
                .with(authentication(grpBranch)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.loansDueCount").value(0));
        mockMvc.perform(get("/api/collection/summary").with(authentication(grpOwn)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.loansDueCount").value(0))
            .andExpect(jsonPath("$.totalDue").value(0.0));
        mockMvc.perform(get("/api/collection/dues").with(authentication(grpOwn)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(get("/api/collection/history").with(authentication(grpOwn)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.content[0].receipt.receiptNumber").value("GRCP-1"));

        // I11: 401 anon & 403 without collection.view on all 4 endpoints
        Authentication noPerm = auth(agent1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
            Map.of(CollectionPermissions.COLLECTION_RECORD, DataScope.ALL));
        for (String uri : List.of(
            "/api/collection/summary",
            "/api/collection/dues",
            "/api/collection/history",
            "/api/collection/filters/collectors?branchId=" + branch1.getId())) {
            mockMvc.perform(get(uri)).andExpect(status().isUnauthorized());
            mockMvc.perform(get(uri).with(authentication(noPerm))).andExpect(status().isForbidden());
        }
    }

    private void seedBulkBusinessLoans(int count, Long branchId, Long customerId) {
        // loan_account.application_id has an FK to loan_application since T-34 (V24): one synthetic application per loan.
        jdbc.batchUpdate(
            "INSERT INTO sn_business.loan_application "
                + "(application_number, customer_id, branch_id, product_id, requested_amount, sanctioned_amount, "
                + "interest_rate, rate_basis, interest_method, repayment_frequency, tenure_months, "
                + "terms_accepted, current_stage, stage_status, status, applied_on, created_at, created_by) "
                + "VALUES (?, ?, ?, ?, 1000.00, 1000.00, 1.5000, 'MONTHLY', 'FLAT', 'MONTHLY', 3, "
                + "1, 'DISBURSEMENT', 'DONE', 'DISBURSED', '2026-01-10', ?, 1)",
            IntStream.range(0, count).boxed().toList(),
            500,
            (ps, i) -> {
                ps.setString(1, String.format("T20-APP-%05d", i));
                ps.setLong(2, customerId);
                ps.setLong(3, branchId);
                ps.setLong(4, bizProdId);
                ps.setTimestamp(5, Timestamp.from(Instant.parse("2026-12-01T10:00:00Z")));
            });
        jdbc.batchUpdate(
            "INSERT INTO sn_business.loan_account "
                + "(application_id, loan_number, borrower_id, branch_id, product_id, principal, interest_rate, "
                + "rate_basis, interest_method, tenure_months, repayment_frequency, total_interest, total_receivable, "
                + "instalment_amount, instalment_count, disbursed_on, start_date, end_date, status, status_changed_at, "
                + "created_at, created_by) VALUES ("
                + "(SELECT id FROM sn_business.loan_application WHERE application_number = ?), "
                + "?, ?, ?, ?, 1000.00, 1.5000, 'MONTHLY', 'FLAT', 3, 'MONTHLY', "
                + "0.00, 1000.00, 333.33, 3, ?, ?, ?, 'ACTIVE', ?, ?, 1)",
            IntStream.range(0, count).boxed().toList(),
            500,
            (ps, i) -> {
                ps.setString(1, String.format("T20-APP-%05d", i));
                ps.setString(2, String.format("BLK-%05d", i));
                ps.setLong(3, customerId);
                ps.setLong(4, branchId);
                ps.setLong(5, bizProdId);
                ps.setObject(6, today.minusDays(5));
                ps.setObject(7, today);
                ps.setObject(8, today.plusDays(60));
                ps.setObject(9, LocalDateTime.of(today.minusDays(5), java.time.LocalTime.NOON));
                ps.setTimestamp(10, Timestamp.from(Instant.parse("2026-12-01T10:00:00Z")));
            });
        List<Long> bulkIds = jdbc.queryForList(
            "SELECT id FROM sn_business.loan_account WHERE loan_number LIKE 'BLK-%' ORDER BY id ASC",
            Long.class);
        jdbc.batchUpdate(
            "INSERT INTO sn_business.loan_installment "
                + "(loan_id, seq_no, due_date, principal_due, interest_due, amount_due, paid_amount, status, created_at, created_by) "
                + "VALUES (?, 1, ?, 333.33, 0.00, 333.33, 0.00, 'PENDING', ?, 1)",
            bulkIds,
            500,
            (ps, loanId) -> {
                ps.setLong(1, loanId);
                ps.setObject(2, today);
                ps.setTimestamp(3, Timestamp.from(Instant.parse("2026-12-01T10:00:00Z")));
            });
    }

    private void seedBulkHistory5000(Long branchId, Long custId, Long holderId, Long otherCollectorId) {
        int loanCount = 300;
        List<Long> loanIds = new ArrayList<>(loanCount);
        for (int i = 0; i < loanCount; i++) {
            BusinessLoanAccount l = saveBizLoan("BH-" + i, custId, branchId, LoanStatus.ACTIVE, today.plusDays(30));
            loanIds.add(l.getId());
        }
        // 400 held periods for agent1: 300 permanent + 100 temporary covers
        List<AgentLoanAssignment> assignments = new ArrayList<>(400);
        for (int i = 0; i < 300; i++) {
            AgentLoanAssignment a = new AgentLoanAssignment();
            a.setLoanId(loanIds.get(i));
            a.setAgentUserId(holderId);
            a.setKind(AssignmentKind.PERMANENT);
            a.setStartDate(today.minusDays(30));
            if (i < 100) {
                a.close(today.minusDays(15), 1L, LocalDateTime.of(today.minusDays(15), java.time.LocalTime.NOON),
                    AssignmentEndReason.MOVED);
            }
            assignments.add(a);
        }
        for (int i = 0; i < 100; i++) {
            AgentLoanAssignment cover = new AgentLoanAssignment();
            cover.setLoanId(loanIds.get(i));
            cover.setAgentUserId(holderId);
            cover.setKind(AssignmentKind.TEMPORARY);
            cover.setStartDate(today.minusDays(10));
            cover.setPlannedEndDate(today.minusDays(5));
            assignments.add(cover);
        }
        assignmentRepository.saveAllAndFlush(assignments);

        jdbc.batchUpdate(
            "INSERT INTO sn_business.loan_receipt "
                + "(loan_id, receipt_number, request_id, receipt_date, amount, mode, emi_only, collected_by, recorded_by, "
                + "recorded_at, status, outstanding_after, instalment_due_after, charges_due_after, created_at, created_by) "
                + "VALUES (?, ?, ?, ?, 100.00, 'CASH', 0, ?, ?, ?, 'POSTED', 0.00, 0.00, 0.00, ?, 1)",
            IntStream.range(0, 5000).boxed().toList(),
            500,
            (ps, i) -> {
                long lId = loanIds.get(i % loanCount);
                ps.setLong(1, lId);
                ps.setString(2, String.format("B5K-%05d", i));
                ps.setString(3, "req-5k-" + i);
                ps.setObject(4, today.minusDays(i % 25));
                ps.setLong(5, otherCollectorId);
                ps.setLong(6, otherCollectorId);
                ps.setObject(7, LocalDateTime.of(today.minusDays(i % 25), java.time.LocalTime.NOON));
                ps.setTimestamp(8, Timestamp.from(Instant.parse("2026-12-01T10:00:00Z")));
            });
    }

    private BusinessLoanAccount saveBizLoan(
        String num, Long borrowerId, Long branchId, LoanStatus status, LocalDate endDate
    ) {
        BusinessLoanAccount l = new BusinessLoanAccount();
        // loan_account.application_id has an FK to loan_application since T-34 (V24).
        l.setApplicationId(TestBusinessApplications.insert(jdbc, borrowerId, branchId, bizProdId));
        l.setLoanNumber(num);
        l.setBorrowerId(borrowerId);
        l.setBranchId(branchId);
        l.setProductId(bizProdId);
        l.setPrincipal(new BigDecimal("3000.00"));
        l.setInterestRate(new BigDecimal("1.5000"));
        l.setRateBasis(RateBasis.MONTHLY);
        l.setInterestMethod(InterestMethod.FLAT);
        l.setTenureMonths(3);
        l.setRepaymentFrequency(RepaymentFrequency.MONTHLY);
        l.setTotalInterest(BigDecimal.ZERO);
        l.setTotalReceivable(new BigDecimal("3000.00"));
        l.setInstalmentAmount(new BigDecimal("1000.00"));
        l.setInstalmentCount(3);
        l.setDisbursedOn(today.minusDays(20));
        l.setStartDate(today.minusDays(5));
        l.setEndDate(endDate);
        l.setStatus(status);
        l.setStatusChangedAt(LocalDateTime.of(today, java.time.LocalTime.NOON));
        if (status == LoanStatus.CLOSED || status == LoanStatus.FORECLOSED) {
            l.setClosedOn(today);
        }
        return bizAccounts.saveAndFlush(l);
    }

    private BusinessLoanInstallment saveInst(
        Long loanId, int seqNo, LocalDate dueDate, String due, String paid, InstallmentStatus status
    ) {
        BusinessLoanInstallment i = new BusinessLoanInstallment();
        i.setLoanId(loanId);
        i.setSeqNo(seqNo);
        i.setDueDate(dueDate);
        i.setPrincipalDue(new BigDecimal(due));
        i.setInterestDue(BigDecimal.ZERO);
        i.setAmountDue(new BigDecimal(due));
        i.setPaidAmount(new BigDecimal(paid));
        i.setStatus(status);
        return bizInstallments.saveAndFlush(i);
    }

    private BusinessLoanCharge saveCharge(Long loanId, ChargeType type, String amt, LocalDate on, Long revId) {
        BusinessLoanCharge c = new BusinessLoanCharge();
        c.setLoanId(loanId);
        c.setChargeType(type);
        c.setAmount(new BigDecimal(amt));
        c.setChargedOn(on);
        c.setReversesChargeId(revId);
        return bizCharges.saveAndFlush(c);
    }

    private BusinessLoanReceipt saveReceipt(
        Long loanId, String num, String amt, LocalDate on, PaymentMode mode, Long collector, Long revId
    ) {
        BusinessLoanReceipt r = new BusinessLoanReceipt();
        r.setLoanId(loanId);
        r.setReceiptNumber(num);
        r.setRequestId("req-" + num);
        r.setReceiptDate(on);
        r.setRecordedAt(LocalDateTime.of(on, java.time.LocalTime.NOON));
        r.setAmount(new BigDecimal(amt));
        r.setMode(mode);
        r.setStatus(ReceiptStatus.POSTED);
        r.setCollectedBy(collector);
        r.setRecordedBy(collector);
        r.setReversesReceiptId(revId);
        r.setOutstandingAfter(BigDecimal.ZERO);
        r.setInstalmentDueAfter(BigDecimal.ZERO);
        r.setChargesDueAfter(BigDecimal.ZERO);
        return bizReceipts.saveAndFlush(r);
    }

    private void saveAlloc(Long receiptId, Long instId, AllocationKind kind, String amt) {
        BusinessLoanAllocation a = new BusinessLoanAllocation();
        a.setReceiptId(receiptId);
        a.setInstallmentId(instId);
        a.setKind(kind);
        a.setAmount(new BigDecimal(amt));
        bizAllocations.saveAndFlush(a);
    }

    private void assign(Long loanId, Long userId, AssignmentKind kind, LocalDate start, LocalDate plannedEnd) {
        AgentLoanAssignment a = new AgentLoanAssignment();
        a.setLoanId(loanId);
        a.setAgentUserId(userId);
        a.setKind(kind);
        a.setStartDate(start);
        a.setPlannedEndDate(plannedEnd);
        assignmentRepository.saveAndFlush(a);
    }

    private void assignWithEnd(Long loanId, Long userId, AssignmentKind kind, LocalDate start, LocalDate end) {
        AgentLoanAssignment a = new AgentLoanAssignment();
        a.setLoanId(loanId);
        a.setAgentUserId(userId);
        a.setKind(kind);
        a.setStartDate(start);
        a.close(end, SystemUser.ID, LocalDateTime.of(end, java.time.LocalTime.NOON), AssignmentEndReason.MOVED);
        assignmentRepository.saveAndFlush(a);
    }

    private void saveCashJournal(
        LocalDate entryDate, Long loanId, Long agentId, Long accountId, Direction dir, String amt, String reqId,
        long sourceId
    ) {
        BusinessJournalEntry e = new BusinessJournalEntry();
        e.setEntryDate(entryDate);
        e.setEntryType(JournalEntryType.RECEIPT);
        e.setLoanId(loanId);
        e.setSourceTable("loan_receipt");
        e.setSourceId(sourceId);
        e.setRequestId(reqId);
        e.setPostedAt(LocalDateTime.of(entryDate, java.time.LocalTime.NOON));
        e = bizJournalEntries.saveAndFlush(e);

        BusinessJournalLine line = new BusinessJournalLine();
        line.setEntryId(e.getId());
        line.setLineNo(1);
        line.setAccountId(accountId);
        line.setDirection(dir);
        line.setAmount(new BigDecimal(amt));
        line.setAgentUserId(agentId);
        bizJournalLines.saveAndFlush(line);
    }

    private Branch createBranch(Long regionId, String code, String name, RoleLoanType loanType) {
        Branch b = new Branch();
        b.setRegionId(regionId);
        b.setCode(code);
        b.setName(name);
        b.setLoanType(loanType);
        return branchRepository.saveAndFlush(b);
    }

    private User createStaff(String username, String first, String last, Long branchId, boolean active) {
        UserLogin login = new UserLogin();
        login.setUsername(username);
        login.setPasswordHash("$2a$10$dummyhashfordevtestingonly00000000000000000000000000");
        login.setMustResetPassword(false);
        login.setActive(active);
        login = userLoginRepository.saveAndFlush(login);

        User user = new User();
        user.setLoginId(login.getId());
        user.setFirstName(first);
        user.setLastName(last);
        user.setActive(active);
        user = userRepository.saveAndFlush(user);

        UserBranch ub = new UserBranch();
        ub.setUserId(user.getId());
        ub.setBranchId(branchId);
        ub.setPrimaryBranch(true);
        userBranchRepository.saveAndFlush(ub);
        return user;
    }

    private Long insertCustomer(String custNo, String name, String phone, Long branchId, int seq) {
        String aadhaar = String.format("5%011d", seq);
        String pan = String.format("T20XX%04dY", seq % 10000);
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                "INSERT INTO sn_business.customer "
                    + "(customer_number, aadhaar_number, pan_number, name, gender, date_of_birth, marital_status, "
                    + "phone, address, district, state_id, pincode, branch_id, status, needs_review, created_at, created_by) "
                    + "VALUES (?, ?, ?, ?, 'FEMALE', '1990-01-01', 'MARRIED', ?, 'Addr', 'BLR', 1, '560001', ?, 'ACTIVE', 0, ?, 1)",
                Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, custNo);
            ps.setString(2, aadhaar);
            ps.setString(3, pan);
            ps.setString(4, name);
            ps.setString(5, phone);
            ps.setLong(6, branchId);
            ps.setTimestamp(7, Timestamp.from(Instant.parse("2026-12-01T10:00:00Z")));
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    private void cleanAll() {
        jdbc.update("DELETE FROM sn_business.agent_loan_assignment");
        for (String schema : List.of("sn_business", "sn_group")) {
            jdbc.update("DELETE FROM " + schema + ".foreclosure");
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
        jdbc.update("DELETE FROM sn_group.member_loan_application");
        jdbc.update("DELETE FROM sn_group.centre");
        jdbc.update("DELETE FROM sn_group.member");
        jdbc.update("DELETE FROM sn_business.application_file");
        jdbc.update("DELETE FROM sn_business.guarantor");
        jdbc.update("DELETE FROM sn_business.loan_application");
        jdbc.update("DELETE FROM sn_business.customer_file");
        jdbc.update("DELETE FROM sn_business.customer");
        jdbc.update("DELETE FROM sn_core.audit_log");
        jdbc.update("DELETE FROM sn_core.number_sequence");
        jdbc.update("DELETE FROM sn_core.user_branch");
        jdbc.update("DELETE FROM sn_core.user_role WHERE user_id > 1");
        jdbc.update("DELETE ur FROM sn_core.user_role ur JOIN sn_core.roles r ON r.id = ur.role_id WHERE r.code = 'T20_COLLECTOR'");
        jdbc.update("DELETE rp FROM sn_core.role_permission rp JOIN sn_core.roles r ON r.id = rp.role_id WHERE r.code = 'T20_COLLECTOR'");
        jdbc.update("DELETE FROM sn_core.roles WHERE code = 'T20_COLLECTOR'");
        jdbc.update("DELETE FROM sn_core.users WHERE id > 1");
        jdbc.update("DELETE FROM sn_core.user_login WHERE id > 1");
        jdbc.update("DELETE FROM sn_core.branch");
        jdbc.update("DELETE FROM sn_core.region");
        jdbc.update("DELETE FROM sn_core.state");
    }

    private static Authentication auth(
        Long userId, LoanType loanType, Set<Long> branches, Map<String, DataScope> grants
    ) {
        return AccessAuthentications.from(
            new AccessClaims(userId, loanType, branches, grants), "t20user", "T20 User");
    }
}
