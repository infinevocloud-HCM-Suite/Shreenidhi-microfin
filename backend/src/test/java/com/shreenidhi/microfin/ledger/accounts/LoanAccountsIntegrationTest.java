package com.shreenidhi.microfin.ledger.accounts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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
import com.shreenidhi.microfin.core.products.domain.LoanProduct;
import com.shreenidhi.microfin.core.products.domain.LoanProductRepository;
import com.shreenidhi.microfin.ledger.domain.AllocationKind;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.ForeclosureStatus;
import com.shreenidhi.microfin.ledger.domain.InstallmentStatus;
import com.shreenidhi.microfin.ledger.domain.InterestMethod;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import com.shreenidhi.microfin.ledger.domain.ReceiptStatus;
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
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanReceipt;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanReceiptRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanStatusHistory;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanStatusHistoryRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccount;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccountRepository;
import jakarta.persistence.EntityManagerFactory;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.poi.ss.usermodel.Row;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Integration tests I2–I8 and I13 for Loan Accounts list, statement, exports, GROUP fallback, and security. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class LoanAccountsIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired MySQLContainer mysqlContainer;
    @Autowired EntityManagerFactory entityManagerFactory;
    @Autowired Clock clock;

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
    @Autowired BusinessForeclosureRepository bizForeclosures;
    @Autowired GroupLoanAccountRepository grpAccounts;

    private JdbcTemplate jdbc;
    private LocalDate today;
    private Branch branch1;
    private Branch branch2;
    private User agent1;
    private User agent2;
    private Long bizProdId;
    private Long inactiveBizProdId;
    private Long grpProdId;

    private BusinessLoanAccount activeLoan;
    private BusinessLoanAccount writtenOffLoan;
    private BusinessLoanAccount foreclosedLoan;
    private BusinessLoanAccount closedLoanB2;
    private GroupLoanAccount grpLoan;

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

        agent1 = createStaff("t21.a1", "Arjun", "One", branch1.getId());
        agent2 = createStaff("t21.a2", "Bala", "Two", branch1.getId());

        LoanProduct bizActive = loanProductRepository.findByLoanTypeAndActiveTrueOrderByNameAsc(LoanType.BUSINESS)
            .getFirst();
        bizProdId = bizActive.getId();
        inactiveBizProdId = createInactiveBusinessProduct();
        grpProdId = loanProductRepository.findByLoanTypeAndActiveTrueOrderByNameAsc(LoanType.GROUP)
            .getFirst().getId();

        Long custFormula = insertCustomer("CUST-001", "=Formula Borrower", "9876500111", branch1.getId(), 1);
        Long custNormal = insertCustomer("CUST-002", "Priya Sharma", "9876500222", branch1.getId(), 2);
        Long custForeclosed = insertCustomer("CUST-003", "Vikram Rao", "9876500333", branch1.getId(), 3);
        Long custClosed = insertCustomer("CUST-004", "Neha Verma", "9876500444", branch2.getId(), 4);

        activeLoan = seedActiveLoan(custFormula);
        writtenOffLoan = seedWrittenOffLoan(custNormal);
        foreclosedLoan = seedForeclosedLoan(custForeclosed);
        closedLoanB2 = seedClosedLoanB2(custClosed);
        jdbc.update("ALTER TABLE sn_group.loan_account AUTO_INCREMENT = 500");
        grpLoan = seedGroupLoan();

        // Ownership: agent1 holds activeLoan (b1), writtenOffLoan (b1), and closedLoanB2 (b2!).
        // agent2 holds foreclosedLoan; activeLoan also has an old ended assignment for agent2.
        assign(activeLoan.getId(), agent2.getId(), AssignmentKind.PERMANENT,
            today.minusDays(40), today.minusDays(20), AssignmentEndReason.MOVED);
        assign(activeLoan.getId(), agent1.getId(), AssignmentKind.PERMANENT,
            today.minusDays(19), null, null);
        assign(writtenOffLoan.getId(), agent1.getId(), AssignmentKind.PERMANENT,
            today.minusDays(30), null, null);
        assign(closedLoanB2.getId(), agent1.getId(), AssignmentKind.PERMANENT,
            today.minusDays(50), null, null);
        assign(foreclosedLoan.getId(), agent2.getId(), AssignmentKind.PERMANENT,
            today.minusDays(30), null, null);
    }

    @AfterEach
    void tearDown() {
        JobActor.clear();
        cleanAll();
    }

    @Test // I2, I6
    void enforcesAllBranchEmptyAndOwnScopesConsistentlyBetweenListAndStatement() throws Exception {
        // ALL -> all 4 business loans
        mockMvc.perform(get("/api/loans")
                .with(authentication(auth(agent1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
                    Map.of(LoanAccountPermissions.LOAN_ACCOUNT_VIEW, DataScope.ALL)))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(4));

        // BRANCH -> only branch1 loans (3), other branchId -> 403
        mockMvc.perform(get("/api/loans")
                .with(authentication(auth(agent1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
                    Map.of(LoanAccountPermissions.LOAN_ACCOUNT_VIEW, DataScope.BRANCH)))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(3));

        mockMvc.perform(get("/api/loans").param("branchId", String.valueOf(branch2.getId()))
                .with(authentication(auth(agent1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
                    Map.of(LoanAccountPermissions.LOAN_ACCOUNT_VIEW, DataScope.BRANCH)))))
            .andExpect(status().isForbidden());

        // BRANCH with empty branchIds -> empty page
        mockMvc.perform(get("/api/loans")
                .with(authentication(auth(agent1.getId(), LoanType.BUSINESS, Set.of(),
                    Map.of(LoanAccountPermissions.LOAN_ACCOUNT_VIEW, DataScope.BRANCH)))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(0))
            .andExpect(jsonPath("$.content").isEmpty());

        // OWN -> activeLoan, writtenOffLoan, closedLoanB2 (outside branchIds, held!)
        Authentication ownAuth = auth(agent1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
            Map.of(LoanAccountPermissions.LOAN_ACCOUNT_VIEW, DataScope.OWN,
                   LoanAccountPermissions.LOAN_ACCOUNT_EXPORT, DataScope.ALL));
        MvcResult ownRes = mockMvc.perform(get("/api/loans").with(authentication(ownAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(3))
            .andReturn();
        JsonNode content = objectMapper.readTree(ownRes.getResponse().getContentAsString()).get("content");
        assertThat(content).extracting(n -> n.get("loanId").asLong())
            .containsExactlyInAnyOrder(activeLoan.getId(), writtenOffLoan.getId(), closedLoanB2.getId());

        // OWN for agent2: only the loan held today; the ended (MOVED) assignment on activeLoan does not count
        mockMvc.perform(get("/api/loans")
                .with(authentication(auth(agent2.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
                    Map.of(LoanAccountPermissions.LOAN_ACCOUNT_VIEW, DataScope.OWN)))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.content[0].loanId").value(foreclosedLoan.getId()));

        // I6: Statement & statement export scope agree with list: held b2 loan -> 200; unheld / group -> 404
        mockMvc.perform(get("/api/loans/{id}/statement", closedLoanB2.getId()).with(authentication(ownAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.summary.loanId").value(closedLoanB2.getId()));
        mockMvc.perform(get("/api/loans/{id}/statement/export", closedLoanB2.getId()).param("format", "PDF")
                .with(authentication(ownAuth)))
            .andExpect(status().isOk());
        mockMvc.perform(get("/api/loans/{id}/statement", foreclosedLoan.getId()).with(authentication(ownAuth)))
            .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/loans/{id}/statement/export", foreclosedLoan.getId()).param("format", "PDF")
                .with(authentication(ownAuth)))
            .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/loans/{id}/statement", grpLoan.getId()).with(authentication(ownAuth)))
            .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/loans/{id}/statement/export", grpLoan.getId()).param("format", "PDF")
                .with(authentication(ownAuth)))
            .andExpect(status().isNotFound());

        // BRANCH cannot open statement/export of branch2 loan -> 404
        Authentication b1BranchAuth = auth(agent1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
            Map.of(LoanAccountPermissions.LOAN_ACCOUNT_VIEW, DataScope.BRANCH,
                   LoanAccountPermissions.LOAN_ACCOUNT_EXPORT, DataScope.ALL));
        mockMvc.perform(get("/api/loans/{id}/statement", closedLoanB2.getId()).with(authentication(b1BranchAuth)))
            .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/loans/{id}/statement/export", closedLoanB2.getId()).param("format", "PDF")
                .with(authentication(b1BranchAuth)))
            .andExpect(status().isNotFound());
    }

    @Test // I3, I4
    void filtersSearchClosedOnSortQueryCountAndFilterOptions() throws Exception {
        Authentication allBiz = auth(agent1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
            Map.of(LoanAccountPermissions.LOAN_ACCOUNT_VIEW, DataScope.ALL));

        // q by loan number, customer name, phone >= 3 digits, customer number + live-math fields on list row
        mockMvc.perform(get("/api/loans").param("q", "B001/26/001").with(authentication(allBiz)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.content[0].loanId").value(activeLoan.getId()))
            .andExpect(jsonPath("$.content[0].overdueAmount").value(1000.00))
            .andExpect(jsonPath("$.content[0].notYetDueAmount").value(1000.00))
            .andExpect(jsonPath("$.content[0].instalmentOutstanding").value(2000.00))
            .andExpect(jsonPath("$.content[0].penaltyOutstanding").value(50.00))
            .andExpect(jsonPath("$.content[0].bounceOutstanding").value(250.00))
            .andExpect(jsonPath("$.content[0].totalOutstanding").value(2300.00))
            .andExpect(jsonPath("$.content[0].totalCollected").value(1000.00));
        mockMvc.perform(get("/api/loans").param("q", "Formula").with(authentication(allBiz)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.content[0].loanId").value(activeLoan.getId()));
        mockMvc.perform(get("/api/loans").param("q", "98765002").with(authentication(allBiz)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content[0].loanId").value(writtenOffLoan.getId()))
            .andExpect(jsonPath("$.content[0].totalOutstanding").value(0.00))
            .andExpect(jsonPath("$.content[0].totalWrittenOff").value(1500.00))
            .andExpect(jsonPath("$.content[0].dpd").value(0));
        mockMvc.perform(get("/api/loans").param("q", "CUST-003").with(authentication(allBiz)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content[0].loanId").value(foreclosedLoan.getId()))
            .andExpect(jsonPath("$.content[0].totalOutstanding").value(0.00))
            .andExpect(jsonPath("$.content[0].totalRebated").value(200.00));

        // Non-search filters: statuses, branchId (under ALL), productId, disbursed/closed date ranges
        mockMvc.perform(get("/api/loans").param("statuses", "WRITTEN_OFF,FORECLOSED").with(authentication(allBiz)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(2));
        mockMvc.perform(get("/api/loans").param("branchId", String.valueOf(branch2.getId())).with(authentication(allBiz)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.content[0].loanId").value(closedLoanB2.getId()));
        mockMvc.perform(get("/api/loans").param("productId", String.valueOf(inactiveBizProdId)).with(authentication(allBiz)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(get("/api/loans")
                .param("disbursedFrom", today.minusDays(50).toString())
                .param("disbursedTo", today.minusDays(30).toString())
                .with(authentication(allBiz)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.content[0].loanId").value(activeLoan.getId()));
        mockMvc.perform(get("/api/loans")
                .param("closedFrom", today.minusDays(3).toString())
                .param("closedTo", today.toString())
                .with(authentication(allBiz)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(2));

        // closedOn sort puts open loans (closedOn IS NULL) last
        mockMvc.perform(get("/api/loans").param("sort", "closedOn,desc").with(authentication(allBiz)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content[3].loanId").value(activeLoan.getId()));
        // ...also ascending, where MySQL alone would put NULL first (rule 6: open loans always last)
        mockMvc.perform(get("/api/loans").param("sort", "closedOn,asc").with(authentication(allBiz)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content[3].loanId").value(activeLoan.getId()));

        // I4: filter-options returns active & inactive workspace products only + all 6 statuses
        mockMvc.perform(get("/api/loans/filter-options").with(authentication(allBiz)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.statuses.length()").value(6))
            .andExpect(jsonPath("$.products[?(@.id==" + inactiveBizProdId + ")]").exists())
            .andExpect(jsonPath("$.products[?(@.id==" + grpProdId + ")]").isEmpty());

        Authentication allGrp = auth(agent1.getId(), LoanType.GROUP, Set.of(branch1.getId()),
            Map.of(LoanAccountPermissions.LOAN_ACCOUNT_VIEW, DataScope.ALL));
        mockMvc.perform(get("/api/loans/filter-options").with(authentication(allGrp)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.statuses.length()").value(6))
            .andExpect(jsonPath("$.products[?(@.id==" + grpProdId + ")]").exists())
            .andExpect(jsonPath("$.products[?(@.id==" + bizProdId + ")]").isEmpty());

        // I3: bounded SQL statement count <= 15 on a full 100-row page
        seedBulkBusinessLoans(96, branch1.getId(), bizProdId); // total 100 business loans
        Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();
        try {
            mockMvc.perform(get("/api/loans").param("size", "100").with(authentication(allBiz)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content.length()").value(100));
            assertThat(stats.getPrepareStatementCount()).isLessThanOrEqualTo(15L);
        } finally {
            stats.setStatisticsEnabled(false);
        }
    }

    @Test // I5
    void returnsStatementsForActiveWrittenOffForeclosedAndClosedLoans() throws Exception {
        Authentication allBiz = auth(agent1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
            Map.of(LoanAccountPermissions.LOAN_ACCOUNT_VIEW, DataScope.ALL));

        // Active loan: split due, per-instalment allocations & linked charge, loan-level charge, reversal, status history
        mockMvc.perform(get("/api/loans/{id}/statement", activeLoan.getId()).with(authentication(allBiz)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.summary.overdueAmount").value(1000.00))
            .andExpect(jsonPath("$.summary.notYetDueAmount").value(1000.00))
            .andExpect(jsonPath("$.summary.instalmentOutstanding").value(2000.00))
            .andExpect(jsonPath("$.summary.penaltyOutstanding").value(50.00))
            .andExpect(jsonPath("$.summary.bounceOutstanding").value(250.00))
            .andExpect(jsonPath("$.summary.totalOutstanding").value(2300.00))
            .andExpect(jsonPath("$.schedule[0].allocations.length()").value(3)) // RCP-1 + RCP-2 + REV-2
            .andExpect(jsonPath("$.schedule[0].charges.length()").value(1))
            .andExpect(jsonPath("$.charges.length()").value(2))
            .andExpect(jsonPath("$.receipts[0].receipt.receiptNumber").value("REV-102"))
            .andExpect(jsonPath("$.receipts[0].reversesReceiptNumber").value("RCP-102"))
            .andExpect(jsonPath("$.receipts[0].reversalReason").value("Mistake"))
            .andExpect(jsonPath("$.receipts[1].receipt.receiptNumber").value("RCP-102"))
            .andExpect(jsonPath("$.receipts[1].receipt.status").value("REVERSED"))
            .andExpect(jsonPath("$.receipts[1].reversedByReceiptNumber").value("REV-102"))
            .andExpect(jsonPath("$.statusHistory.length()").value(1));

        // WRITTEN_OFF -> 0.00 outstanding, dpd 0, totalWrittenOff > 0
        mockMvc.perform(get("/api/loans/{id}/statement", writtenOffLoan.getId()).with(authentication(allBiz)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.summary.totalOutstanding").value(0.00))
            .andExpect(jsonPath("$.summary.dpd").value(0))
            .andExpect(jsonPath("$.summary.totalWrittenOff").value(1500.00));

        // FORECLOSED -> 0.00 outstanding, dpd 0, totalRebated > 0, settlement marker on settlement receipt
        mockMvc.perform(get("/api/loans/{id}/statement", foreclosedLoan.getId()).with(authentication(allBiz)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.summary.totalOutstanding").value(0.00))
            .andExpect(jsonPath("$.summary.dpd").value(0))
            .andExpect(jsonPath("$.summary.totalRebated").value(200.00))
            .andExpect(jsonPath("$.receipts[0].settlement.rebateAmount").value(200.00));

        // CLOSED -> 0.00 outstanding, dpd 0
        mockMvc.perform(get("/api/loans/{id}/statement", closedLoanB2.getId()).with(authentication(allBiz)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.summary.totalOutstanding").value(0.00))
            .andExpect(jsonPath("$.summary.dpd").value(0));
    }

    @Test // I7
    void exportsListAndStatementAsXlsxAndPdfAndEnforces5000RowLimit() throws Exception {
        Authentication exportAuth = auth(agent1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
            Map.of(LoanAccountPermissions.LOAN_ACCOUNT_VIEW, DataScope.ALL,
                   LoanAccountPermissions.LOAN_ACCOUNT_EXPORT, DataScope.ALL));

        MvcResult listXlsx = mockMvc.perform(get("/api/loans/export").param("format", "XLSX")
                .with(authentication(exportAuth)))
            .andExpect(status().isOk())
            .andExpect(header().string("Content-Type",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
            .andExpect(header().string("Content-Disposition", "attachment; filename=\"loan-accounts.xlsx\""))
            .andExpect(header().string("Cache-Control", "no-store"))
            .andReturn();

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(listXlsx.getResponse().getContentAsByteArray()))) {
            Sheet sheet = wb.getSheet("Loan Accounts");
            assertThat(sheet.getRow(0).getCell(0).getStringCellValue()).isEqualTo("Shreenidhi Finance");
            assertThat(sheet.getLastRowNum()).isEqualTo(9); // 4 letterhead rows + 1 header + 4 rows + 1 Totals row
            boolean foundEscaped = false;
            for (int r = 5; r <= 8; r++) {
                Row row = sheet.getRow(r);
                if ("'=Formula Borrower".equals(row.getCell(1).getStringCellValue())) {
                    foundEscaped = true;
                }
            }
            assertThat(foundEscaped).isTrue();
            Row totalsRow = sheet.getRow(9);
            assertThat(totalsRow.getCell(0).getStringCellValue()).isEqualTo("Totals");
            assertThat(totalsRow.getCell(9).getNumericCellValue()).isEqualTo(12000.00d);
            assertThat(totalsRow.getCell(10).getNumericCellValue()).isEqualTo(1000.00d);
            assertThat(totalsRow.getCell(11).getNumericCellValue()).isEqualTo(50.00d);
            assertThat(totalsRow.getCell(12).getNumericCellValue()).isEqualTo(2300.00d);
            assertThat(totalsRow.getCell(13).getNumericCellValue()).isEqualTo(2800.00d);
        }

        MvcResult listPdf = mockMvc.perform(get("/api/loans/export").param("format", "PDF")
                .with(authentication(exportAuth)))
            .andExpect(status().isOk())
            .andExpect(header().string("Content-Type", "application/pdf"))
            .andExpect(header().string("Content-Disposition", "attachment; filename=\"loan-accounts.pdf\""))
            .andReturn();
        assertThat(new String(listPdf.getResponse().getContentAsByteArray(), 0, 5)).isEqualTo("%PDF-");

        MvcResult stmtXlsx = mockMvc.perform(get("/api/loans/{id}/statement/export", activeLoan.getId())
                .param("format", "XLSX").with(authentication(exportAuth)))
            .andExpect(status().isOk())
            .andExpect(header().string("Content-Disposition", "attachment; filename=\"statement-B001-26-001.xlsx\""))
            .andReturn();
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(stmtXlsx.getResponse().getContentAsByteArray()))) {
            assertThat(wb.getNumberOfSheets()).isEqualTo(5);
            assertThat(wb.getSheet("Summary")).isNotNull();
            assertThat(wb.getSheet("Schedule").getRow(6).getCell(0).getCellStyle().getIndention())
                .isGreaterThan((short) 0);
        }

        MvcResult stmtPdf = mockMvc.perform(get("/api/loans/{id}/statement/export", activeLoan.getId())
                .param("format", "PDF").with(authentication(exportAuth)))
            .andExpect(status().isOk())
            .andReturn();
        assertThat(new String(stmtPdf.getResponse().getContentAsByteArray(), 0, 5)).isEqualTo("%PDF-");

        // 5,001 matching loans -> 400 EXPORT_LIMIT_EXCEEDED without file headers
        seedBulkBusinessLoans(4997, branch1.getId(), bizProdId); // total 5,001
        mockMvc.perform(get("/api/loans/export").param("format", "XLSX").with(authentication(exportAuth)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("EXPORT_LIMIT_EXCEEDED"))
            .andExpect(header().doesNotExist("Content-Disposition"));

        // T-26 I7: T-21 exports log LOAN_ACCOUNTS (XLSX+PDF) and LOAN_STATEMENT (XLSX+PDF); 5,001 failure skips log.
        Integer logCount = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.report_download_log WHERE report_code IN ('LOAN_ACCOUNTS', 'LOAN_STATEMENT')",
            Integer.class);
        assertThat(logCount).isEqualTo(4);
    }

    @Test // I8
    void supportsGroupWorkspaceBranchWithNullBorrowerAgentAndFailClosedOwn() throws Exception {
        Authentication grpBranch = auth(agent1.getId(), LoanType.GROUP, Set.of(branch1.getId()),
            Map.of(LoanAccountPermissions.LOAN_ACCOUNT_VIEW, DataScope.BRANCH));

        mockMvc.perform(get("/api/loans").param("q", "G001/26").with(authentication(grpBranch)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.content[0].borrowerName").value(org.hamcrest.Matchers.matchesPattern("Member\\d+ Synthetic")))
            .andExpect(jsonPath("$.content[0].agentName").isEmpty());

        mockMvc.perform(get("/api/loans/{id}/statement", grpLoan.getId()).with(authentication(grpBranch)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.summary.loanType").value("GROUP"))
            .andExpect(jsonPath("$.summary.borrowerName").value(org.hamcrest.Matchers.matchesPattern("Member\\d+ Synthetic")))
            .andExpect(jsonPath("$.summary.agentName").isEmpty());

        Authentication grpOwn = auth(agent1.getId(), LoanType.GROUP, Set.of(branch1.getId()),
            Map.of(LoanAccountPermissions.LOAN_ACCOUNT_VIEW, DataScope.OWN));
        mockMvc.perform(get("/api/loans").with(authentication(grpOwn)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(get("/api/loans/{id}/statement", grpLoan.getId()).with(authentication(grpOwn)))
            .andExpect(status().isNotFound());
    }

    @Test // I13
    void enforcesAuthPermissionsAndPathValidationAcrossAllFiveEndpoints() throws Exception {
        // 401 unauthenticated
        mockMvc.perform(get("/api/loans")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/loans/filter-options")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/loans/export").param("format", "XLSX")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/loans/{id}/statement", activeLoan.getId())).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/loans/{id}/statement/export", activeLoan.getId()).param("format", "XLSX"))
            .andExpect(status().isUnauthorized());

        // Missing loan.account.view -> 403 on all 5 (even if loan.account.export is granted on exports)
        Authentication exportOnly = auth(agent1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
            Map.of(LoanAccountPermissions.LOAN_ACCOUNT_EXPORT, DataScope.ALL));
        mockMvc.perform(get("/api/loans").with(authentication(exportOnly))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/loans/filter-options").with(authentication(exportOnly))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/loans/export").param("format", "XLSX").with(authentication(exportOnly)))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/loans/{id}/statement", activeLoan.getId()).with(authentication(exportOnly)))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/loans/{id}/statement/export", activeLoan.getId()).param("format", "XLSX")
            .with(authentication(exportOnly))).andExpect(status().isForbidden());

        // View only (no export) -> 403 on the 2 exports
        Authentication viewOnly = auth(agent1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
            Map.of(LoanAccountPermissions.LOAN_ACCOUNT_VIEW, DataScope.BRANCH));
        mockMvc.perform(get("/api/loans/export").param("format", "XLSX").with(authentication(viewOnly)))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/loans/{id}/statement/export", activeLoan.getId()).param("format", "XLSX")
            .with(authentication(viewOnly))).andExpect(status().isForbidden());

        // Export with view+export BRANCH on wrong branchId -> 403
        Authentication branchExport = auth(agent1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
            Map.of(LoanAccountPermissions.LOAN_ACCOUNT_VIEW, DataScope.BRANCH,
                   LoanAccountPermissions.LOAN_ACCOUNT_EXPORT, DataScope.ALL));
        mockMvc.perform(get("/api/loans/export")
                .param("format", "XLSX")
                .param("branchId", String.valueOf(branch2.getId()))
                .with(authentication(branchExport)))
            .andExpect(status().isForbidden());

        // Non-numeric loanId -> 400
        mockMvc.perform(get("/api/loans/abc/statement").with(authentication(branchExport)))
            .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/loans/abc/statement/export").param("format", "XLSX")
            .with(authentication(branchExport))).andExpect(status().isBadRequest());
    }

    private BusinessLoanAccount seedActiveLoan(Long customerId) {
        BusinessLoanAccount l = saveBizAccount("B001/26/001", customerId, branch1.getId(), bizProdId,
            LoanStatus.ACTIVE, today.minusDays(40), today.plusDays(60), null);

        BusinessLoanInstallment i1 = saveInst(l.getId(), 1, today.minusDays(10), "1000.00", "1000.00", InstallmentStatus.PAID);
        BusinessLoanInstallment i2 = saveInst(l.getId(), 2, today.minusDays(3), "1000.00", "0.00", InstallmentStatus.OVERDUE);
        BusinessLoanInstallment i3 = saveInst(l.getId(), 3, today.plusDays(15), "1000.00", "0.00", InstallmentStatus.PENDING);

        BusinessLoanCharge instPen = saveCharge(l.getId(), ChargeType.PENALTY, i1.getId(), "50.00", today.minusDays(8), null);
        saveCharge(l.getId(), ChargeType.BOUNCE, null, "250.00", today.minusDays(6), null);

        BusinessLoanReceipt r1 = saveReceipt(l.getId(), "RCP-101", "1000.00", today.minusDays(9), null, null);
        BusinessLoanReceipt r2 = saveReceipt(l.getId(), "RCP-102", "250.00", today.minusDays(5), null, null);
        BusinessLoanReceipt rev2 = saveReceipt(l.getId(), "REV-102", "-250.00", today.minusDays(4), r2.getId(), "Mistake");

        saveAlloc(r1.getId(), i1.getId(), null, AllocationKind.PRINCIPAL, "1000.00");
        saveAlloc(r2.getId(), i1.getId(), null, AllocationKind.PRINCIPAL, "250.00");
        saveAlloc(rev2.getId(), i1.getId(), null, AllocationKind.PRINCIPAL, "-250.00");

        BusinessLoanStatusHistory h = new BusinessLoanStatusHistory();
        h.setLoanId(l.getId());
        h.setFromStatus(LoanStatus.ACTIVE);
        h.setToStatus(LoanStatus.OVERDUE);
        h.setChangedAt(LocalDateTime.of(today.minusDays(1), java.time.LocalTime.NOON));
        h.setChangedBy(SystemUser.ID);
        h.setReason("Overdue cron");
        bizHistory.saveAndFlush(h);

        return l;
    }

    private BusinessLoanAccount seedWrittenOffLoan(Long customerId) {
        BusinessLoanAccount l = saveBizAccount("B001/26/002", customerId, branch1.getId(), bizProdId,
            LoanStatus.WRITTEN_OFF, today.minusDays(180), today.minusDays(60), today.minusDays(2));
        saveInst(l.getId(), 1, today.minusDays(90), "1500.00", "0.00", InstallmentStatus.OVERDUE);
        saveCharge(l.getId(), ChargeType.WRITE_OFF, null, "-1500.00", today.minusDays(2), null);
        return l;
    }

    private BusinessLoanAccount seedForeclosedLoan(Long customerId) {
        BusinessLoanAccount l = saveBizAccount("B001/26/003", customerId, branch1.getId(), bizProdId,
            LoanStatus.FORECLOSED, today.minusDays(90), today.plusDays(90), today.minusDays(1));
        saveInst(l.getId(), 1, today.plusDays(30), "2000.00", "1800.00", InstallmentStatus.PAID);
        BusinessLoanCharge rebate = saveCharge(l.getId(), ChargeType.REBATE, null, "-200.00", today.minusDays(1), null);
        BusinessLoanReceipt r = saveReceipt(l.getId(), "FCL-103", "1800.00", today.minusDays(1), null, null);

        BusinessForeclosure f = new BusinessForeclosure();
        f.setLoanId(l.getId());
        f.setStatus(ForeclosureStatus.SETTLED);
        f.setRequestedOn(today.minusDays(2));
        f.setRequestedBy(agent1.getId());
        f.setRequestedAt(LocalDateTime.of(today.minusDays(2), java.time.LocalTime.NOON));
        f.setQuoteDate(today.minusDays(1));
        f.setPrincipalOutstanding(new BigDecimal("1800.00"));
        f.setInterestUnpaid(BigDecimal.ZERO);
        f.setUnearnedInterest(new BigDecimal("200.00"));
        f.setRebateComputed(new BigDecimal("200.00"));
        f.setRebateAmount(new BigDecimal("200.00"));
        f.setPenaltyOutstanding(BigDecimal.ZERO);
        f.setFeeOutstanding(BigDecimal.ZERO);
        f.setTotalOutstanding(new BigDecimal("2000.00"));
        f.setSettlementAmount(new BigDecimal("1800.00"));
        f.setReceiptId(r.getId());
        f.setRebateChargeId(rebate.getId());
        bizForeclosures.saveAndFlush(f);
        return l;
    }

    private BusinessLoanAccount seedClosedLoanB2(Long customerId) {
        return saveBizAccount("B002/26/004", customerId, branch2.getId(), bizProdId,
            LoanStatus.CLOSED, today.minusDays(200), today.minusDays(10), today.minusDays(10));
    }

    private GroupLoanAccount seedGroupLoan() {
        long memberId = TestGroupApplications.insertMember(jdbc, branch1.getId());
        long appId = TestGroupApplications.insert(jdbc, memberId, branch1.getId(), grpProdId);
        GroupLoanAccount g = new GroupLoanAccount();
        g.setApplicationId(appId);
        g.setLoanNumber("G001/26/001");
        g.setBorrowerId(memberId);
        g.setBranchId(branch1.getId());
        g.setProductId(grpProdId);
        g.setPrincipal(new BigDecimal("15000.00"));
        g.setInterestRate(new BigDecimal("1.5000"));
        g.setRateBasis(RateBasis.MONTHLY);
        g.setInterestMethod(InterestMethod.FLAT);
        g.setTenureMonths(12);
        g.setRepaymentFrequency(RepaymentFrequency.WEEKLY);
        g.setTotalInterest(new BigDecimal("2700.00"));
        g.setTotalReceivable(new BigDecimal("17700.00"));
        g.setInstalmentAmount(new BigDecimal("340.38"));
        g.setInstalmentCount(52);
        g.setDisbursedOn(today.minusDays(20));
        g.setStartDate(today.minusDays(13));
        g.setEndDate(today.plusDays(300));
        g.setStatus(LoanStatus.ACTIVE);
        g.setStatusChangedAt(LocalDateTime.of(today.minusDays(20), java.time.LocalTime.NOON));
        return grpAccounts.saveAndFlush(g);
    }

    private BusinessLoanAccount saveBizAccount(
        String loanNumber, Long borrowerId, Long branchId, Long productId,
        LoanStatus status, LocalDate disbursedOn, LocalDate endDate, LocalDate closedOn
    ) {
        BusinessLoanAccount l = new BusinessLoanAccount();
        // loan_account.application_id has an FK to loan_application since T-34 (V24).
        l.setApplicationId(TestBusinessApplications.insert(jdbc, borrowerId, branchId, productId));
        l.setLoanNumber(loanNumber);
        l.setBorrowerId(borrowerId);
        l.setBranchId(branchId);
        l.setProductId(productId);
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
        l.setDisbursedOn(disbursedOn);
        l.setStartDate(disbursedOn.plusMonths(1));
        l.setEndDate(endDate);
        l.setClosedOn(closedOn);
        l.setStatus(status);
        l.setStatusChangedAt(LocalDateTime.of(disbursedOn, java.time.LocalTime.NOON));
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

    private BusinessLoanCharge saveCharge(
        Long loanId, ChargeType type, Long installmentId, String amount, LocalDate on, Long reversesId
    ) {
        BusinessLoanCharge c = new BusinessLoanCharge();
        c.setLoanId(loanId);
        c.setChargeType(type);
        c.setInstallmentId(installmentId);
        c.setAmount(new BigDecimal(amount));
        c.setChargedOn(on);
        c.setReversesChargeId(reversesId);
        return bizCharges.saveAndFlush(c);
    }

    private BusinessLoanReceipt saveReceipt(
        Long loanId, String num, String amount, LocalDate on, Long reversesId, String revReason
    ) {
        BusinessLoanReceipt r = new BusinessLoanReceipt();
        r.setLoanId(loanId);
        r.setReceiptNumber(num);
        r.setRequestId("req-" + num);
        r.setReceiptDate(on);
        r.setRecordedAt(LocalDateTime.of(on, java.time.LocalTime.NOON));
        r.setAmount(new BigDecimal(amount));
        r.setMode(PaymentMode.CASH);
        r.setStatus(ReceiptStatus.POSTED);
        r.setCollectedBy(agent1.getId());
        r.setRecordedBy(agent1.getId());
        r.setReversesReceiptId(reversesId);
        r.setReversalReason(revReason);
        r.setOutstandingAfter(BigDecimal.ZERO);
        r.setInstalmentDueAfter(BigDecimal.ZERO);
        r.setChargesDueAfter(BigDecimal.ZERO);
        return bizReceipts.saveAndFlush(r);
    }

    private void saveAlloc(Long receiptId, Long instId, Long chargeId, AllocationKind kind, String amount) {
        BusinessLoanAllocation a = new BusinessLoanAllocation();
        a.setReceiptId(receiptId);
        a.setInstallmentId(instId);
        a.setChargeId(chargeId);
        a.setKind(kind);
        a.setAmount(new BigDecimal(amount));
        bizAllocations.saveAndFlush(a);
    }

    private void assign(
        Long loanId, Long userId, AssignmentKind kind, LocalDate start, LocalDate end, AssignmentEndReason reason
    ) {
        AgentLoanAssignment a = new AgentLoanAssignment();
        a.setLoanId(loanId);
        a.setAgentUserId(userId);
        a.setKind(kind);
        a.setStartDate(start);
        if (end != null) {
            a.close(end, SystemUser.ID, LocalDateTime.of(end, java.time.LocalTime.NOON), reason);
        }
        assignmentRepository.saveAndFlush(a);
    }

    private void seedBulkBusinessLoans(int count, Long branchId, Long productId) {
        Long custId = insertCustomer("CUST-BULK", "Bulk Customer", "9111111111", branchId, 900);
        List<Integer> seq = java.util.stream.IntStream.range(0, count).boxed().toList();
        // loan_account.application_id has an FK to loan_application since T-34 (V24): one synthetic application per loan.
        jdbc.batchUpdate(
            "INSERT INTO sn_business.loan_application "
                + "(application_number, customer_id, branch_id, product_id, requested_amount, sanctioned_amount, "
                + "interest_rate, rate_basis, interest_method, repayment_frequency, tenure_months, "
                + "terms_accepted, current_stage, stage_status, status, applied_on, created_at, created_by) "
                + "VALUES (?, ?, ?, ?, 1000.00, 1000.00, 1.5000, 'MONTHLY', 'FLAT', 'MONTHLY', 3, "
                + "1, 'DISBURSEMENT', 'DONE', 'DISBURSED', '2026-01-10', ?, 1)",
            seq,
            500,
            (ps, i) -> {
                ps.setString(1, String.format("BLK-APP-%05d", i));
                ps.setLong(2, custId);
                ps.setLong(3, branchId);
                ps.setLong(4, productId);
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
            seq,
            500,
            (ps, i) -> {
                ps.setString(1, String.format("BLK-APP-%05d", i));
                ps.setString(2, String.format("BLK-%05d", i));
                ps.setLong(3, custId);
                ps.setLong(4, branchId);
                ps.setLong(5, productId);
                ps.setObject(6, today.minusDays(5));
                ps.setObject(7, today.plusDays(25));
                ps.setObject(8, today.plusDays(85));
                ps.setObject(9, LocalDateTime.of(today.minusDays(5), java.time.LocalTime.NOON));
                ps.setTimestamp(10, Timestamp.from(Instant.parse("2026-12-01T10:00:00Z")));
            });
    }

    private Long createInactiveBusinessProduct() {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                "INSERT INTO sn_core.loan_product "
                    + "(loan_type, code, name, interest_rate, rate_basis, interest_method, allowed_frequencies, min_amount, max_amount, "
                    + "processing_fee_percent, fee_gst_percent, grace_days, overdue_after_days, npa_after_days, "
                    + "backdate_limit_days, foreclosure_rebate_cap_percent, max_active_loans_per_person, "
                    + "skip_sundays, skip_holidays, allow_rate_override, effective_from, is_default, active, "
                    + "created_at, created_by) "
                    + "VALUES ('BUSINESS', 'T21-OLD', 'Legacy Inactive Business', 1.5000, 'MONTHLY', 'FLAT', 'MONTHLY', "
                    + "1000.00, 50000.00, 0.00, 0.00, 0, 1, 90, 0, 100.00, 1, 0, 0, 0, '2025-01-01', 0, 0, ?, 1)",
                Statement.RETURN_GENERATED_KEYS);
            ps.setTimestamp(1, Timestamp.from(Instant.parse("2026-01-01T00:00:00Z")));
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    private Branch createBranch(Long regionId, String code, String name, RoleLoanType loanType) {
        Branch b = new Branch();
        b.setRegionId(regionId);
        b.setCode(code);
        b.setName(name);
        b.setLoanType(loanType);
        return branchRepository.saveAndFlush(b);
    }

    private User createStaff(String username, String first, String last, Long branchId) {
        UserLogin login = new UserLogin();
        login.setUsername(username);
        login.setPasswordHash("$2a$10$dummyhashfordevtestingonly00000000000000000000000000");
        login.setMustResetPassword(false);
        login.setActive(true);
        login = userLoginRepository.saveAndFlush(login);

        User user = new User();
        user.setLoginId(login.getId());
        user.setFirstName(first);
        user.setLastName(last);
        user.setActive(true);
        user = userRepository.saveAndFlush(user);

        UserBranch ub = new UserBranch();
        ub.setUserId(user.getId());
        ub.setBranchId(branchId);
        ub.setPrimaryBranch(true);
        userBranchRepository.saveAndFlush(ub);
        return user;
    }

    private Long insertCustomer(String custNo, String name, String phone, Long branchId, int seq) {
        String aadhaar = String.format("4%011d", seq);
        String pan = String.format("T21XX%04dY", seq % 10000);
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
        jdbc.update("DELETE FROM sn_business.application_file");
        jdbc.update("DELETE FROM sn_business.guarantor");
        jdbc.update("DELETE FROM sn_business.loan_application");
        jdbc.update("DELETE FROM sn_business.customer_file");
        jdbc.update("DELETE FROM sn_business.customer");
        jdbc.update("DELETE FROM sn_group.member_loan_application");
        jdbc.update("DELETE FROM sn_group.centre");
        jdbc.update("DELETE FROM sn_group.member");
        jdbc.update("DELETE FROM sn_core.report_download_log");
        jdbc.update("DELETE FROM sn_core.audit_log");
        jdbc.update("DELETE FROM sn_core.number_sequence");
        jdbc.update("DELETE FROM sn_core.loan_product WHERE code LIKE 'T21-%'");
        jdbc.update("DELETE FROM sn_core.user_branch");
        jdbc.update("DELETE FROM sn_core.user_role WHERE user_id > 1");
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
            new AccessClaims(userId, loanType, branches, grants), "t21user", "T21 User");
    }
}
