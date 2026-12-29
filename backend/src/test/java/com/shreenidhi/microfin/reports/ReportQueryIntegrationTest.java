package com.shreenidhi.microfin.reports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.matchesPattern;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mockingDetails;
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
import com.shreenidhi.microfin.group.applications.TestGroupApplications;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.AccessAuthentications;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import java.time.YearMonth;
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
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanStatusHistory;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanStatusHistoryRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccount;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanInstallment;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanInstallmentRepository;
import com.shreenidhi.microfin.reports.query.ReportJdbc;
import jakarta.persistence.EntityManagerFactory;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Integration tests for Loan Report (I2, I3), Daily Collection (I4), Overdue EMI (I5),
 * Agent Efficiency (I6), and Download Log scope/page-0 semantics (I13).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class ReportQueryIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired MySQLContainer mysqlContainer;
    @Autowired EntityManagerFactory entityManagerFactory;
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
    @Autowired BusinessLoanStatusHistoryRepository bizHistory;
    @Autowired GroupLoanAccountRepository grpAccounts;
    @Autowired GroupLoanInstallmentRepository grpInstallments;

    private JdbcTemplate jdbc;
    private LocalDate today;
    private Branch branch1;
    private Branch branch2;
    private User agent1;
    private User agent2;
    private Long bizProdId;
    private Long grpProdId;

    private BusinessLoanAccount l1;
    private BusinessLoanAccount lRev;
    private BusinessLoanAccount lClosed;
    private BusinessLoanAccount lB2;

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

        agent1 = createStaff("t26.a1", "Arjun", "One", branch1.getId());
        agent2 = createStaff("t26.a2", "Bala", "Two", branch1.getId());

        bizProdId = loanProductRepository.findByLoanTypeAndActiveTrueOrderByNameAsc(LoanType.BUSINESS)
            .getFirst().getId();
        grpProdId = loanProductRepository.findByLoanTypeAndActiveTrueOrderByNameAsc(LoanType.GROUP)
            .getFirst().getId();

        Long cust1 = insertCustomer("C-26-1", "Meena Devi", "9845111001", branch1.getId(), 1);
        Long cust2 = insertCustomer("C-26-2", "Ravi Kumar", "9845111002", branch1.getId(), 2);
        Long cust3 = insertCustomer("C-26-3", "Sita Verma", "9845111003", branch1.getId(), 3);
        Long cust4 = insertCustomer("C-26-4", "Kiran Rao", "9845111004", branch2.getId(), 4);

        // L1: migrated loan in branch1, disbursed today-30, total due = 6,000 across 3 instalments
        l1 = saveBizLoan("B001/26/001", cust1, branch1.getId(), "10000.00", today.minusDays(30), null, LoanStatus.ACTIVE, "LEG-01");
        var l1i1 = saveInst(l1.getId(), 1, today.minusDays(20), "2000.00");
        var l1i2 = saveInst(l1.getId(), 2, today.minusDays(10), "2000.00");
        saveInst(l1.getId(), 3, today, "2000.00");
        saveInst(l1.getId(), 4, today.plusDays(30), "2000.00"); // total due = 8,000

        // L1 payments: 2,000 on i1 (today-20, agent1); 500 on i2 (today-10, collected_by agent2); today: 1500 EMI + 50 penalty + 25 fee (agent2)
        var r1 = saveReceipt(l1.getId(), "R-L1-1", today.minusDays(20), "2000.00", agent1.getId(), true, null);
        saveAlloc(r1.getId(), l1i1.getId(), null, AllocationKind.PRINCIPAL, "2000.00");
        var r2 = saveReceipt(l1.getId(), "R-L1-2", today.minusDays(10), "500.00", agent2.getId(), true, null);
        saveAlloc(r2.getId(), l1i2.getId(), null, AllocationKind.PRINCIPAL, "500.00");
        var r3 = saveReceipt(l1.getId(), "R-L1-3", today, "1575.00", agent2.getId(), false, null);
        saveAlloc(r3.getId(), l1i2.getId(), null, AllocationKind.PRINCIPAL, "1500.00");

        // Penalty charge 200 (today-8), waiver -50 (today-6), penalty alloc 50 + fee charge/alloc 25 on r3
        var penCharge = saveCharge(l1.getId(), ChargeType.PENALTY, "200.00", today.minusDays(8), null);
        saveCharge(l1.getId(), ChargeType.WAIVER, "-50.00", today.minusDays(6), penCharge.getId());
        var feeCharge = saveCharge(l1.getId(), ChargeType.OTHER_FEE, "25.00", today, null);
        saveAlloc(r3.getId(), null, penCharge.getId(), AllocationKind.PENALTY, "50.00");
        saveAlloc(r3.getId(), null, feeCharge.getId(), AllocationKind.FEE, "25.00");

        // Status history on L1: ACTIVE(d-30) -> OVERDUE(d-9) -> ACTIVE(d-1)
        saveStatusHistory(l1.getId(), null, LoanStatus.ACTIVE, today.minusDays(30));
        saveStatusHistory(l1.getId(), LoanStatus.ACTIVE, LoanStatus.OVERDUE, today.minusDays(9));
        saveStatusHistory(l1.getId(), LoanStatus.OVERDUE, LoanStatus.ACTIVE, today.minusDays(1));

        // L_REV: disbursed today-25; paid 1,000 on today-20 (day 5 of loan), reversed -1,000 on today-5 (day 20 of loan)
        lRev = saveBizLoan("B001/26/002", cust2, branch1.getId(), "5000.00", today.minusDays(25), null, LoanStatus.OVERDUE, null);
        var revI1 = saveInst(lRev.getId(), 1, today.minusDays(20), "1000.00");
        saveInst(lRev.getId(), 2, today.plusDays(10), "4000.00");
        var rDay5 = saveReceipt(lRev.getId(), "R-REV-1", today.minusDays(20), "1000.00", agent1.getId(), true, null);
        saveAlloc(rDay5.getId(), revI1.getId(), null, AllocationKind.PRINCIPAL, "1000.00");
        var rRev = saveReceipt(lRev.getId(), "R-REV-2", today.minusDays(5), "-1000.00", agent1.getId(), true, rDay5.getId());
        saveAlloc(rRev.getId(), revI1.getId(), null, AllocationKind.PRINCIPAL, "-1000.00");
        saveStatusHistory(lRev.getId(), null, LoanStatus.ACTIVE, today.minusDays(25));
        saveStatusHistory(lRev.getId(), LoanStatus.ACTIVE, LoanStatus.OVERDUE, today.minusDays(4));

        // L_CLS: closed on today-10 (disbursed today-30); unpaid instalment due today-5 -> zeroed because closed
        lClosed = saveBizLoan("B001/26/003", cust3, branch1.getId(), "3000.00", today.minusDays(30), today.minusDays(10), LoanStatus.CLOSED, null);
        saveInst(lClosed.getId(), 1, today.minusDays(5), "3000.00");
        saveStatusHistory(lClosed.getId(), null, LoanStatus.ACTIVE, today.minusDays(30));
        saveStatusHistory(lClosed.getId(), LoanStatus.ACTIVE, LoanStatus.CLOSED, today.minusDays(10));

        // L_B2: branch2 loan, disbursed today-45; i1 due today-35 unpaid (1500), i2 due today+15 paid early (1500 -> advance)
        lB2 = saveBizLoan("B002/26/004", cust4, branch2.getId(), "6000.00", today.minusDays(45), null, LoanStatus.OVERDUE, null);
        saveInst(lB2.getId(), 1, today.minusDays(35), "1500.00");
        var b2i2 = saveInst(lB2.getId(), 2, today.plusDays(15), "1500.00");
        var rB2Adv = saveReceipt(lB2.getId(), "R-B2-1", today.minusDays(20), "1500.00", agent2.getId(), true, null);
        saveAlloc(rB2Adv.getId(), b2i2.getId(), null, AllocationKind.PRINCIPAL, "1500.00");

        // Group loan in sn_group (branch1, due today-12 unpaid 800)
        long memberId = TestGroupApplications.insertMember(jdbc, branch1.getId());
        long grpAppId = TestGroupApplications.insert(jdbc, memberId, branch1.getId(), grpProdId);
        GroupLoanAccount g = new GroupLoanAccount();
        g.setApplicationId(grpAppId);
        g.setLoanNumber("G001/26/001");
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
        g.setDisbursedOn(today.minusDays(20));
        g.setStartDate(today.minusDays(20));
        g.setEndDate(today.plusMonths(4));
        g.setStatus(LoanStatus.OVERDUE);
        g.setStatusChangedAt(today.minusDays(11).atStartOfDay());
        g.setCachedOutstanding(new BigDecimal("4320.00"));
        g = grpAccounts.saveAndFlush(g);

        GroupLoanInstallment gi = new GroupLoanInstallment();
        gi.setLoanId(g.getId());
        gi.setSeqNo(1);
        gi.setDueDate(today.minusDays(12));
        gi.setPrincipalDue(new BigDecimal("700.00"));
        gi.setInterestDue(new BigDecimal("100.00"));
        gi.setAmountDue(new BigDecimal("800.00"));
        gi.setPaidAmount(BigDecimal.ZERO.setScale(2));
        gi.setStatus(InstallmentStatus.OVERDUE);
        grpInstallments.saveAndFlush(gi);

        // Agent ownership:
        // L1: agent1 permanent [today-30 .. today-11], agent2 permanent [today-10 .. null], temporary cover agent1 [today-10 .. today-8]
        assign(l1.getId(), agent1.getId(), AssignmentKind.PERMANENT, today.minusDays(30), today.minusDays(11));
        assign(l1.getId(), agent2.getId(), AssignmentKind.PERMANENT, today.minusDays(10), null);
        assign(l1.getId(), agent1.getId(), AssignmentKind.TEMPORARY, today.minusDays(10), today.minusDays(8));
        // L_REV: agent1 permanent [today-25 .. null]
        assign(lRev.getId(), agent1.getId(), AssignmentKind.PERMANENT, today.minusDays(25), null);
        // L_B2 held by nobody -> Unassigned
    }

    @AfterEach
    void tearDown() {
        JobActor.clear();
        cleanAll();
    }

    @Test // I2 + I3 + I13
    void loanReportComputesRule4FiguresReversalAsOfScopesGroupAndDownloadLog() throws Exception {
        Authentication allAuth = auth(agent1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()), Map.of(
            ReportPermissions.LOAN_VIEW, DataScope.ALL,
            ReportPermissions.DOWNLOAD_LOG_VIEW, DataScope.ALL
        ));
        Authentication b1Auth = auth(agent1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()), Map.of(
            ReportPermissions.LOAN_VIEW, DataScope.BRANCH,
            ReportPermissions.DOWNLOAD_LOG_VIEW, DataScope.BRANCH
        ));
        Authentication ownAuth = auth(agent1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()), Map.of(
            ReportPermissions.LOAN_VIEW, DataScope.OWN,
            ReportPermissions.DOWNLOAD_LOG_VIEW, DataScope.OWN
        ));
        Authentication grpOwnAuth = auth(agent1.getId(), LoanType.GROUP, Set.of(branch1.getId()), Map.of(
            ReportPermissions.LOAN_VIEW, DataScope.OWN
        ));

        // I2: page 0 with ALL scope (4 business loans; paged size=2 returns 2 rows but totals cover all 4)
        MvcResult page0 = mockMvc.perform(get("/api/reports/loan")
                .param("from", today.minusDays(50).toString())
                .param("to", today.toString())
                .param("page", "0")
                .param("size", "2")
                .with(authentication(allAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalRows").value(4))
            .andExpect(jsonPath("$.rows.length()").value(2))
            .andExpect(jsonPath("$.rows[0].loanNumber").value("B001/26/001"))
            .andExpect(jsonPath("$.rows[0].paid").value(4000.00)) // 2000 + 500 + 1500 EMI; NOT 50 penalty or 25 fee
            .andExpect(jsonPath("$.rows[0].outstanding").value(4000.00)) // 8000 - 4000
            .andExpect(jsonPath("$.rows[0].overdue").value(2000.00)) // i3 due today unpaid; penalty paid 50 never lowered overdue
            .andExpect(jsonPath("$.rows[0].penaltyCharged").value(200.00))
            .andExpect(jsonPath("$.rows[0].penaltyPaid").value(50.00))
            .andExpect(jsonPath("$.rows[0].penaltyDue").value(100.00)) // 200 - 50 waiver - 50 paid
            .andExpect(jsonPath("$.rows[0].status").value("ACTIVE"))
            .andExpect(jsonPath("$.rows[0].migrated").value(true))
            .andExpect(jsonPath("$.totals.disbursed").value(24000.00)) // 10000 + 5000 + 3000 + 6000
            .andExpect(jsonPath("$.totals.advance").value(1500.00)) // L_B2 early payment
            .andReturn();

        // Historical status on today-8 -> L1 was OVERDUE then
        mockMvc.perform(get("/api/reports/loan")
                .param("from", today.minusDays(50).toString())
                .param("to", today.minusDays(8).toString())
                .param("status", "OVERDUE")
                .with(authentication(allAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalRows").value(1))
            .andExpect(jsonPath("$.rows[0].loanNumber").value("B001/26/001"));

        // Closed loan stopped growing on closedOn (today-10)
        mockMvc.perform(get("/api/reports/loan")
                .param("from", today.minusDays(50).toString())
                .param("to", today.toString())
                .param("status", "CLOSED")
                .with(authentication(allAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.rows[0].outstanding").value(0.00))
            .andExpect(jsonPath("$.rows[0].overdue").value(0.00))
            .andExpect(jsonPath("$.rows[0].daysOverdue").value(0));

        // BRANCH sees branch1 (3) and gets 403 on foreign branch2
        mockMvc.perform(get("/api/reports/loan")
                .param("from", today.minusDays(50).toString())
                .param("to", today.toString())
                .with(authentication(b1Auth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalRows").value(3));

        mockMvc.perform(get("/api/reports/loan")
                .param("from", today.minusDays(50).toString())
                .param("to", today.toString())
                .param("branchId", String.valueOf(branch2.getId()))
                .with(authentication(b1Auth)))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("SCOPE_NOT_ALLOWED"));

        // OWN as of today: agent1 holds only L_REV (L1 is held by agent2 permanently on today)
        mockMvc.perform(get("/api/reports/loan")
                .param("from", today.minusDays(50).toString())
                .param("to", today.toString())
                .with(authentication(ownAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalRows").value(1))
            .andExpect(jsonPath("$.rows[0].loanNumber").value("B001/26/002"));

        // GROUP OWN is empty fail-closed
        mockMvc.perform(get("/api/reports/loan")
                .param("from", today.minusDays(50).toString())
                .param("to", today.toString())
                .with(authentication(grpOwnAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalRows").value(0));

        // I3: Reversal on day 20 (today-5) -> as of today-15 paid=1000, as of today-5 paid=0
        mockMvc.perform(get("/api/reports/loan")
                .param("from", today.minusDays(30).toString())
                .param("to", today.minusDays(15).toString())
                .param("q", "B001/26/002")
                .with(authentication(allAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.rows[0].paid").value(1000.00))
            .andExpect(jsonPath("$.rows[0].overdue").value(0.00));

        mockMvc.perform(get("/api/reports/loan")
                .param("from", today.minusDays(30).toString())
                .param("to", today.minusDays(5).toString())
                .param("q", "B001/26/002")
                .with(authentication(allAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.rows[0].paid").value(0.00))
            .andExpect(jsonPath("$.rows[0].overdue").value(1000.00));

        // I13: Page 1 must NOT add another SCREEN download log row; download log scopes + date filters filter accurately
        Integer logsBeforePage1 = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.report_download_log WHERE format = 'SCREEN'", Integer.class);
        mockMvc.perform(get("/api/reports/loan")
                .param("from", today.minusDays(50).toString())
                .param("to", today.toString())
                .param("page", "1")
                .param("size", "2")
                .with(authentication(allAuth)))
            .andExpect(status().isOk());
        Integer logsAfterPage1 = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.report_download_log WHERE format = 'SCREEN'", Integer.class);
        assertThat(logsAfterPage1).isEqualTo(logsBeforePage1);

        // Second actor (agent2) runs on branch2 and branch1 so ALL (9), BRANCH(branch1=8), OWN(agent1=7) diverge
        Authentication agent2AllAuth = auth(agent2.getId(), LoanType.BUSINESS, Set.of(branch1.getId()), Map.of(
            ReportPermissions.LOAN_VIEW, DataScope.ALL
        ));
        mockMvc.perform(get("/api/reports/loan")
                .param("from", today.minusDays(50).toString())
                .param("to", today.toString())
                .param("branchId", String.valueOf(branch2.getId()))
                .with(authentication(agent2AllAuth)))
            .andExpect(status().isOk());
        mockMvc.perform(get("/api/reports/loan")
                .param("from", today.minusDays(50).toString())
                .param("to", today.toString())
                .param("branchId", String.valueOf(branch1.getId()))
                .with(authentication(agent2AllAuth)))
            .andExpect(status().isOk());

        mockMvc.perform(get("/api/reports/downloads")
                .param("reportCode", "LOAN_REPORT")
                .param("format", "SCREEN")
                .with(authentication(allAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(9));

        mockMvc.perform(get("/api/reports/downloads")
                .param("reportCode", "LOAN_REPORT")
                .param("format", "SCREEN")
                .with(authentication(b1Auth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(8)); // agent1 (7) + agent2 branch1 (1), excludes agent2 branch2

        mockMvc.perform(get("/api/reports/downloads")
                .param("reportCode", "LOAN_REPORT")
                .param("format", "SCREEN")
                .with(authentication(ownAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(7)); // agent1 only, excludes both agent2 rows

        mockMvc.perform(get("/api/reports/downloads")
                .param("reportCode", "LOAN_REPORT")
                .param("from", today.minusDays(1).toString())
                .param("to", today.minusDays(1).toString())
                .with(authentication(allAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(0));

        mockMvc.perform(get("/api/reports/downloads")
                .param("reportCode", "LOAN_REPORT")
                .param("from", today.toString())
                .param("to", today.toString())
                .with(authentication(allAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(9));
    }

    @Test // I4
    void dailyCollectionSummaryMatchesLoanDetailsAndExports5SheetsUnder14Statements() throws Exception {
        Authentication allAuth = auth(agent1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()), Map.of(
            ReportPermissions.DAILY_COLLECTION_VIEW, DataScope.ALL,
            ReportPermissions.EXPORT, DataScope.ALL
        ));
        Authentication branch1Auth = auth(agent1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()), Map.of(
            ReportPermissions.DAILY_COLLECTION_VIEW, DataScope.BRANCH,
            ReportPermissions.EXPORT, DataScope.ALL
        ));

        // Summary on branch1
        MvcResult summaryRes = mockMvc.perform(get("/api/reports/daily-collection")
                .param("asOf", today.toString())
                .with(authentication(branch1Auth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.fundsDeployed").value(15000.00)) // L1 10000 + L_REV 5000 (L_CLS is closed)
            .andExpect(jsonPath("$.expectedToday").value(2000.00))
            .andExpect(jsonPath("$.collectedToday").value(1575.00))
            .andExpect(jsonPath("$.emiPaidToday").value(1500.00))
            .andExpect(jsonPath("$.penaltyPaidToday").value(50.00))
            .andExpect(jsonPath("$.feePaidToday").value(25.00))
            .andExpect(jsonPath("$.efficiencyPercent").value(75.0)) // 1500 / 2000 * 100
            .andReturn();
        JsonNode sumNode = objectMapper.readTree(summaryRes.getResponse().getContentAsString());

        // Loan Details sums match Summary on branch1
        MvcResult detailsRes = mockMvc.perform(get("/api/reports/daily-collection/sheet")
                .param("sheet", "LOAN_DETAILS")
                .param("asOf", today.toString())
                .with(authentication(branch1Auth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(2))
            .andReturn();
        JsonNode detailsRows = objectMapper.readTree(detailsRes.getResponse().getContentAsString()).get("content");
        BigDecimal sumTodayPaid = BigDecimal.ZERO;
        BigDecimal sumOutstanding = BigDecimal.ZERO;
        for (JsonNode r : detailsRows) {
            sumTodayPaid = sumTodayPaid.add(r.get("todayPaid").decimalValue());
            sumOutstanding = sumOutstanding.add(r.get("outstanding").decimalValue());
        }
        assertThat(sumTodayPaid).isEqualByComparingTo(sumNode.get("collectedToday").decimalValue());
        assertThat(sumOutstanding).isEqualByComparingTo(sumNode.get("outstanding").decimalValue());

        // Seed a branch2 loan spanning > 24 unpaid prior months plus 1 fully-paid oldest month
        Long oldCust = insertCustomer("C-26-5", "Old Loan Cust", "9845111005", branch2.getId(), 5);
        BusinessLoanAccount lOld = saveBizLoan("B002/26/005", oldCust, branch2.getId(), "3000.00",
            today.minusMonths(28), null, LoanStatus.OVERDUE, null);
        for (int m = 2; m <= 26; m++) {
            saveInst(lOld.getId(), m, today.minusMonths(m), "10.00");
        }
        var paidOldInst = saveInst(lOld.getId(), 1, today.minusMonths(27), "10.00");
        var paidOldRcpt = saveReceipt(lOld.getId(), "R-OLD-1", today.minusDays(2), "10.00", agent2.getId(), true, null);
        saveAlloc(paidOldRcpt.getId(), paidOldInst.getId(), null, AllocationKind.PRINCIPAL, "10.00");
        String paidOffMonthKey = YearMonth.from(today.minusMonths(27)).toString();
        String currentMonthKey = YearMonth.from(today).toString();

        // ALL scope summary covers both branch1 & branch2
        mockMvc.perform(get("/api/reports/daily-collection")
                .param("asOf", today.toString())
                .with(authentication(allAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.branches.length()").value(2))
            .andExpect(jsonPath("$.fundsDeployed").value(24000.00)); // 15000 + L_B2 6000 + lOld 3000

        // MONTHLY_DUES includes <=24 months + OLDER bucket, excludes fully paid month
        MvcResult monthlyDuesRes = mockMvc.perform(get("/api/reports/daily-collection/sheet")
                .param("sheet", "MONTHLY_DUES")
                .param("asOf", today.toString())
                .with(authentication(allAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.months").isArray())
            .andReturn();
        JsonNode monthlyDuesJson = objectMapper.readTree(monthlyDuesRes.getResponse().getContentAsString());
        assertThat(monthlyDuesJson.get("months").toString()).contains("\"OLDER\"");
        assertThat(monthlyDuesJson.get("months").toString()).doesNotContain("\"" + paidOffMonthKey + "\"");

        // DEFAULTERS_TILL_DATE also has OLDER
        mockMvc.perform(get("/api/reports/daily-collection/sheet")
                .param("sheet", "DEFAULTERS_TILL_DATE")
                .param("asOf", today.toString())
                .with(authentication(allAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.months").isArray());

        // PREVIOUS_MONTHS excludes current asOf month and paid-off month, retains OLDER
        MvcResult prevRes = mockMvc.perform(get("/api/reports/daily-collection/sheet")
                .param("sheet", "PREVIOUS_MONTHS")
                .param("asOf", today.toString())
                .with(authentication(allAuth)))
            .andExpect(status().isOk())
            .andReturn();
        JsonNode prevJson = objectMapper.readTree(prevRes.getResponse().getContentAsString());
        assertThat(prevJson.get("months").toString()).contains("\"OLDER\"");
        assertThat(prevJson.get("months").toString()).doesNotContain("\"" + currentMonthKey + "\"");
        assertThat(prevJson.get("months").toString()).doesNotContain("\"" + paidOffMonthKey + "\"");

        // Full 5-sheet XLSX export executes in <= 14 statements total (ReportJdbc + Hibernate)
        Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();
        clearInvocations(reportJdbc);

        MvcResult xlsx = mockMvc.perform(get("/api/reports/daily-collection/export")
                .param("format", "XLSX")
                .param("asOf", today.toString())
                .with(authentication(allAuth)))
            .andExpect(status().isOk())
            .andReturn();

        long jdbcQueries = mockingDetails(reportJdbc).getInvocations().stream()
            .filter(i -> i.getMethod().getName().startsWith("query"))
            .count();
        long totalStatements = jdbcQueries + stats.getPrepareStatementCount();
        assertThat(totalStatements).isLessThanOrEqualTo(14);

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx.getResponse().getContentAsByteArray()))) {
            assertThat(wb.getNumberOfSheets()).isEqualTo(5);
            Sheet summarySheet = wb.getSheet("Summary");
            assertThat(summarySheet).isNotNull();
            assertThat(summarySheet.getRow(summarySheet.getLastRowNum()).getCell(0).getStringCellValue()).isEqualTo("Total");
            assertThat(summarySheet.getRow(summarySheet.getLastRowNum()).getCell(5).getNumericCellValue()).isEqualTo(1575.00d);

            for (String sheetName : List.of("Loan Details", "Monthly Dues", "Defaulters Till Date", "Previous Months Defaulters")) {
                Sheet s = wb.getSheet(sheetName);
                assertThat(s).isNotNull();
                assertThat(s.getRow(s.getLastRowNum()).getCell(0).getStringCellValue()).isEqualTo("Totals");
            }
        }
    }

    @Test // I5
    void overdueEmiUsesOldestUnpaidFiltersAndGroupSchema() throws Exception {
        Authentication allBiz = auth(agent1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()), Map.of(
            ReportPermissions.OVERDUE_EMI_VIEW, DataScope.ALL
        ));
        Authentication branchBiz = auth(agent1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()), Map.of(
            ReportPermissions.OVERDUE_EMI_VIEW, DataScope.BRANCH
        ));
        Authentication allGrp = auth(agent1.getId(), LoanType.GROUP, Set.of(branch1.getId()), Map.of(
            ReportPermissions.OVERDUE_EMI_VIEW, DataScope.ALL
        ));
        Authentication branchGrp = auth(agent1.getId(), LoanType.GROUP, Set.of(branch1.getId()), Map.of(
            ReportPermissions.OVERDUE_EMI_VIEW, DataScope.BRANCH
        ));

        // Worst first: L_B2 (35 days overdue), L_REV (20 days); closed L_CLS excluded; minDays=25 shows only L_B2
        mockMvc.perform(get("/api/reports/overdue-emi")
                .param("asOf", today.toString())
                .with(authentication(allBiz)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalRows").value(2))
            .andExpect(jsonPath("$.rows[0].loanNumber").value("B002/26/004"))
            .andExpect(jsonPath("$.rows[0].daysOverdue").value(35))
            .andExpect(jsonPath("$.rows[1].loanNumber").value("B001/26/002"))
            .andExpect(jsonPath("$.rows[1].daysOverdue").value(20));

        // BRANCH scope for BUSINESS: sees branch1 only (B001/26/002), rejects foreign branch2 -> 403 SCOPE_NOT_ALLOWED
        mockMvc.perform(get("/api/reports/overdue-emi")
                .param("asOf", today.toString())
                .with(authentication(branchBiz)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalRows").value(1))
            .andExpect(jsonPath("$.rows[0].loanNumber").value("B001/26/002"));
        mockMvc.perform(get("/api/reports/overdue-emi")
                .param("asOf", today.toString())
                .param("branchId", String.valueOf(branch2.getId()))
                .with(authentication(branchBiz)))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("SCOPE_NOT_ALLOWED"));

        mockMvc.perform(get("/api/reports/overdue-emi")
                .param("asOf", today.toString())
                .param("minDaysOverdue", "25")
                .param("maxDaysOverdue", "40")
                .param("minOverdueAmount", "1200")
                .with(authentication(allBiz)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalRows").value(1))
            .andExpect(jsonPath("$.rows[0].loanNumber").value("B002/26/004"));

        // GROUP reads sn_group (shows G001/26/001 with the member's name via T-41 MemberBorrowerNamePort, and "—"
        // agent because group loans have no agent assignment), and honors BRANCH scope
        mockMvc.perform(get("/api/reports/overdue-emi")
                .param("asOf", today.toString())
                .with(authentication(allGrp)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalRows").value(1))
            .andExpect(jsonPath("$.rows[0].loanNumber").value("G001/26/001"))
            .andExpect(jsonPath("$.rows[0].borrowerName").value(matchesPattern("Member\\d+ Synthetic")))
            .andExpect(jsonPath("$.rows[0].agentName").value("—"));

        mockMvc.perform(get("/api/reports/overdue-emi")
                .param("asOf", today.toString())
                .with(authentication(branchGrp)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalRows").value(1))
            .andExpect(jsonPath("$.rows[0].loanNumber").value("G001/26/001"));
        mockMvc.perform(get("/api/reports/overdue-emi")
                .param("asOf", today.toString())
                .param("branchId", String.valueOf(branch2.getId()))
                .with(authentication(branchGrp)))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("SCOPE_NOT_ALLOWED"));
    }

    @Test // I6
    void agentEfficiencyFollowsHolderOnDayCoverOthersMissedCutoffAndOwnScope() throws Exception {
        Authentication allAuth = auth(agent1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()), Map.of(
            ReportPermissions.AGENT_EFFICIENCY_VIEW, DataScope.ALL
        ));
        Authentication ownAuth = auth(agent1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()), Map.of(
            ReportPermissions.AGENT_EFFICIENCY_VIEW, DataScope.OWN
        ));

        // Check range [today-30 .. today]:
        // - cover agent1 held L1 on today-10 (i2 due 2,000; receipt 500 collected by agent2 -> agent1 expected/collected, agent2 collectedForOthers=500!)
        // - today's instalment (due today) is NOT in Missed because Missed stops at min(to, yesterday)
        // - L_B2 belongs to Unassigned
        MvcResult effRes = mockMvc.perform(get("/api/reports/agent-efficiency")
                .param("from", today.minusDays(30).toString())
                .param("to", today.toString())
                .with(authentication(allAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.missed[?(@.dueDate=='%s')]", today.toString()).isEmpty())
            .andReturn();
        JsonNode effJson = objectMapper.readTree(effRes.getResponse().getContentAsString());
        JsonNode agent1Row = null;
        JsonNode agent2Row = null;
        JsonNode unassignedRow = null;
        for (JsonNode r : effJson.get("rows")) {
            if (!r.get("agentUserId").isNull() && r.get("agentUserId").asLong() == agent1.getId()) {
                agent1Row = r;
            } else if (!r.get("agentUserId").isNull() && r.get("agentUserId").asLong() == agent2.getId()) {
                agent2Row = r;
            } else if ("Unassigned".equals(r.get("agentName").asText())) {
                unassignedRow = r;
            }
        }
        assertThat(agent1Row).isNotNull();
        assertThat(agent1Row.get("loans").asInt()).isEqualTo(1); // L_REV
        assertThat(agent1Row.get("expected").decimalValue()).isEqualByComparingTo("5000.00");
        assertThat(agent1Row.get("collected").decimalValue()).isEqualByComparingTo("2500.00");
        assertThat(agent1Row.get("efficiencyPercent").decimalValue()).isEqualByComparingTo("50.0");
        assertThat(agent1Row.get("missedCount").asInt()).isEqualTo(1);
        assertThat(agent1Row.get("missedAmount").decimalValue()).isEqualByComparingTo("1500.00");
        assertThat(agent1Row.get("overdue").decimalValue()).isEqualByComparingTo("1000.00");
        assertThat(agent1Row.get("collectedForOthers").decimalValue()).isEqualByComparingTo("0.00");

        assertThat(agent2Row).isNotNull();
        assertThat(agent2Row.get("loans").asInt()).isEqualTo(1); // L1
        assertThat(agent2Row.get("expected").decimalValue()).isEqualByComparingTo("2000.00");
        assertThat(agent2Row.get("collected").decimalValue()).isEqualByComparingTo("1500.00");
        assertThat(agent2Row.get("efficiencyPercent").decimalValue()).isEqualByComparingTo("75.0");
        assertThat(agent2Row.get("overdue").decimalValue()).isEqualByComparingTo("2000.00");
        // 500 on L1 (cover agent1 held) + 1500 on L_B2 (unassigned) = 2000.00 collected for others
        assertThat(agent2Row.get("collectedForOthers").decimalValue()).isEqualByComparingTo("2000.00");
        assertThat(agent2Row.get("penaltyCollected").decimalValue()).isEqualByComparingTo("50.00");

        assertThat(unassignedRow).isNotNull();
        assertThat(unassignedRow.get("loans").asInt()).isEqualTo(1);
        assertThat(unassignedRow.get("expected").decimalValue()).isEqualByComparingTo("3000.00");
        assertThat(unassignedRow.get("collected").decimalValue()).isEqualByComparingTo("1500.00");
        assertThat(unassignedRow.get("missedCount").asInt()).isEqualTo(1);
        assertThat(unassignedRow.get("missedAmount").decimalValue()).isEqualByComparingTo("3000.00");
        assertThat(unassignedRow.get("overdue").decimalValue()).isEqualByComparingTo("1500.00");

        JsonNode totalRow = effJson.get("total");
        assertThat(totalRow).isNotNull();
        assertThat(totalRow.get("loans").asInt()).isEqualTo(3);
        assertThat(totalRow.get("expected").decimalValue()).isEqualByComparingTo("10000.00");
        assertThat(totalRow.get("collected").decimalValue()).isEqualByComparingTo("5500.00");
        assertThat(totalRow.get("efficiencyPercent").decimalValue()).isEqualByComparingTo("55.0");
        assertThat(totalRow.get("advance").decimalValue()).isEqualByComparingTo("0.00");
        assertThat(totalRow.get("penaltyCollected").decimalValue()).isEqualByComparingTo("50.00");
        assertThat(totalRow.get("missedCount").asInt()).isEqualTo(2);
        assertThat(totalRow.get("missedAmount").decimalValue()).isEqualByComparingTo("4500.00");
        assertThat(totalRow.get("overdue").decimalValue()).isEqualByComparingTo("4500.00");
        assertThat(totalRow.get("collectedForOthers").decimalValue()).isEqualByComparingTo("2000.00");

        // OWN sees self only, foreign agentId -> 403 SCOPE_NOT_ALLOWED
        mockMvc.perform(get("/api/reports/agent-efficiency")
                .param("from", today.minusDays(30).toString())
                .param("to", today.toString())
                .with(authentication(ownAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.rows.length()").value(1))
            .andExpect(jsonPath("$.rows[0].agentUserId").value(agent1.getId()));

        mockMvc.perform(get("/api/reports/agent-efficiency")
                .param("from", today.minusDays(30).toString())
                .param("to", today.toString())
                .param("agentId", String.valueOf(agent2.getId()))
                .with(authentication(ownAuth)))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("SCOPE_NOT_ALLOWED"));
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
            ps.setString(2, String.format("6%011d", seq));
            ps.setString(3, String.format("RPTXX%04dY", seq % 10000));
            ps.setString(4, name);
            ps.setString(5, phone);
            ps.setLong(6, branchId);
            ps.setTimestamp(7, Timestamp.from(Instant.parse("2026-12-01T10:00:00Z")));
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    private BusinessLoanAccount saveBizLoan(
        String num, long borrowerId, long branchId, String principal,
        LocalDate disbursedOn, LocalDate closedOn, LoanStatus status, String migratedFrom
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
        l.setEndDate(disbursedOn.plusMonths(4));
        l.setClosedOn(closedOn);
        l.setStatus(status);
        l.setStatusChangedAt(disbursedOn.atStartOfDay());
        l.setMigratedFrom(migratedFrom);
        l.setCachedOutstanding(new BigDecimal(principal));
        return bizAccounts.saveAndFlush(l);
    }

    private BusinessLoanInstallment saveInst(Long loanId, int seq, LocalDate dueDate, String dueAmt) {
        BusinessLoanInstallment i = new BusinessLoanInstallment();
        i.setLoanId(loanId);
        i.setSeqNo(seq);
        i.setDueDate(dueDate);
        i.setPrincipalDue(new BigDecimal(dueAmt));
        i.setInterestDue(BigDecimal.ZERO.setScale(2));
        i.setAmountDue(new BigDecimal(dueAmt));
        i.setPaidAmount(BigDecimal.ZERO.setScale(2));
        i.setStatus(InstallmentStatus.PENDING);
        return bizInstallments.saveAndFlush(i);
    }

    private BusinessLoanReceipt saveReceipt(
        Long loanId, String num, LocalDate date, String amount, Long collectedBy, boolean emiOnly, Long reversesId
    ) {
        BusinessLoanReceipt r = new BusinessLoanReceipt();
        r.setLoanId(loanId);
        r.setReceiptNumber(num);
        r.setRequestId("req-" + num);
        r.setReceiptDate(date);
        r.setAmount(new BigDecimal(amount));
        r.setMode(PaymentMode.CASH);
        r.setEmiOnly(emiOnly);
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

    private void saveStatusHistory(Long loanId, LoanStatus from, LoanStatus to, LocalDate date) {
        BusinessLoanStatusHistory h = new BusinessLoanStatusHistory();
        h.setLoanId(loanId);
        h.setFromStatus(from);
        h.setToStatus(to);
        h.setChangedAt(date.atTime(10, 0));
        h.setChangedBy(SystemUser.ID);
        bizHistory.saveAndFlush(h);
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
            a.setRevertToAgentUserId(agent2.getId());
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
            new AccessClaims(userId, loanType, branches, grants), "t26query", "T26 Query");
    }
}
