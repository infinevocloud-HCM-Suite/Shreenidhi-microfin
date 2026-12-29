package com.shreenidhi.microfin.reports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verify;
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
import com.shreenidhi.microfin.core.products.domain.LoanProductRepository;
import com.shreenidhi.microfin.group.applications.TestGroupApplications;
import com.shreenidhi.microfin.ledger.domain.AllocationKind;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.InstallmentStatus;
import com.shreenidhi.microfin.ledger.domain.InterestMethod;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import com.shreenidhi.microfin.ledger.domain.ReceiptStatus;
import com.shreenidhi.microfin.ledger.domain.RepaymentFrequency;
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
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccount;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanInstallment;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.posting.CollectionPermissions;
import com.shreenidhi.microfin.reports.query.ReportJdbc;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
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
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Integration tests for the unified Home Dashboard endpoints (T-22 I1-I17).
 * {@code I18} is covered generically by {@code EndpointSecurityTest}.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class DashboardIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired MySQLContainer mysqlContainer;
    @Autowired Clock clock;

    @MockitoSpyBean ReportJdbc reportJdbc;

    @Autowired StateRepository stateRepository;
    @Autowired RegionRepository regionRepository;
    @Autowired BranchRepository branchRepository;
    @Autowired UserLoginRepository userLoginRepository;
    @Autowired UserRepository userRepository;
    @Autowired UserBranchRepository userBranchRepository;
    @Autowired LoanProductRepository loanProductRepository;
    @Autowired AgentLoanAssignmentRepository assignmentRepository;

    @Autowired BusinessLoanAccountRepository bizAccounts;
    @Autowired BusinessLoanInstallmentRepository bizInstallments;
    @Autowired BusinessLoanChargeRepository bizCharges;
    @Autowired BusinessLoanReceiptRepository bizReceipts;
    @Autowired BusinessLoanAllocationRepository bizAllocations;
    @Autowired GroupLoanAccountRepository grpAccounts;
    @Autowired GroupLoanInstallmentRepository grpInstallments;

    private JdbcTemplate jdbc;
    private LocalDate today;
    private Branch branch1;
    private Branch branch2;
    private User user1;
    private User user2;
    private Long bizProdId;
    private Long grpProdId;

    @BeforeEach
    void setUp() {
        jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        cleanAll();
        JobActor.set(SystemUser.ID);
        today = AppTime.today(clock);

        State st = new State();
        st.setCode("KA");
        st.setName("Karnataka");
        st = stateRepository.saveAndFlush(st);

        Region reg = new Region();
        reg.setStateId(st.getId());
        reg.setCode("BLR");
        reg.setName("Bengaluru");
        reg = regionRepository.saveAndFlush(reg);

        branch1 = saveBranch(reg.getId(), "B001", "Bengaluru Main");
        branch2 = saveBranch(reg.getId(), "B002", "Mysuru Branch");

        user1 = createStaff("t22.u1", "Asha", "One", branch1.getId());
        user2 = createStaff("t22.u2", "Bala", "Two", branch2.getId());

        bizProdId = loanProductRepository.findByLoanTypeAndActiveTrueOrderByNameAsc(LoanType.BUSINESS)
            .getFirst().getId();
        grpProdId = loanProductRepository.findByLoanTypeAndActiveTrueOrderByNameAsc(LoanType.GROUP)
            .getFirst().getId();
    }

    @AfterEach
    void tearDown() {
        JobActor.clear();
        cleanAll();
    }

    @Test // I1, I2, I3
    void endpointsRejectMissingSectionPermissionWith403() throws Exception {
        Authentication noDashAuth = auth(user1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()), Map.of(
            "home.view", DataScope.ALL
        ));

        mockMvc.perform(get("/api/dashboard/portfolio").with(authentication(noDashAuth)))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/dashboard/collection").with(authentication(noDashAuth)))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/dashboard/pipeline").with(authentication(noDashAuth)))
            .andExpect(status().isForbidden());
    }

    @Test // I4, I5, I6, I7, I17
    void portfolioFiguresRespectOpenClosedTenuresPenaltiesScopesAndLogInvariance() throws Exception {
        Long c1 = insertCustomer("C-22-1", "Cust One", "9845222001", branch1.getId(), 1);
        Long c2 = insertCustomer("C-22-2", "Cust Two", "9845222002", branch1.getId(), 2);
        Long c3 = insertCustomer("C-22-3", "Cust Three", "9845222003", branch2.getId(), 3);
        Long c4 = insertCustomer("C-22-4", "Cust Four", "9845222004", branch1.getId(), 4);

        // Open Loan 1 (branch1, inTenure, held by user1 today): principal 10,000, overdue 900p+100i=1000, future 1800p+200i=2000; penalty 200 - 50 paid = 150
        var l1 = saveBizLoan("B001/26/001", c1, branch1.getId(), "10000.00",
            today.minusDays(20), today.plusDays(10), null, LoanStatus.OVERDUE);
        saveInst(l1.getId(), 1, today.minusDays(5), "900.00", "100.00");
        saveInst(l1.getId(), 2, today.plusDays(10), "1800.00", "200.00");
        var pen = saveCharge(l1.getId(), ChargeType.PENALTY, "200.00", today.minusDays(3), null);
        var penRcpt = saveReceipt(l1.getId(), "R-D22-1", today.minusDays(1), "50.00", user1.getId(), null);
        saveAlloc(penRcpt.getId(), null, pen.getId(), AllocationKind.PENALTY, "50.00");
        assign(l1.getId(), user1.getId(), AssignmentKind.PERMANENT, today.minusDays(20), null);

        // Open Loan 2 (branch1, tenureOver, assignment ended yesterday): principal 5,000, due tomorrow 1800p+200i=2000 unpaid -> no overdue
        var l2 = saveBizLoan("B001/26/002", c2, branch1.getId(), "5000.00",
            today.minusDays(40), today.minusDays(2), null, LoanStatus.ACTIVE);
        saveInst(l2.getId(), 1, today.plusDays(1), "1800.00", "200.00");
        assign(l2.getId(), user1.getId(), AssignmentKind.PERMANENT, today.minusDays(30), today.minusDays(1));

        // Open Loan 3 (branch2, inTenure): principal 3,000, due tomorrow 900p+100i=1000 (paid 450p+50i=500 advance)
        var l3 = saveBizLoan("B002/26/003", c3, branch2.getId(), "3000.00",
            today.minusDays(10), today.plusDays(20), null, LoanStatus.ACTIVE);
        var l3i1 = saveInst(l3.getId(), 1, today.plusDays(1), "900.00", "100.00");
        var rAdv = saveReceipt(l3.getId(), "R-D22-2", today.minusDays(2), "500.00", user2.getId(), null);
        saveAlloc(rAdv.getId(), l3i1.getId(), null, AllocationKind.PRINCIPAL, "450.00");
        saveAlloc(rAdv.getId(), l3i1.getId(), null, AllocationKind.INTEREST, "50.00");

        // Closed Loan 4 (branch1, excluded): principal 7,000, closed today-5
        var lClosed = saveBizLoan("B001/26/004", c4, branch1.getId(), "7000.00",
            today.minusDays(50), today.plusDays(10), today.minusDays(5), LoanStatus.CLOSED);
        saveInst(lClosed.getId(), 1, today.minusDays(10), "2000.00", "0.00");

        Authentication allAuth = auth(user1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()), Map.of(
            DashboardPermissions.PORTFOLIO_VIEW, DataScope.ALL
        ));
        Authentication branchAuth = auth(user1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()), Map.of(
            DashboardPermissions.PORTFOLIO_VIEW, DataScope.BRANCH
        ));
        Authentication emptyBranchAuth = auth(user1.getId(), LoanType.BUSINESS, Set.of(), Map.of(
            DashboardPermissions.PORTFOLIO_VIEW, DataScope.BRANCH
        ));
        Authentication ownAuth = auth(user1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()), Map.of(
            DashboardPermissions.PORTFOLIO_VIEW, DataScope.OWN
        ));

        clearInvocations(reportJdbc);

        // I4 + I17: ALL scope sums across l1+l2+l3 (lClosed excluded)
        // activeLoans=3, inTenure=2, tenureOver=1, fundsDeployed=18000,
        // outstanding = 3000 + 2000 + 500 = 5500, outstandingPrincipal = 2700 + 1800 + 450 = 4950, outstandingInterest = 550,
        // overdueAmount=1000, overdueLoans=1, penaltyDue=150
        mockMvc.perform(get("/api/dashboard/portfolio").with(authentication(allAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.scopeEmpty").value(false))
            .andExpect(jsonPath("$.activeLoans").value(3))
            .andExpect(jsonPath("$.inTenure").value(2))
            .andExpect(jsonPath("$.tenureOver").value(1))
            .andExpect(jsonPath("$.fundsDeployed").value(18000.00))
            .andExpect(jsonPath("$.outstanding").value(5500.00))
            .andExpect(jsonPath("$.outstandingPrincipal").value(4950.00))
            .andExpect(jsonPath("$.outstandingInterest").value(550.00))
            .andExpect(jsonPath("$.overdueAmount").value(1000.00))
            .andExpect(jsonPath("$.overdueLoans").value(1))
            .andExpect(jsonPath("$.penaltyDue").value(150.00));

        verify(reportJdbc, atLeast(1)).inSnapshot(org.mockito.ArgumentMatchers.any());
        verify(reportJdbc, atLeast(1)).queryForObject(anyString(), anyMap(), org.mockito.ArgumentMatchers.any());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sn_core.report_download_log", Integer.class)).isZero();

        // I5: BRANCH scope sees branch1 only (l1+l2: active=2, funds=15000) and rejects branch2 with 403
        mockMvc.perform(get("/api/dashboard/portfolio").with(authentication(branchAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.activeLoans").value(2))
            .andExpect(jsonPath("$.fundsDeployed").value(15000.00))
            .andExpect(jsonPath("$.outstanding").value(5000.00));

        mockMvc.perform(get("/api/dashboard/portfolio")
                .param("branchId", String.valueOf(branch2.getId()))
                .with(authentication(branchAuth)))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("SCOPE_NOT_ALLOWED"));

        // I6: BRANCH with no branch links -> all zero + scopeEmpty=true
        mockMvc.perform(get("/api/dashboard/portfolio").with(authentication(emptyBranchAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.scopeEmpty").value(true))
            .andExpect(jsonPath("$.activeLoans").value(0))
            .andExpect(jsonPath("$.inTenure").value(0))
            .andExpect(jsonPath("$.tenureOver").value(0))
            .andExpect(jsonPath("$.fundsDeployed").value(0.00))
            .andExpect(jsonPath("$.outstanding").value(0.00))
            .andExpect(jsonPath("$.outstandingPrincipal").value(0.00))
            .andExpect(jsonPath("$.outstandingInterest").value(0.00))
            .andExpect(jsonPath("$.overdueAmount").value(0.00))
            .andExpect(jsonPath("$.overdueLoans").value(0))
            .andExpect(jsonPath("$.penaltyDue").value(0.00));

        // I7: OWN agent sees only l1 (assignment ended yesterday on l2 excluded)
        mockMvc.perform(get("/api/dashboard/portfolio").with(authentication(ownAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.scopeEmpty").value(false))
            .andExpect(jsonPath("$.activeLoans").value(1))
            .andExpect(jsonPath("$.fundsDeployed").value(10000.00))
            .andExpect(jsonPath("$.outstanding").value(3000.00))
            .andExpect(jsonPath("$.penaltyDue").value(150.00));
    }

    @Test // I8, I9, I10, I11, I12
    void collectionFiguresMatchCollectionSummaryAndDailyCollectionReportAndValidatePeriod() throws Exception {
        Long c1 = insertCustomer("C-22-11", "Col One", "9845333001", branch1.getId(), 11);
        Long c2 = insertCustomer("C-22-12", "Col Two", "9845333002", branch1.getId(), 12);

        // Loan 1: instalment due today 1000 (900p + 100i), paid in full today
        var l1 = saveBizLoan("B001/26/101", c1, branch1.getId(), "5000.00",
            today.minusDays(15), today.plusDays(30), null, LoanStatus.ACTIVE);
        var l1i1 = saveInst(l1.getId(), 1, today, "900.00", "100.00");
        l1i1.setPaidAmount(new BigDecimal("1000.00"));
        l1i1.setStatus(InstallmentStatus.PAID);
        bizInstallments.saveAndFlush(l1i1);
        var rToday = saveReceipt(l1.getId(), "R-C22-1", today, "1000.00", user1.getId(), null);
        saveAlloc(rToday.getId(), l1i1.getId(), null, AllocationKind.PRINCIPAL, "900.00");
        saveAlloc(rToday.getId(), l1i1.getId(), null, AllocationKind.INTEREST, "100.00");

        // Loan 2: instalment due earlier (today-5, 400 paid today-5, reversed -400 today -> so overdue as of today = 400? Wait: keep only today's due 1000 unpaid and prior day receipt reversed today on a separate future/past? No: let today-5 inst be 400 paid today-5, reversed today; and today inst 1000 unpaid!)
        var l2 = saveBizLoan("B001/26/102", c2, branch1.getId(), "4000.00",
            today.minusDays(15), today.plusDays(30), null, LoanStatus.ACTIVE);
        var l2Past = saveInst(l2.getId(), 1, today.minusDays(5), "400.00", "0.00");
        var l2Today = saveInst(l2.getId(), 2, today, "1000.00", "0.00");
        var rPrev = saveReceipt(l2.getId(), "R-C22-2", today.minusDays(5), "400.00", user1.getId(), null);
        saveAlloc(rPrev.getId(), l2Past.getId(), null, AllocationKind.PRINCIPAL, "400.00");
        var rRevToday = saveReceipt(l2.getId(), "R-C22-3", today, "-400.00", user1.getId(), rPrev.getId());
        saveAlloc(rRevToday.getId(), l2Past.getId(), null, AllocationKind.PRINCIPAL, "-400.00");
        // Keep compiler happy if l2Today ref unused
        assertThat(l2Today.getId()).isNotNull();

        Authentication allAuth = auth(user1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()), Map.of(
            DashboardPermissions.COLLECTION_VIEW, DataScope.ALL,
            CollectionPermissions.COLLECTION_VIEW, DataScope.ALL,
            ReportPermissions.DAILY_COLLECTION_VIEW, DataScope.ALL
        ));

        // I8: from=to=today -> expected 2000 (1000+1000), collected 600 (1000 - 400 reversal), efficiency = 30.0,
        // loansDue=2, loansCollected=1, loansPending=1, receipts=1, overdueAtEnd=1400 (1000 on l2Today + 400 reopened on l2Past)
        clearInvocations(reportJdbc);
        MvcResult dashTodayRes = mockMvc.perform(get("/api/dashboard/collection").with(authentication(allAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.from").value(today.toString()))
            .andExpect(jsonPath("$.to").value(today.toString()))
            .andExpect(jsonPath("$.expected").value(2000.00))
            .andExpect(jsonPath("$.collected").value(600.00))
            .andExpect(jsonPath("$.totalCollected").value(600.00))
            .andExpect(jsonPath("$.efficiencyPercent").value(30.0))
            .andExpect(jsonPath("$.overdueAtEnd").value(1400.00))
            .andExpect(jsonPath("$.loansDue").value(2))
            .andExpect(jsonPath("$.loansCollected").value(1))
            .andExpect(jsonPath("$.loansPending").value(1))
            .andExpect(jsonPath("$.receipts").value(1))
            .andReturn();
        verify(reportJdbc, atLeast(1)).inSnapshot(org.mockito.ArgumentMatchers.any());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sn_core.report_download_log", Integer.class)).isZero();
        JsonNode dashToday = objectMapper.readTree(dashTodayRes.getResponse().getContentAsString());

        // I9: Parity with GET /api/collection/summary for today
        MvcResult colSummaryRes = mockMvc.perform(get("/api/collection/summary").with(authentication(allAuth)))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode colSummary = objectMapper.readTree(colSummaryRes.getResponse().getContentAsString());
        assertThat(dashToday.get("loansDue").asLong()).isEqualTo(colSummary.get("loansDueCount").asLong());
        assertThat(dashToday.get("loansCollected").asLong()).isEqualTo(colSummary.get("loansCollectedTodayCount").asLong());
        assertThat(dashToday.get("loansPending").asLong()).isEqualTo(colSummary.get("loansPendingCount").asLong());

        // I10: Month parity (1st..today) with GET /api/reports/daily-collection?asOf=today
        LocalDate monthStart = today.withDayOfMonth(1);
        MvcResult dashMonthRes = mockMvc.perform(get("/api/dashboard/collection")
                .param("from", monthStart.toString())
                .param("to", today.toString())
                .with(authentication(allAuth)))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode dashMonth = objectMapper.readTree(dashMonthRes.getResponse().getContentAsString());

        MvcResult dailyRes = mockMvc.perform(get("/api/reports/daily-collection")
                .param("asOf", today.toString())
                .with(authentication(allAuth)))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode dailyJson = objectMapper.readTree(dailyRes.getResponse().getContentAsString());
        assertThat(dashMonth.get("expected").decimalValue())
            .isEqualByComparingTo(dailyJson.get("monthExpected").decimalValue());
        assertThat(dashMonth.get("collected").decimalValue())
            .isEqualByComparingTo(dailyJson.get("monthCollected").decimalValue());

        // I11: Period with zero instalments due -> expected = 0.00, efficiencyPercent = null
        LocalDate emptyDay = today.minusDays(20);
        mockMvc.perform(get("/api/dashboard/collection")
                .param("from", emptyDay.toString())
                .param("to", emptyDay.toString())
                .with(authentication(allAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.expected").value(0.00))
            .andExpect(jsonPath("$.efficiencyPercent").isEmpty());

        // I12: Period validation
        mockMvc.perform(get("/api/dashboard/collection")
                .param("from", today.toString())
                .with(authentication(allAuth)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(get("/api/dashboard/collection")
                .param("from", today.toString())
                .param("to", today.plusDays(1).toString())
                .with(authentication(allAuth)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(get("/api/dashboard/collection")
                .param("from", today.minusDays(366).toString())
                .param("to", today.toString())
                .with(authentication(allAuth)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(get("/api/dashboard/collection")
                .param("from", today.minusDays(365).toString())
                .param("to", today.toString())
                .with(authentication(allAuth)))
            .andExpect(status().isOk());
    }

    @Test // I13, I14, I15, I16
    void pipelineRespectsStagesFlowsScopesAndGroupSchema() throws Exception {
        Long c1 = insertCustomer("C-22-21", "App One", "9845444001", branch1.getId(), 21);
        Long c2 = insertCustomer("C-22-22", "App Two", "9845444002", branch1.getId(), 22);
        Long c3 = insertCustomer("C-22-23", "App Three", "9845444003", branch1.getId(), 23);
        Long c4 = insertCustomer("C-22-24", "App Four", "9845444004", branch1.getId(), 24);
        Long c5 = insertCustomer("C-22-25", "App Five", "9845444005", branch2.getId(), 25);

        // 2 at DOCUMENTS (created by user1 and user2), 1 at FEE (SENT_BACK still IN_PROGRESS, user1),
        // 1 REJECTED today (branch1, user1), 1 DISBURSED today with disbursement row (branch2, user2)
        insertBizApp("APP-22-1", c1, branch1.getId(), "DOCUMENTS", "PENDING", "IN_PROGRESS", today, user1.getId(), today);
        insertBizApp("APP-22-2", c2, branch1.getId(), "DOCUMENTS", "PENDING", "IN_PROGRESS", today.minusDays(2), user2.getId(), today);
        insertBizApp("APP-22-3", c3, branch1.getId(), "FEE", "SENT_BACK", "IN_PROGRESS", today, user1.getId(), today);
        insertBizApp("APP-22-4", c4, branch1.getId(), "TELE_VERIFICATION", "FAILED", "REJECTED", today.minusDays(3), user1.getId(), today);
        long disbAppId = insertBizApp("APP-22-5", c5, branch2.getId(), "DISBURSEMENT", "DONE", "DISBURSED", today, user2.getId(), today);
        insertBizDisb(disbAppId, "25000.00", today, user2.getId());

        // Seed 1 GROUP loan account + instalment to verify GROUP workspace reads sn_group (I16)
        long memberId = TestGroupApplications.insertMember(jdbc, branch1.getId());
        long grpAppId = TestGroupApplications.insert(jdbc, memberId, branch1.getId(), grpProdId);
        GroupLoanAccount g = new GroupLoanAccount();
        g.setApplicationId(grpAppId);
        g.setLoanNumber("G001/26/221");
        g.setBorrowerId(memberId);
        g.setBranchId(branch1.getId());
        g.setProductId(grpProdId);
        g.setPrincipal(new BigDecimal("4000.00"));
        g.setInterestRate(new BigDecimal("24.0000"));
        g.setRateBasis(RateBasis.ANNUAL);
        g.setInterestMethod(InterestMethod.FLAT);
        g.setTenureMonths(4);
        g.setRepaymentFrequency(RepaymentFrequency.MONTHLY);
        g.setTotalInterest(new BigDecimal("320.00"));
        g.setTotalReceivable(new BigDecimal("4320.00"));
        g.setInstalmentAmount(new BigDecimal("1080.00"));
        g.setInstalmentCount(4);
        g.setDisbursedOn(today.minusDays(10));
        g.setStartDate(today.minusDays(10));
        g.setEndDate(today.plusMonths(4));
        g.setStatus(LoanStatus.ACTIVE);
        g.setStatusChangedAt(today.minusDays(10).atStartOfDay());
        g.setCachedOutstanding(new BigDecimal("4320.00"));
        g = grpAccounts.saveAndFlush(g);

        GroupLoanInstallment gi = new GroupLoanInstallment();
        gi.setLoanId(g.getId());
        gi.setSeqNo(1);
        gi.setDueDate(today);
        gi.setPrincipalDue(new BigDecimal("900.00"));
        gi.setInterestDue(new BigDecimal("100.00"));
        gi.setAmountDue(new BigDecimal("1000.00"));
        gi.setPaidAmount(BigDecimal.ZERO.setScale(2));
        gi.setStatus(InstallmentStatus.PENDING);
        grpInstallments.saveAndFlush(gi);

        Authentication allBiz = auth(user1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()), Map.of(
            DashboardPermissions.PIPELINE_VIEW, DataScope.ALL
        ));
        Authentication ownBiz = auth(user1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()), Map.of(
            DashboardPermissions.PIPELINE_VIEW, DataScope.OWN
        ));
        Authentication branchBiz = auth(user1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()), Map.of(
            DashboardPermissions.PIPELINE_VIEW, DataScope.BRANCH
        ));
        Authentication allGrp = auth(user1.getId(), LoanType.GROUP, Set.of(branch1.getId()), Map.of(
            DashboardPermissions.PORTFOLIO_VIEW, DataScope.ALL,
            DashboardPermissions.COLLECTION_VIEW, DataScope.ALL,
            DashboardPermissions.PIPELINE_VIEW, DataScope.ALL
        ));

        // I13: ALL today -> 6 stages 0/2/0/1/0/0, submitted=3 (APP-1, APP-3, APP-5), rejected=1 (APP-4), disbursed=1 / 25000.00
        mockMvc.perform(get("/api/dashboard/pipeline").with(authentication(allBiz)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.scopeEmpty").value(false))
            .andExpect(jsonPath("$.pendingByStage.length()").value(6))
            .andExpect(jsonPath("$.pendingByStage[0].stageCode").value("APPLY"))
            .andExpect(jsonPath("$.pendingByStage[0].count").value(0))
            .andExpect(jsonPath("$.pendingByStage[1].stageCode").value("DOCUMENTS"))
            .andExpect(jsonPath("$.pendingByStage[1].count").value(2))
            .andExpect(jsonPath("$.pendingByStage[2].stageCode").value("TELE_VERIFICATION"))
            .andExpect(jsonPath("$.pendingByStage[2].count").value(0))
            .andExpect(jsonPath("$.pendingByStage[3].stageCode").value("FEE"))
            .andExpect(jsonPath("$.pendingByStage[3].count").value(1))
            .andExpect(jsonPath("$.pendingByStage[4].stageCode").value("SHOP_VERIFICATION"))
            .andExpect(jsonPath("$.pendingByStage[4].count").value(0))
            .andExpect(jsonPath("$.pendingByStage[5].stageCode").value("DISBURSEMENT"))
            .andExpect(jsonPath("$.pendingByStage[5].count").value(0))
            .andExpect(jsonPath("$.submitted").value(3))
            .andExpect(jsonPath("$.rejected").value(1))
            .andExpect(jsonPath("$.disbursedCount").value(1))
            .andExpect(jsonPath("$.disbursedAmount").value(25000.00));

        // I14: OWN sees only applications created by user1 (1 DOCUMENTS, 1 FEE, submitted=2, rejected=1, disbursed=0)
        mockMvc.perform(get("/api/dashboard/pipeline").with(authentication(ownBiz)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.pendingByStage[1].count").value(1))
            .andExpect(jsonPath("$.pendingByStage[3].count").value(1))
            .andExpect(jsonPath("$.submitted").value(2))
            .andExpect(jsonPath("$.rejected").value(1))
            .andExpect(jsonPath("$.disbursedCount").value(0));

        // I15: BRANCH sees branch1 only (disbursed on branch2 excluded), foreign branch2 -> 403 SCOPE_NOT_ALLOWED
        mockMvc.perform(get("/api/dashboard/pipeline").with(authentication(branchBiz)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.pendingByStage[1].count").value(2))
            .andExpect(jsonPath("$.submitted").value(2))
            .andExpect(jsonPath("$.disbursedCount").value(0));

        mockMvc.perform(get("/api/dashboard/pipeline")
                .param("branchId", String.valueOf(branch2.getId()))
                .with(authentication(branchBiz)))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("SCOPE_NOT_ALLOWED"));

        // I16: GROUP workspace reads sn_group (1 active loan, expected 1000.00, 5 group stages without SHOP_VERIFICATION)
        mockMvc.perform(get("/api/dashboard/portfolio").with(authentication(allGrp)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.activeLoans").value(1))
            .andExpect(jsonPath("$.fundsDeployed").value(4000.00));

        mockMvc.perform(get("/api/dashboard/collection").with(authentication(allGrp)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.expected").value(1000.00))
            .andExpect(jsonPath("$.loansDue").value(1));

        clearInvocations(reportJdbc);
        MvcResult grpPipe = mockMvc.perform(get("/api/dashboard/pipeline").with(authentication(allGrp)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.pendingByStage.length()").value(5))
            .andReturn();
        assertThat(grpPipe.getResponse().getContentAsString()).doesNotContain("SHOP_VERIFICATION");
        verify(reportJdbc, atLeast(1)).inSnapshot(org.mockito.ArgumentMatchers.any());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sn_core.report_download_log", Integer.class)).isZero();
    }

    private Branch saveBranch(Long regionId, String code, String name) {
        Branch b = new Branch();
        b.setRegionId(regionId);
        b.setCode(code);
        b.setName(name);
        b.setLoanType(RoleLoanType.BOTH);
        b.setActive(true);
        return branchRepository.saveAndFlush(b);
    }

    private User createStaff(String username, String first, String last, Long branchId) {
        UserLogin login = new UserLogin();
        login.setUsername(username);
        login.setPasswordHash("$2a$10$dummyhashfordevtestingonly00000000000000000000000000");
        login.setMustResetPassword(false);
        login.setActive(true);
        login = userLoginRepository.saveAndFlush(login);

        User u = new User();
        u.setLoginId(login.getId());
        u.setFirstName(first);
        u.setLastName(last);
        u.setActive(true);
        u = userRepository.saveAndFlush(u);

        UserBranch ub = new UserBranch();
        ub.setUserId(u.getId());
        ub.setBranchId(branchId);
        ub.setPrimaryBranch(true);
        userBranchRepository.saveAndFlush(ub);
        return u;
    }

    private Long insertCustomer(String custNo, String name, String phone, Long branchId, int seq) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                "INSERT INTO sn_business.customer "
                    + "(customer_number, aadhaar_number, pan_number, name, gender, date_of_birth, marital_status, "
                    + "phone, address, district, state_id, pincode, branch_id, status, needs_review, created_at, created_by) "
                    + "VALUES (?, ?, ?, ?, 'FEMALE', '1990-01-01', 'MARRIED', ?, 'Addr', 'BLR', 1, '560001', ?, 'ACTIVE', 0, ?, 1)",
                Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, custNo);
            ps.setString(2, String.format("7%011d", seq));
            ps.setString(3, String.format("DSHXX%04dY", seq % 10000));
            ps.setString(4, name);
            ps.setString(5, phone);
            ps.setLong(6, branchId);
            ps.setTimestamp(7, Timestamp.from(Instant.parse("2026-12-01T10:00:00Z")));
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    private long insertBizApp(
        String appNo, long customerId, long branchId, String currentStage, String stageStatus,
        String status, LocalDate appliedOn, long createdBy, LocalDate updatedDate
    ) {
        KeyHolder kh = new GeneratedKeyHolder();
        Timestamp createdTs = Timestamp.valueOf(appliedOn.atTime(9, 0));
        Timestamp updatedTs = Timestamp.valueOf(updatedDate.atTime(12, 0));
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                "INSERT INTO sn_business.loan_application "
                    + "(application_number, customer_id, branch_id, product_id, requested_amount, sanctioned_amount, "
                    + "interest_rate, rate_basis, interest_method, repayment_frequency, tenure_months, terms_accepted, "
                    + "current_stage, stage_status, status, applied_on, created_at, created_by, updated_at, updated_by) "
                    + "VALUES (?, ?, ?, ?, 25000.00, 25000.00, 1.5000, 'MONTHLY', 'FLAT', 'DAILY', 12, 1, "
                    + "?, ?, ?, ?, ?, ?, ?, ?)",
                Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, appNo);
            ps.setLong(2, customerId);
            ps.setLong(3, branchId);
            ps.setLong(4, bizProdId);
            ps.setString(5, currentStage);
            ps.setString(6, stageStatus);
            ps.setString(7, status);
            ps.setDate(8, Date.valueOf(appliedOn));
            ps.setTimestamp(9, createdTs);
            ps.setLong(10, createdBy);
            ps.setTimestamp(11, updatedTs);
            ps.setLong(12, createdBy);
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    private void insertBizDisb(long applicationId, String amount, LocalDate disbursedOn, long disbursedBy) {
        jdbc.update(
            "INSERT INTO sn_business.disbursement "
                + "(application_id, disbursed_amount, disbursed_on, mode, collection_agent_user_id, disbursed_by, created_at, created_by) "
                + "VALUES (?, ?, ?, 'CASH', ?, ?, NOW(3), ?)",
            applicationId, new BigDecimal(amount), Date.valueOf(disbursedOn), disbursedBy, disbursedBy, disbursedBy);
    }

    private BusinessLoanAccount saveBizLoan(
        String num, long borrowerId, long branchId, String principal,
        LocalDate disbursedOn, LocalDate endDate, LocalDate closedOn, LoanStatus status
    ) {
        long appId = TestBusinessApplications.insert(jdbc, borrowerId, branchId, bizProdId);
        BusinessLoanAccount l = new BusinessLoanAccount();
        l.setApplicationId(appId);
        l.setLoanNumber(num);
        l.setBorrowerId(borrowerId);
        l.setBranchId(branchId);
        l.setProductId(bizProdId);
        l.setPrincipal(new BigDecimal(principal));
        l.setInterestRate(new BigDecimal("24.0000"));
        l.setRateBasis(RateBasis.ANNUAL);
        l.setInterestMethod(InterestMethod.FLAT);
        l.setTenureMonths(4);
        l.setRepaymentFrequency(RepaymentFrequency.MONTHLY);
        l.setTotalInterest(new BigDecimal("800.00"));
        l.setTotalReceivable(new BigDecimal(principal).add(new BigDecimal("800.00")));
        l.setInstalmentAmount(new BigDecimal("2000.00"));
        l.setInstalmentCount(4);
        l.setDisbursedOn(disbursedOn);
        l.setStartDate(disbursedOn);
        l.setEndDate(endDate);
        l.setClosedOn(closedOn);
        l.setStatus(status);
        l.setStatusChangedAt(disbursedOn.atStartOfDay());
        l.setCachedOutstanding(new BigDecimal(principal));
        return bizAccounts.saveAndFlush(l);
    }

    private BusinessLoanInstallment saveInst(
        Long loanId, int seq, LocalDate dueDate, String principalDue, String interestDue
    ) {
        BigDecimal p = new BigDecimal(principalDue);
        BigDecimal iAmt = new BigDecimal(interestDue);
        BusinessLoanInstallment i = new BusinessLoanInstallment();
        i.setLoanId(loanId);
        i.setSeqNo(seq);
        i.setDueDate(dueDate);
        i.setPrincipalDue(p);
        i.setInterestDue(iAmt);
        i.setAmountDue(p.add(iAmt));
        i.setPaidAmount(BigDecimal.ZERO.setScale(2));
        i.setStatus(InstallmentStatus.PENDING);
        return bizInstallments.saveAndFlush(i);
    }

    private BusinessLoanReceipt saveReceipt(
        Long loanId, String num, LocalDate date, String amount, Long collectedBy, Long reversesId
    ) {
        BusinessLoanReceipt r = new BusinessLoanReceipt();
        r.setLoanId(loanId);
        r.setReceiptNumber(num);
        r.setRequestId("req-d22-" + num);
        r.setReceiptDate(date);
        r.setAmount(new BigDecimal(amount));
        r.setMode(PaymentMode.CASH);
        r.setEmiOnly(true);
        r.setCollectedBy(collectedBy);
        r.setRecordedBy(SystemUser.ID);
        r.setRecordedAt(date.atStartOfDay());
        r.setStatus(ReceiptStatus.POSTED);
        r.setReversesReceiptId(reversesId);
        r.setInstalmentDueAfter(BigDecimal.ZERO.setScale(2));
        r.setChargesDueAfter(BigDecimal.ZERO.setScale(2));
        r.setOutstandingAfter(BigDecimal.ZERO.setScale(2));
        return bizReceipts.saveAndFlush(r);
    }

    private void saveAlloc(Long receiptId, Long instId, Long chargeId, AllocationKind kind, String amt) {
        BusinessLoanAllocation a = new BusinessLoanAllocation();
        a.setReceiptId(receiptId);
        a.setInstallmentId(instId);
        a.setChargeId(chargeId);
        a.setKind(kind);
        a.setAmount(new BigDecimal(amt));
        bizAllocations.saveAndFlush(a);
    }

    private BusinessLoanCharge saveCharge(
        Long loanId, ChargeType type, String amt, LocalDate chargedOn, Long reversesChargeId
    ) {
        BusinessLoanCharge c = new BusinessLoanCharge();
        c.setLoanId(loanId);
        c.setChargeType(type);
        c.setPeriodKey(chargedOn.toString());
        c.setAmount(new BigDecimal(amt));
        c.setChargedOn(chargedOn);
        c.setReversesChargeId(reversesChargeId);
        return bizCharges.saveAndFlush(c);
    }

    private void assign(Long loanId, Long agentId, AssignmentKind kind, LocalDate from, LocalDate to) {
        AgentLoanAssignment a = new AgentLoanAssignment();
        a.setLoanId(loanId);
        a.setAgentUserId(agentId);
        a.setKind(kind);
        a.setStartDate(from);
        a.setEndDate(to);
        if (kind == AssignmentKind.TEMPORARY) {
            a.setPlannedEndDate(to);
            a.setRevertToAgentUserId(user2.getId());
        }
        if (to != null) {
            a.setEndedAt(to.atTime(23, 59));
            a.setEndedBy(SystemUser.ID);
            a.setEndReason(AssignmentEndReason.MOVED);
        }
        assignmentRepository.saveAndFlush(a);
    }

    private void cleanAll() {
        jdbc.update("DELETE FROM sn_core.report_download_log");
        jdbc.update("DELETE FROM sn_business.agent_loan_assignment");
        jdbc.update("DELETE FROM sn_business.disbursement");
        jdbc.update("DELETE FROM sn_business.shop_verification");
        jdbc.update("DELETE FROM sn_business.processing_fee");
        jdbc.update("DELETE FROM sn_business.tele_verification");
        jdbc.update("DELETE FROM sn_business.document_check");
        jdbc.update("DELETE FROM sn_business.document_verification");
        jdbc.update("DELETE FROM sn_group.disbursement");
        jdbc.update("DELETE FROM sn_group.processing_fee");
        jdbc.update("DELETE FROM sn_group.tele_verification");
        jdbc.update("DELETE FROM sn_group.loan_document");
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
        jdbc.update("DELETE FROM sn_business.application_file");
        jdbc.update("DELETE FROM sn_business.guarantor");
        jdbc.update("DELETE FROM sn_business.loan_application");
        jdbc.update("DELETE FROM sn_business.customer");
        jdbc.update("DELETE FROM sn_group.member_loan_application");
        jdbc.update("DELETE FROM sn_group.centre");
        jdbc.update("DELETE FROM sn_group.member_file");
        jdbc.update("DELETE FROM sn_group.member");
        jdbc.update("DELETE FROM sn_core.audit_log");
        jdbc.update("DELETE FROM sn_core.user_branch");
        jdbc.update("DELETE FROM sn_core.user_role WHERE user_id > 1");
        jdbc.update("DELETE FROM sn_core.users WHERE id > 1");
        jdbc.update("DELETE FROM sn_core.user_login WHERE id > 1");
        jdbc.update("DELETE FROM sn_core.number_sequence");
        jdbc.update("DELETE FROM sn_core.branch");
        jdbc.update("DELETE FROM sn_core.region");
        jdbc.update("DELETE FROM sn_core.state");
    }

    private static Authentication auth(
        Long userId, LoanType loanType, Set<Long> branches, Map<String, DataScope> grants
    ) {
        return AccessAuthentications.from(
            new AccessClaims(userId, loanType, branches, grants), "t22dash", "T22 Dashboard");
    }
}

