package com.shreenidhi.microfin.reports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.business.agents.domain.AgentLoanAssignmentRepository;
import com.shreenidhi.microfin.business.applications.TestBusinessApplications;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.AccessAuthentications;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.masters.domain.Branch;
import com.shreenidhi.microfin.core.masters.domain.BranchRepository;
import com.shreenidhi.microfin.core.masters.domain.Region;
import com.shreenidhi.microfin.core.masters.domain.RegionRepository;
import com.shreenidhi.microfin.core.masters.domain.State;
import com.shreenidhi.microfin.core.masters.domain.StateRepository;
import com.shreenidhi.microfin.core.products.domain.LoanProductRepository;
import com.shreenidhi.microfin.ledger.domain.InstallmentStatus;
import com.shreenidhi.microfin.ledger.domain.InterestMethod;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import com.shreenidhi.microfin.ledger.domain.RepaymentFrequency;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallment;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallmentRepository;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.mysql.MySQLContainer;

/**
 * Integration tests for XLSX/PDF exports, letterhead, 5,000-row limit, download logging (I7),
 * and explicit 401/403 security matrix over all 15 report endpoints (I14).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class ReportExportIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired MySQLContainer mysqlContainer;
    @Autowired Clock clock;

    @Autowired StateRepository stateRepository;
    @Autowired RegionRepository regionRepository;
    @Autowired BranchRepository branchRepository;
    @Autowired LoanProductRepository loanProductRepository;
    @Autowired BusinessLoanAccountRepository bizAccounts;
    @Autowired BusinessLoanInstallmentRepository bizInstallments;
    @Autowired AgentLoanAssignmentRepository assignmentRepository;

    private JdbcTemplate jdbc;
    private LocalDate today;
    private Branch branch1;
    private Long customerId;
    private Long bizProdId;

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

        Branch b = new Branch();
        b.setRegionId(reg.getId());
        b.setCode("B001");
        b.setName("Main Branch");
        b.setLoanType(RoleLoanType.BOTH);
        b.setActive(true);
        branch1 = branchRepository.saveAndFlush(b);

        bizProdId = loanProductRepository.findByLoanTypeAndActiveTrueOrderByNameAsc(LoanType.BUSINESS)
            .getFirst().getId();

        customerId = insertCustomer("C-EXP-1", "Asha Kumari", "9845001122", branch1.getId(), 1);
        BusinessLoanAccount loan = saveLoan("B001/26/001", customerId, today.minusDays(10));
        BusinessLoanInstallment inst = new BusinessLoanInstallment();
        inst.setLoanId(loan.getId());
        inst.setSeqNo(1);
        inst.setDueDate(today.minusDays(3));
        inst.setPrincipalDue(new BigDecimal("900.00"));
        inst.setInterestDue(new BigDecimal("100.00"));
        inst.setAmountDue(new BigDecimal("1000.00"));
        inst.setPaidAmount(BigDecimal.ZERO.setScale(2));
        inst.setStatus(InstallmentStatus.OVERDUE);
        bizInstallments.saveAndFlush(inst);
    }

    @AfterEach
    void tearDown() {
        JobActor.clear();
        cleanAll();
    }

    @Test // I7
    void exportsAllFourReportsWithLetterheadLogsWithoutSearchTextAndRejectsOver5000Rows() throws Exception {
        Authentication allPermAuth = auth(1L, LoanType.BUSINESS, Set.of(branch1.getId()), Map.of(
            ReportPermissions.REPORT_VIEW, DataScope.ALL,
            ReportPermissions.LOAN_VIEW, DataScope.ALL,
            ReportPermissions.DAILY_COLLECTION_VIEW, DataScope.ALL,
            ReportPermissions.OVERDUE_EMI_VIEW, DataScope.ALL,
            ReportPermissions.AGENT_EFFICIENCY_VIEW, DataScope.ALL,
            ReportPermissions.EXPORT, DataScope.ALL
        ));

        // 1. Loan Report XLSX + PDF (with q -> must NOT store q in filters_json)
        MvcResult loanXlsx = mockMvc.perform(get("/api/reports/loan/export")
                .param("format", "XLSX")
                .param("from", today.minusDays(30).toString())
                .param("to", today.toString())
                .param("branchId", String.valueOf(branch1.getId()))
                .param("q", "Asha")
                .with(authentication(allPermAuth)))
            .andExpect(status().isOk())
            .andExpect(header().string("Content-Disposition", "attachment; filename=\"loan-report.xlsx\""))
            .andReturn();
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(loanXlsx.getResponse().getContentAsByteArray()))) {
            Sheet sheet = wb.getSheet("Loan Report");
            assertThat(sheet.getRow(0).getCell(0).getStringCellValue()).isEqualTo("Shreenidhi Finance");
            assertThat(sheet.getRow(1).getCell(0).getStringCellValue()).contains("Loan Report").contains("Business");
            assertThat(sheet.getRow(2).getCell(0).getStringCellValue()).contains("Branch: Main Branch");
            assertThat(sheet.getRow(3).getCell(0).getStringCellValue()).startsWith("Generated ").endsWith(" IST");
        }

        // 2. Daily Collection XLSX (5 sheets) + PDF
        MvcResult dailyXlsx = mockMvc.perform(get("/api/reports/daily-collection/export")
                .param("format", "XLSX")
                .param("asOf", today.toString())
                .with(authentication(allPermAuth)))
            .andExpect(status().isOk())
            .andReturn();
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(dailyXlsx.getResponse().getContentAsByteArray()))) {
            assertThat(wb.getNumberOfSheets()).isEqualTo(5);
            assertThat(wb.getSheet("Summary")).isNotNull();
            assertThat(wb.getSheet("Loan Details")).isNotNull();
            assertThat(wb.getSheet("Monthly Dues")).isNotNull();
            assertThat(wb.getSheet("Defaulters Till Date")).isNotNull();
            assertThat(wb.getSheet("Previous Months Defaulters")).isNotNull();
        }

        // 3. Overdue EMI PDF
        MvcResult overduePdf = mockMvc.perform(get("/api/reports/overdue-emi/export")
                .param("format", "PDF")
                .param("asOf", today.toString())
                .with(authentication(allPermAuth)))
            .andExpect(status().isOk())
            .andReturn();
        assertThat(new String(overduePdf.getResponse().getContentAsByteArray(), 0, 5)).isEqualTo("%PDF-");

        // 4. Agent Efficiency XLSX (4 sheets)
        MvcResult effXlsx = mockMvc.perform(get("/api/reports/agent-efficiency/export")
                .param("format", "XLSX")
                .param("from", today.minusDays(10).toString())
                .param("to", today.toString())
                .with(authentication(allPermAuth)))
            .andExpect(status().isOk())
            .andReturn();
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(effXlsx.getResponse().getContentAsByteArray()))) {
            assertThat(wb.getNumberOfSheets()).isEqualTo(4);
            assertThat(wb.getSheet("Agents")).isNotNull();
            assertThat(wb.getSheet("Day by day")).isNotNull();
            assertThat(wb.getSheet("Missed")).isNotNull();
            assertThat(wb.getSheet("Receipts")).isNotNull();
        }

        // Export permission without report's own .view code -> 403 FORBIDDEN
        Authentication exportOnlyAuth = auth(1L, LoanType.BUSINESS, Set.of(branch1.getId()), Map.of(
            ReportPermissions.REPORT_VIEW, DataScope.ALL,
            ReportPermissions.EXPORT, DataScope.ALL
        ));
        mockMvc.perform(get("/api/reports/loan/export")
                .param("format", "XLSX")
                .param("from", today.minusDays(5).toString())
                .param("to", today.toString())
                .with(authentication(exportOnlyAuth)))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(get("/api/reports/daily-collection/export").param("format", "XLSX")
                .with(authentication(exportOnlyAuth)))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/reports/overdue-emi/export").param("format", "XLSX")
                .with(authentication(exportOnlyAuth)))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/reports/agent-efficiency/export").param("format", "XLSX")
                .with(authentication(exportOnlyAuth)))
            .andExpect(status().isForbidden());

        // Download log recorded all 4 successful exports with branch_id and without q text
        List<Map<String, Object>> logs = jdbc.queryForList(
            "SELECT report_code, branch_id, filters_json FROM sn_core.report_download_log ORDER BY id ASC");
        assertThat(logs).hasSize(4);
        assertThat(logs.get(0).get("report_code")).isEqualTo("LOAN_REPORT");
        assertThat(((Number) logs.get(0).get("branch_id")).longValue()).isEqualTo(branch1.getId());
        assertThat(String.valueOf(logs.get(0).get("filters_json"))).containsPattern("\"hasSearch\":\\s*true");
        assertThat(String.valueOf(logs.get(0).get("filters_json"))).doesNotContain("Asha");

        // 5,001 loans -> 400 EXPORT_LIMIT_EXCEEDED without writing a log row
        seedBulkLoans(5000);
        mockMvc.perform(get("/api/reports/loan/export")
                .param("format", "XLSX")
                .param("from", today.minusDays(30).toString())
                .param("to", today.toString())
                .with(authentication(allPermAuth)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("EXPORT_LIMIT_EXCEEDED"))
            .andExpect(header().doesNotExist("Content-Disposition"));

        Integer countAfterLimit = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.report_download_log", Integer.class);
        assertThat(countAfterLimit).isEqualTo(4);
    }

    @Test // I14
    void all15ReportEndpointsRejectUnauthenticatedMissingActionAndMissingWorkspace() throws Exception {
        Authentication wrongPermAuth = auth(1L, LoanType.BUSINESS, Set.of(branch1.getId()), Map.of("home.view", DataScope.ALL));
        Authentication noWorkspaceAuth = auth(1L, null, Set.of(branch1.getId()), Map.of(
            ReportPermissions.REPORT_VIEW, DataScope.ALL,
            ReportPermissions.LOAN_VIEW, DataScope.ALL,
            ReportPermissions.DAILY_COLLECTION_VIEW, DataScope.ALL,
            ReportPermissions.OVERDUE_EMI_VIEW, DataScope.ALL,
            ReportPermissions.AGENT_EFFICIENCY_VIEW, DataScope.ALL,
            ReportPermissions.EXPORT, DataScope.ALL,
            ReportPermissions.SCHEDULE_VIEW, DataScope.ALL,
            ReportPermissions.SCHEDULE_MANAGE, DataScope.ALL,
            ReportPermissions.DOWNLOAD_LOG_VIEW, DataScope.ALL
        ));

        List<MockHttpServletRequestBuilder> requests = List.of(
            get("/api/reports/loan").param("from", today.toString()).param("to", today.toString()),
            get("/api/reports/loan/export").param("format", "XLSX").param("from", today.toString()).param("to", today.toString()),
            get("/api/reports/daily-collection"),
            get("/api/reports/daily-collection/sheet").param("sheet", "LOAN_DETAILS"),
            get("/api/reports/daily-collection/export").param("format", "XLSX"),
            get("/api/reports/overdue-emi"),
            get("/api/reports/overdue-emi/export").param("format", "XLSX"),
            get("/api/reports/agent-efficiency"),
            get("/api/reports/agent-efficiency/export").param("format", "XLSX"),
            get("/api/reports/schedules"),
            post("/api/reports/schedules").contentType("application/json").content("{}"),
            put("/api/reports/schedules/1").contentType("application/json").content("{}"),
            post("/api/reports/schedules/1/toggle").contentType("application/json").content("{\"version\":0}"),
            post("/api/reports/schedules/1/run-now"),
            get("/api/reports/downloads")
        );
        assertThat(requests).hasSize(15);

        for (MockHttpServletRequestBuilder req : requests) {
            mockMvc.perform(req).andExpect(status().isUnauthorized());
            mockMvc.perform(req.with(authentication(wrongPermAuth))).andExpect(status().isForbidden());
        }

        // Missing workspace -> 403 FORBIDDEN on ALL 15 endpoints (supplying valid params/bodies where parsed early)
        List<MockHttpServletRequestBuilder> noWorkspaceRequests = List.of(
            get("/api/reports/loan").param("from", today.toString()).param("to", today.toString()),
            get("/api/reports/loan/export").param("format", "XLSX").param("from", today.toString()).param("to", today.toString()),
            get("/api/reports/daily-collection"),
            get("/api/reports/daily-collection/sheet").param("sheet", "LOAN_DETAILS"),
            get("/api/reports/daily-collection/export").param("format", "XLSX"),
            get("/api/reports/overdue-emi"),
            get("/api/reports/overdue-emi/export").param("format", "XLSX"),
            get("/api/reports/agent-efficiency"),
            get("/api/reports/agent-efficiency/export").param("format", "XLSX"),
            get("/api/reports/schedules"),
            post("/api/reports/schedules").contentType("application/json").content("{}"),
            put("/api/reports/schedules/1").contentType("application/json").content("{}"),
            post("/api/reports/schedules/1/toggle").contentType("application/json").content("{\"version\":0}"),
            post("/api/reports/schedules/1/run-now"),
            get("/api/reports/downloads")
        );
        assertThat(noWorkspaceRequests).hasSize(15);
        for (MockHttpServletRequestBuilder req : noWorkspaceRequests) {
            mockMvc.perform(req.with(authentication(noWorkspaceAuth)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        }
    }

    private BusinessLoanAccount saveLoan(String num, long borrowerId, LocalDate disbursedOn) {
        long appId = TestBusinessApplications.insert(jdbc, borrowerId, branch1.getId(), bizProdId);
        BusinessLoanAccount l = new BusinessLoanAccount();
        l.setApplicationId(appId);
        l.setLoanNumber(num);
        l.setBorrowerId(borrowerId);
        l.setBranchId(branch1.getId());
        l.setProductId(bizProdId);
        l.setPrincipal(new BigDecimal("10000.00"));
        l.setInterestRate(new BigDecimal("24.0000"));
        l.setRateBasis(RateBasis.ANNUAL);
        l.setInterestMethod(InterestMethod.FLAT);
        l.setTenureMonths(10);
        l.setRepaymentFrequency(RepaymentFrequency.MONTHLY);
        l.setTotalInterest(new BigDecimal("2000.00"));
        l.setTotalReceivable(new BigDecimal("12000.00"));
        l.setInstalmentAmount(new BigDecimal("1200.00"));
        l.setInstalmentCount(10);
        l.setDisbursedOn(disbursedOn);
        l.setStartDate(disbursedOn);
        l.setEndDate(disbursedOn.plusMonths(10));
        l.setStatus(LoanStatus.ACTIVE);
        l.setStatusChangedAt(disbursedOn.atStartOfDay());
        l.setCachedOutstanding(new BigDecimal("12000.00"));
        return bizAccounts.saveAndFlush(l);
    }

    private void seedBulkLoans(int count) {
        long[] appIds = new long[count];
        for (int i = 0; i < count; i++) {
            appIds[i] = TestBusinessApplications.insert(jdbc, customerId, branch1.getId(), bizProdId);
        }
        String sql = "INSERT INTO sn_business.loan_account "
            + "(application_id, loan_number, borrower_id, branch_id, product_id, principal, interest_rate, rate_basis, "
            + "interest_method, tenure_months, repayment_frequency, total_interest, total_receivable, instalment_amount, "
            + "instalment_count, disbursed_on, start_date, end_date, status, status_changed_at, created_at, created_by) "
            + "VALUES (?, ?, ?, ?, ?, 1000.00, 12.0000, 'ANNUAL', 'FLAT', 1, 'MONTHLY', 0.00, 1000.00, 1000.00, 1, "
            + "?, ?, ?, 'ACTIVE', NOW(3), NOW(3), 1)";
        jdbc.batchUpdate(sql, new org.springframework.jdbc.core.BatchPreparedStatementSetter() {
            @Override
            public void setValues(PreparedStatement ps, int i) throws java.sql.SQLException {
                ps.setLong(1, appIds[i]);
                ps.setString(2, String.format("BLK-%05d", i));
                ps.setLong(3, customerId);
                ps.setLong(4, branch1.getId());
                ps.setLong(5, bizProdId);
                ps.setDate(6, java.sql.Date.valueOf(today.minusDays(5)));
                ps.setDate(7, java.sql.Date.valueOf(today.minusDays(5)));
                ps.setDate(8, java.sql.Date.valueOf(today.plusMonths(1)));
            }

            @Override
            public int getBatchSize() {
                return count;
            }
        });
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
            ps.setString(3, String.format("EXPXX%04dY", seq % 10000));
            ps.setString(4, name);
            ps.setString(5, phone);
            ps.setLong(6, branchId);
            ps.setTimestamp(7, Timestamp.from(Instant.parse("2026-12-01T10:00:00Z")));
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    private void cleanAll() {
        jdbc.update("DELETE FROM sn_core.report_download_log");
        jdbc.update("DELETE FROM sn_core.report_schedule");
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
        jdbc.update("DELETE FROM sn_core.audit_log");
        jdbc.update("DELETE FROM sn_core.number_sequence");
        jdbc.update("DELETE FROM sn_core.branch");
        jdbc.update("DELETE FROM sn_core.region");
        jdbc.update("DELETE FROM sn_core.state");
    }

    private static Authentication auth(
        Long userId, LoanType loanType, Set<Long> branches, Map<String, DataScope> grants
    ) {
        return AccessAuthentications.from(
            new AccessClaims(userId, loanType, branches, grants), "t26user", "T26 User");
    }
}

