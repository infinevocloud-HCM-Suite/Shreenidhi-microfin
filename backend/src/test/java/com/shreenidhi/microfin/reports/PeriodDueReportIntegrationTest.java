package com.shreenidhi.microfin.reports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.business.agents.domain.AgentLoanAssignment;
import com.shreenidhi.microfin.business.agents.domain.AgentLoanAssignmentRepository;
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
import com.shreenidhi.microfin.ledger.domain.InstallmentStatus;
import com.shreenidhi.microfin.ledger.domain.InterestMethod;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import com.shreenidhi.microfin.ledger.domain.RepaymentFrequency;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallment;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccount;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanInstallment;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanInstallmentRepository;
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
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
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

/** Integration tests for Period Due List endpoints, scopes, export, and download log (T-55 I1–I10). */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class PeriodDueReportIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired MySQLContainer mysqlContainer;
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

        agent1 = createStaff("t55.a1", "Arjun", "One", branch1.getId());
        agent2 = createStaff("t55.a2", "Bala", "Two", branch1.getId());

        bizProdId = loanProductRepository.findByLoanTypeAndActiveTrueOrderByNameAsc(LoanType.BUSINESS)
            .getFirst().getId();
        grpProdId = loanProductRepository.findByLoanTypeAndActiveTrueOrderByNameAsc(LoanType.GROUP)
            .getFirst().getId();

        Long cust1 = insertCustomer("C-55-1", "Meena Devi", "9845111001", branch1.getId(), 1);
        Long cust2 = insertCustomer("C-55-2", "Ravi Kumar", "9845111002", branch1.getId(), 2);
        Long cust3 = insertCustomer("C-55-3", "Sita Verma", "9845111003", branch2.getId(), 3);

        // Active loan in branch1 held by agent1
        BusinessLoanAccount l1 = saveBizLoan("B001/55/001", cust1, branch1.getId(), LoanStatus.ACTIVE, "LEG-55");
        assign(l1.getId(), agent1.getId(), today.minusDays(20));
        // Overdue unpaid instalment (today-2)
        saveBizInst(l1.getId(), 1, today.minusDays(2), "800.00", "200.00", "0.00", InstallmentStatus.OVERDUE);
        // Today partly paid instalment
        saveBizInst(l1.getId(), 2, today, "800.00", "200.00", "400.00", InstallmentStatus.PARTLY_PAID);
        // Future pending instalment (today+3)
        saveBizInst(l1.getId(), 3, today.plusDays(3), "800.00", "200.00", "0.00", InstallmentStatus.PENDING);

        // Closed loan in branch1 — must NEVER appear
        BusinessLoanAccount lClosed = saveBizLoan("B001/55/002", cust2, branch1.getId(), LoanStatus.CLOSED, null);
        saveBizInst(lClosed.getId(), 1, today.plusDays(2), "500.00", "100.00", "0.00", InstallmentStatus.PENDING);

        // Written-off loan in branch1 — must NEVER appear
        BusinessLoanAccount lWrittenOff = saveBizLoan("B001/55/003", cust2, branch1.getId(), LoanStatus.WRITTEN_OFF, null);
        saveBizInst(lWrittenOff.getId(), 1, today.plusDays(2), "500.00", "100.00", "0.00", InstallmentStatus.PENDING);

        // Foreclosed loan in branch1 — must NEVER appear
        BusinessLoanAccount lForeclosed = saveBizLoan("B001/55/005", cust2, branch1.getId(), LoanStatus.FORECLOSED, null);
        saveBizInst(lForeclosed.getId(), 1, today.plusDays(2), "500.00", "100.00", "0.00", InstallmentStatus.PENDING);

        // Active loan in branch2 held by agent2 — paid instalment (today+1)
        BusinessLoanAccount l2 = saveBizLoan("B002/55/004", cust3, branch2.getId(), LoanStatus.OVERDUE, null);
        assign(l2.getId(), agent2.getId(), today.minusDays(20));
        saveBizInst(l2.getId(), 1, today.plusDays(1), "1000.00", "200.00", "1200.00", InstallmentStatus.PAID);

        // Group loan in sn_group (branch1) — must only appear in GROUP workspace
        long memberId = TestGroupApplications.insertMember(jdbc, branch1.getId());
        long grpAppId = TestGroupApplications.insert(jdbc, memberId, branch1.getId(), grpProdId);
        GroupLoanAccount g = new GroupLoanAccount();
        g.setApplicationId(grpAppId);
        g.setLoanNumber("G001/55/001");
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
        g.setStatus(LoanStatus.ACTIVE);
        g.setStatusChangedAt(today.minusDays(20).atStartOfDay());
        g.setCachedOutstanding(new BigDecimal("4000.00"));
        g = grpAccounts.saveAndFlush(g);

        GroupLoanInstallment gi = new GroupLoanInstallment();
        gi.setLoanId(g.getId());
        gi.setSeqNo(1);
        gi.setDueDate(today.plusDays(2));
        gi.setPrincipalDue(new BigDecimal("1000.00"));
        gi.setInterestDue(new BigDecimal("80.00"));
        gi.setAmountDue(new BigDecimal("1080.00"));
        gi.setPaidAmount(new BigDecimal("0.00"));
        gi.setStatus(InstallmentStatus.PENDING);
        grpInstallments.saveAndFlush(gi);
    }

    @AfterEach
    void tearDown() {
        cleanAll();
        JobActor.clear();
    }

    @Test // I1
    void returns403WithoutViewPermission() throws Exception {
        mockMvc.perform(get("/api/reports/period-due")
                .with(authentication(auth(agent1.getId(), LoanType.BUSINESS, Set.of(), Map.of()))))
            .andExpect(status().isForbidden());
    }

    @Test // I2
    void returns403OnExportWithoutExportPermission() throws Exception {
        mockMvc.perform(get("/api/reports/period-due/export?format=XLSX")
                .with(authentication(auth(agent1.getId(), LoanType.BUSINESS, Set.of(),
                    Map.of(ReportPermissions.PERIOD_DUE_VIEW, DataScope.ALL)))))
            .andExpect(status().isForbidden());
    }

    @Test // I3 & I4
    void adminSeesOrderedActiveInstalmentsTotalsAndLogsOnlyPageZero() throws Exception {
        Authentication admin = auth(1L, LoanType.BUSINESS, Set.of(),
            Map.of(ReportPermissions.PERIOD_DUE_VIEW, DataScope.ALL));

        MvcResult res = mockMvc.perform(get("/api/reports/period-due")
                .param("from", today.minusDays(3).toString())
                .param("to", today.plusDays(5).toString())
                .param("size", "2")
                .param("page", "0")
                .with(authentication(admin)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalRows").value(4))
            .andExpect(jsonPath("$.rows.length()").value(2))
            .andExpect(jsonPath("$.rows[0].loanNumber").value("B001/55/001"))
            .andExpect(jsonPath("$.rows[0].seqNo").value(1))
            .andExpect(jsonPath("$.rows[0].status").value("OVERDUE"))
            .andExpect(jsonPath("$.rows[0].migrated").value(true))
            .andExpect(jsonPath("$.rows[1].loanNumber").value("B001/55/001"))
            .andExpect(jsonPath("$.rows[1].seqNo").value(2))
            .andExpect(jsonPath("$.rows[1].status").value("PARTLY_PAID"))
            .andExpect(jsonPath("$.totals.instalments").value(4))
            .andExpect(jsonPath("$.totals.loans").value(2))
            .andReturn();

        JsonNode totals = objectMapper.readTree(res.getResponse().getContentAsString()).get("totals");
        assertThat(new BigDecimal(totals.get("principalDue").asString())).isEqualByComparingTo("3400.00");
        assertThat(new BigDecimal(totals.get("interestDue").asString())).isEqualByComparingTo("800.00");
        assertThat(new BigDecimal(totals.get("amountDue").asString())).isEqualByComparingTo("4200.00");
        assertThat(new BigDecimal(totals.get("paidAmount").asString())).isEqualByComparingTo("1600.00");
        assertThat(new BigDecimal(totals.get("balanceDue").asString())).isEqualByComparingTo("2600.00");

        Integer logCountAfterPage0 = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.report_download_log WHERE report_code = 'PERIOD_DUE' AND format = 'SCREEN'",
            Integer.class);
        assertThat(logCountAfterPage0).isEqualTo(1);

        // Rule 10: the SCREEN row carries the total matching row count, no branch and the filter map
        Map<String, Object> screenLog = jdbc.queryForMap(
            "SELECT row_count, branch_id, filters_json FROM sn_core.report_download_log "
                + "WHERE report_code = 'PERIOD_DUE' AND format = 'SCREEN'");
        assertThat(((Number) screenLog.get("row_count")).intValue()).isEqualTo(4);
        assertThat(screenLog.get("branch_id")).isNull();
        JsonNode screenFilters = objectMapper.readTree(String.valueOf(screenLog.get("filters_json")));
        assertThat(screenFilters.get("from").asText()).isEqualTo(today.minusDays(3).toString());
        assertThat(screenFilters.get("to").asText()).isEqualTo(today.plusDays(5).toString());
        assertThat(screenFilters.get("status").asText()).isEqualTo("ALL");

        // I4: page 1 returns remaining 2 rows and does NOT add another SCREEN log
        mockMvc.perform(get("/api/reports/period-due")
                .param("from", today.minusDays(3).toString())
                .param("to", today.plusDays(5).toString())
                .param("size", "2")
                .param("page", "1")
                .with(authentication(admin)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.rows.length()").value(2))
            .andExpect(jsonPath("$.rows[0].loanNumber").value("B002/55/004"))
            .andExpect(jsonPath("$.rows[0].status").value("PAID"))
            .andExpect(jsonPath("$.rows[1].loanNumber").value("B001/55/001"))
            .andExpect(jsonPath("$.rows[1].seqNo").value(3))
            .andExpect(jsonPath("$.rows[1].status").value("PENDING"));

        Integer logCountAfterPage1 = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.report_download_log WHERE report_code = 'PERIOD_DUE' AND format = 'SCREEN'",
            Integer.class);
        assertThat(logCountAfterPage1).isEqualTo(1);
    }

    @Test // I5
    void statusFiltersReturnExactSubsets() throws Exception {
        Authentication admin = auth(1L, LoanType.BUSINESS, Set.of(),
            Map.of(ReportPermissions.PERIOD_DUE_VIEW, DataScope.ALL));

        MvcResult overdue = mockMvc.perform(get("/api/reports/period-due")
                .param("from", today.minusDays(3).toString())
                .param("to", today.plusDays(5).toString())
                .param("status", "OVERDUE")
                .with(authentication(admin)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalRows").value(1))
            .andExpect(jsonPath("$.rows[0].seqNo").value(1))
            .andExpect(jsonPath("$.totals.instalments").value(1))
            .andExpect(jsonPath("$.totals.loans").value(1))
            .andReturn();
        assertTotals(overdue, "800.00", "200.00", "1000.00", "0.00", "1000.00");

        MvcResult unpaid = mockMvc.perform(get("/api/reports/period-due")
                .param("from", today.minusDays(3).toString())
                .param("to", today.plusDays(5).toString())
                .param("status", "UNPAID")
                .with(authentication(admin)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalRows").value(3))
            .andExpect(jsonPath("$.totals.instalments").value(3))
            .andExpect(jsonPath("$.totals.loans").value(1))
            .andReturn();
        assertTotals(unpaid, "2400.00", "600.00", "3000.00", "400.00", "2600.00");

        MvcResult paid = mockMvc.perform(get("/api/reports/period-due")
                .param("from", today.minusDays(3).toString())
                .param("to", today.plusDays(5).toString())
                .param("status", "PAID")
                .with(authentication(admin)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalRows").value(1))
            .andExpect(jsonPath("$.rows[0].loanNumber").value("B002/55/004"))
            .andExpect(jsonPath("$.totals.instalments").value(1))
            .andExpect(jsonPath("$.totals.loans").value(1))
            .andReturn();
        assertTotals(paid, "1000.00", "200.00", "1200.00", "1200.00", "0.00");
    }

    @Test // §2.2 & §10 empty scopes
    void emptyScopesReturnZeroRowsAndZeroTotals() throws Exception {
        Authentication emptyBranch = auth(agent1.getId(), LoanType.BUSINESS, Set.of(),
            Map.of(ReportPermissions.PERIOD_DUE_VIEW, DataScope.BRANCH));
        MvcResult branchRes = mockMvc.perform(get("/api/reports/period-due")
                .param("from", today.minusDays(3).toString())
                .param("to", today.plusDays(5).toString())
                .with(authentication(emptyBranch)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalRows").value(0))
            .andExpect(jsonPath("$.rows.length()").value(0))
            .andExpect(jsonPath("$.totals.instalments").value(0))
            .andExpect(jsonPath("$.totals.loans").value(0))
            .andReturn();
        assertTotals(branchRes, "0.00", "0.00", "0.00", "0.00", "0.00");

        User idleAgent = createStaff("t55.idle", "Idle", "Agent", branch1.getId());
        Authentication emptyOwn = auth(idleAgent.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
            Map.of(ReportPermissions.PERIOD_DUE_VIEW, DataScope.OWN));
        MvcResult ownRes = mockMvc.perform(get("/api/reports/period-due")
                .param("from", today.minusDays(3).toString())
                .param("to", today.plusDays(5).toString())
                .with(authentication(emptyOwn)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalRows").value(0))
            .andExpect(jsonPath("$.rows.length()").value(0))
            .andExpect(jsonPath("$.totals.instalments").value(0))
            .andExpect(jsonPath("$.totals.loans").value(0))
            .andReturn();
        assertTotals(ownRes, "0.00", "0.00", "0.00", "0.00", "0.00");
    }

    @Test // §2.6 & §10 search and agentId filters
    void searchAndAgentFiltersMatchExpectedLoansAndRejectShortQuery() throws Exception {
        Authentication admin = auth(1L, LoanType.BUSINESS, Set.of(),
            Map.of(ReportPermissions.PERIOD_DUE_VIEW, DataScope.ALL));

        mockMvc.perform(get("/api/reports/period-due")
                .param("from", today.minusDays(3).toString())
                .param("to", today.plusDays(5).toString())
                .param("agentId", agent2.getId().toString())
                .with(authentication(admin)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalRows").value(1))
            .andExpect(jsonPath("$.rows[0].loanNumber").value("B002/55/004"));

        mockMvc.perform(get("/api/reports/period-due")
                .param("from", today.minusDays(3).toString())
                .param("to", today.plusDays(5).toString())
                .param("q", "Meena")
                .with(authentication(admin)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalRows").value(3))
            .andExpect(jsonPath("$.rows[0].loanNumber").value("B001/55/001"));

        mockMvc.perform(get("/api/reports/period-due")
                .param("from", today.minusDays(3).toString())
                .param("to", today.plusDays(5).toString())
                .param("q", "9845111003")
                .with(authentication(admin)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalRows").value(1))
            .andExpect(jsonPath("$.rows[0].loanNumber").value("B002/55/004"));

        mockMvc.perform(get("/api/reports/period-due")
                .param("from", today.minusDays(3).toString())
                .param("to", today.plusDays(5).toString())
                .param("q", "a")
                .with(authentication(admin)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_FILTER"));
    }

    @Test // §2.1 missing workspace
    void missingWorkspaceReturns403() throws Exception {
        Authentication noWorkspace = auth(1L, null, Set.of(),
            Map.of(ReportPermissions.PERIOD_DUE_VIEW, DataScope.ALL));
        mockMvc.perform(get("/api/reports/period-due")
                .with(authentication(noWorkspace)))
            .andExpect(status().isForbidden());
    }

    @Test // I6
    void branchScopeRestrictsAndRejectsOtherBranch() throws Exception {
        Authentication branchUser = auth(agent1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
            Map.of(ReportPermissions.PERIOD_DUE_VIEW, DataScope.BRANCH));

        mockMvc.perform(get("/api/reports/period-due")
                .param("from", today.minusDays(3).toString())
                .param("to", today.plusDays(5).toString())
                .param("branchId", branch2.getId().toString())
                .with(authentication(branchUser)))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("SCOPE_NOT_ALLOWED"));

        mockMvc.perform(get("/api/reports/period-due")
                .param("from", today.minusDays(3).toString())
                .param("to", today.plusDays(5).toString())
                .with(authentication(branchUser)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalRows").value(3))
            .andExpect(jsonPath("$.rows[0].loanNumber").value("B001/55/001"));
    }

    @Test // I7
    void ownScopeRestrictsToHeldLoansAndRejectsOtherAgent() throws Exception {
        Authentication ownUser = auth(agent1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
            Map.of(ReportPermissions.PERIOD_DUE_VIEW, DataScope.OWN));

        mockMvc.perform(get("/api/reports/period-due")
                .param("from", today.minusDays(3).toString())
                .param("to", today.plusDays(5).toString())
                .param("agentId", agent2.getId().toString())
                .with(authentication(ownUser)))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("SCOPE_NOT_ALLOWED"));

        mockMvc.perform(get("/api/reports/period-due")
                .param("from", today.minusDays(3).toString())
                .param("to", today.plusDays(5).toString())
                .with(authentication(ownUser)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalRows").value(3))
            .andExpect(jsonPath("$.rows[0].loanNumber").value("B001/55/001"));
    }

    @Test // I8
    void groupWorkspaceQueriesOnlyGroupSchema() throws Exception {
        Authentication groupAdmin = auth(1L, LoanType.GROUP, Set.of(),
            Map.of(ReportPermissions.PERIOD_DUE_VIEW, DataScope.ALL));

        mockMvc.perform(get("/api/reports/period-due")
                .param("from", today.minusDays(3).toString())
                .param("to", today.plusDays(5).toString())
                .with(authentication(groupAdmin)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalRows").value(1))
            .andExpect(jsonPath("$.rows[0].loanNumber").value("G001/55/001"));
    }

    @Test // I9
    void exportStreamsValidXlsxAndPdfAndLogsDownload() throws Exception {
        Authentication admin = auth(1L, LoanType.BUSINESS, Set.of(), Map.of(
            ReportPermissions.PERIOD_DUE_VIEW, DataScope.ALL,
            ReportPermissions.EXPORT, DataScope.ALL));

        MvcResult xlsx = mockMvc.perform(get("/api/reports/period-due/export")
                .param("format", "XLSX")
                .param("from", today.minusDays(3).toString())
                .param("to", today.plusDays(5).toString())
                .with(authentication(admin)))
            .andExpect(status().isOk())
            .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("period-due.xlsx")))
            .andReturn();

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx.getResponse().getContentAsByteArray()))) {
            assertThat(wb.getNumberOfSheets()).isEqualTo(1);
            assertThat(wb.getSheetAt(0).getLastRowNum()).isGreaterThanOrEqualTo(4);
        }

        MvcResult pdf = mockMvc.perform(get("/api/reports/period-due/export")
                .param("format", "PDF")
                .param("from", today.minusDays(3).toString())
                .param("to", today.plusDays(5).toString())
                .with(authentication(admin)))
            .andExpect(status().isOk())
            .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("period-due.pdf")))
            .andReturn();
        assertThat(pdf.getResponse().getContentAsByteArray()).isNotEmpty();

        List<String> loggedFormats = jdbc.queryForList(
            "SELECT format FROM sn_core.report_download_log WHERE report_code = 'PERIOD_DUE' ORDER BY id ASC",
            String.class);
        assertThat(loggedFormats).containsExactly("XLSX", "PDF");

        // Rule 10: every export row carries the total matching row count and the filter map
        List<Map<String, Object>> exportLogs = jdbc.queryForList(
            "SELECT row_count, branch_id, filters_json FROM sn_core.report_download_log "
                + "WHERE report_code = 'PERIOD_DUE' ORDER BY id ASC");
        for (Map<String, Object> row : exportLogs) {
            assertThat(((Number) row.get("row_count")).intValue()).isEqualTo(4);
            assertThat(row.get("branch_id")).isNull();
            JsonNode f = objectMapper.readTree(String.valueOf(row.get("filters_json")));
            assertThat(f.get("from").asText()).isEqualTo(today.minusDays(3).toString());
            assertThat(f.get("status").asText()).isEqualTo("ALL");
        }
    }

    @Test // §10: a window entirely in the future never yields OVERDUE
    void futureWindowShowsUnpaidRowsAsPendingNeverOverdue() throws Exception {
        Authentication admin = auth(1L, LoanType.BUSINESS, Set.of(),
            Map.of(ReportPermissions.PERIOD_DUE_VIEW, DataScope.ALL));

        mockMvc.perform(get("/api/reports/period-due")
                .param("from", today.plusDays(1).toString())
                .param("to", today.plusDays(7).toString())
                .with(authentication(admin)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalRows").value(2))
            .andExpect(jsonPath("$.rows[0].loanNumber").value("B002/55/004"))
            .andExpect(jsonPath("$.rows[0].status").value("PAID"))
            .andExpect(jsonPath("$.rows[1].loanNumber").value("B001/55/001"))
            .andExpect(jsonPath("$.rows[1].seqNo").value(3))
            .andExpect(jsonPath("$.rows[1].status").value("PENDING"));

        mockMvc.perform(get("/api/reports/period-due")
                .param("from", today.plusDays(1).toString())
                .param("to", today.plusDays(7).toString())
                .param("status", "OVERDUE")
                .with(authentication(admin)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalRows").value(0))
            .andExpect(jsonPath("$.rows.length()").value(0));
    }

    @Test // I10
    void invertedDateRangeReturns400InvalidFilter() throws Exception {
        Authentication admin = auth(1L, LoanType.BUSINESS, Set.of(),
            Map.of(ReportPermissions.PERIOD_DUE_VIEW, DataScope.ALL));

        mockMvc.perform(get("/api/reports/period-due")
                .param("from", "2026-12-10")
                .param("to", "2026-12-01")
                .with(authentication(admin)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_FILTER"));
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
            ps.setString(3, String.format("PDDXX%04dY", seq % 10000));
            ps.setString(4, name);
            ps.setString(5, phone);
            ps.setLong(6, branchId);
            ps.setTimestamp(7, Timestamp.from(Instant.parse("2026-12-01T10:00:00Z")));
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    private BusinessLoanAccount saveBizLoan(
        String loanNumber, Long borrowerId, Long branchId, LoanStatus status, String migratedFrom
    ) {
        long appId = TestBusinessApplications.insert(jdbc, borrowerId, branchId, bizProdId);
        BusinessLoanAccount la = new BusinessLoanAccount();
        la.setApplicationId(appId);
        la.setLoanNumber(loanNumber);
        la.setBorrowerId(borrowerId);
        la.setBranchId(branchId);
        la.setProductId(bizProdId);
        la.setPrincipal(new BigDecimal("10000.00"));
        la.setInterestRate(new BigDecimal("24.0000"));
        la.setRateBasis(RateBasis.ANNUAL);
        la.setInterestMethod(InterestMethod.FLAT);
        la.setTenureMonths(10);
        la.setRepaymentFrequency(RepaymentFrequency.MONTHLY);
        la.setTotalInterest(new BigDecimal("2000.00"));
        la.setTotalReceivable(new BigDecimal("12000.00"));
        la.setInstalmentAmount(new BigDecimal("1200.00"));
        la.setInstalmentCount(10);
        la.setDisbursedOn(today.minusDays(30));
        la.setStartDate(today.minusDays(30));
        la.setEndDate(today.plusMonths(10));
        la.setStatus(status);
        la.setStatusChangedAt(today.minusDays(30).atStartOfDay());
        la.setMigratedFrom(migratedFrom);
        la.setCachedOutstanding(new BigDecimal("10000.00"));
        return bizAccounts.saveAndFlush(la);
    }

    private void saveBizInst(
        Long loanId, int seq, LocalDate dueDate, String principal, String interest, String paid, InstallmentStatus status
    ) {
        BusinessLoanInstallment i = new BusinessLoanInstallment();
        i.setLoanId(loanId);
        i.setSeqNo(seq);
        i.setDueDate(dueDate);
        BigDecimal p = new BigDecimal(principal);
        BigDecimal intr = new BigDecimal(interest);
        i.setPrincipalDue(p);
        i.setInterestDue(intr);
        i.setAmountDue(p.add(intr));
        i.setPaidAmount(new BigDecimal(paid));
        i.setStatus(status);
        bizInstallments.saveAndFlush(i);
    }

    private void assign(Long loanId, Long agentId, LocalDate from) {
        AgentLoanAssignment a = new AgentLoanAssignment();
        a.setLoanId(loanId);
        a.setAgentUserId(agentId);
        a.setKind(AssignmentKind.PERMANENT);
        a.setStartDate(from);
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

    private void assertTotals(
        MvcResult result, String principal, String interest, String amount, String paid, String balance
    ) throws Exception {
        JsonNode totals = objectMapper.readTree(result.getResponse().getContentAsString()).get("totals");
        assertThat(new BigDecimal(totals.get("principalDue").asString())).isEqualByComparingTo(principal);
        assertThat(new BigDecimal(totals.get("interestDue").asString())).isEqualByComparingTo(interest);
        assertThat(new BigDecimal(totals.get("amountDue").asString())).isEqualByComparingTo(amount);
        assertThat(new BigDecimal(totals.get("paidAmount").asString())).isEqualByComparingTo(paid);
        assertThat(new BigDecimal(totals.get("balanceDue").asString())).isEqualByComparingTo(balance);
    }

    private static Authentication auth(
        Long userId, LoanType loanType, Set<Long> branches, Map<String, DataScope> grants
    ) {
        return AccessAuthentications.from(
            new AccessClaims(userId, loanType, branches, grants), "t55query", "T55 Query");
    }
}
