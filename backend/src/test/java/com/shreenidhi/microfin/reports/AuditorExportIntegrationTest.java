package com.shreenidhi.microfin.reports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shreenidhi.microfin.TestcontainersConfiguration;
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
import com.shreenidhi.microfin.reports.query.ReportJdbc;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.apache.poi.ss.usermodel.Row;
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
import org.testcontainers.mysql.MySQLContainer;

/** Integration tests for T-56 auditor export endpoints, XLSX/PDF outputs, workspace isolation, and download log. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class AuditorExportIntegrationTest {

    @Autowired MockMvc mockMvc;
    @Autowired MySQLContainer mysqlContainer;
    @Autowired Clock clock;
    @Autowired ReportJdbc reportJdbc;

    @Autowired StateRepository stateRepository;
    @Autowired RegionRepository regionRepository;
    @Autowired BranchRepository branchRepository;
    @Autowired LoanProductRepository loanProductRepository;
    @Autowired BusinessLoanAccountRepository bizAccounts;
    @Autowired BusinessLoanInstallmentRepository bizInstallments;

    private JdbcTemplate jdbc;
    private LocalDate today;
    private Branch branch1;
    private Long bizLoanId;
    private Long bizProdId;
    private Long accCashId;
    private Long accBankId;
    private Long accBranchCashId;
    private Long accLoanRecId;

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

        accCashId = accountId("1010");
        accBankId = accountId("1020");
        accBranchCashId = accountId("1030");
        accLoanRecId = accountId("1100");

        Long customerId = insertCustomer("C-AUD-1", "Ravi Kumar", "9845002211", branch1.getId(), 1);
        BusinessLoanAccount loan = saveLoan("B001/26/101", customerId, today.minusDays(10));
        bizLoanId = loan.getId();

        BusinessLoanInstallment inst = new BusinessLoanInstallment();
        inst.setLoanId(bizLoanId);
        inst.setSeqNo(1);
        inst.setDueDate(today.minusDays(2));
        inst.setPrincipalDue(new BigDecimal("900.00"));
        inst.setInterestDue(new BigDecimal("100.00"));
        inst.setAmountDue(new BigDecimal("1000.00"));
        inst.setPaidAmount(BigDecimal.ZERO.setScale(2));
        inst.setStatus(InstallmentStatus.OVERDUE);
        inst = bizInstallments.saveAndFlush(inst);

        // Receipt + mirror reversal
        long rcptId = insertReceipt(bizLoanId, "RCP-101", today.minusDays(2), new BigDecimal("500.00"), null);
        insertAllocation(rcptId, inst.getId(), "PRINCIPAL", new BigDecimal("500.00"));
        long revRcptId = insertReceipt(bizLoanId, "RCP-101-REV", today.minusDays(1), new BigDecimal("-500.00"), rcptId);
        insertAllocation(revRcptId, inst.getId(), "PRINCIPAL", new BigDecimal("-500.00"));

        // Charge
        insertCharge(bizLoanId, today.minusDays(1), "PENALTY", new BigDecimal("50.00"), "Late fee");

        // Balanced journal entries: DISBURSEMENT, RECEIPT, HANDOVER (loan_id NULL)
        long e1 = insertJournalEntry("sn_business", today.minusDays(10), "DISBURSEMENT", bizLoanId, "loan_account", bizLoanId);
        insertJournalLine("sn_business", e1, 1, accLoanRecId, "DEBIT", new BigDecimal("10000.00"), null);
        insertJournalLine("sn_business", e1, 2, accBankId, "CREDIT", new BigDecimal("10000.00"), null);

        long e2 = insertJournalEntry("sn_business", today.minusDays(2), "RECEIPT", bizLoanId, "loan_receipt", rcptId);
        insertJournalLine("sn_business", e2, 1, accCashId, "DEBIT", new BigDecimal("500.00"), 1L);
        insertJournalLine("sn_business", e2, 2, accLoanRecId, "CREDIT", new BigDecimal("500.00"), null);

        long e3 = insertJournalEntry("sn_business", today.minusDays(1), "HANDOVER", null, "cash_handover", 99L);
        insertJournalLine("sn_business", e3, 1, accBranchCashId, "DEBIT", new BigDecimal("500.00"), null);
        insertJournalLine("sn_business", e3, 2, accCashId, "CREDIT", new BigDecimal("500.00"), 1L);
    }

    @AfterEach
    void tearDown() {
        JobActor.clear();
        cleanAll();
    }

    @Test // I1 & I2
    void enforcesAuthAndAuditorPermissionOnAllEndpoints() throws Exception {
        String from = today.minusDays(30).toString();
        String to = today.toString();

        // I1: Unauthenticated -> 401
        mockMvc.perform(get("/api/reports/auditor/summary").param("from", from).param("to", to))
            .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/reports/auditor/journal/export").param("format", "XLSX").param("from", from).param("to", to))
            .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/reports/auditor/trial-balance/export").param("format", "XLSX").param("asOf", to))
            .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/reports/auditor/loan-statements/export").param("format", "XLSX").param("from", from).param("to", to))
            .andExpect(status().isUnauthorized());

        // I2: Authenticated with only report.view -> 403
        Authentication reportViewOnly = auth(2L, LoanType.BUSINESS, Set.of(branch1.getId()), Map.of(
            ReportPermissions.REPORT_VIEW, DataScope.ALL
        ));
        mockMvc.perform(get("/api/reports/auditor/summary").param("from", from).param("to", to)
                .with(authentication(reportViewOnly)))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/reports/auditor/journal/export").param("format", "XLSX").param("from", from).param("to", to)
                .with(authentication(reportViewOnly)))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/reports/auditor/trial-balance/export").param("format", "XLSX").param("asOf", to)
                .with(authentication(reportViewOnly)))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/reports/auditor/loan-statements/export").param("format", "XLSX").param("from", from).param("to", to)
                .with(authentication(reportViewOnly)))
            .andExpect(status().isForbidden());
    }

    @Test // I3
    void summaryReturnsExactCountsAndBalancedFlag() throws Exception {
        Authentication admin = adminAuth(LoanType.BUSINESS);
        mockMvc.perform(get("/api/reports/auditor/summary")
                .param("from", today.minusDays(30).toString())
                .param("to", today.toString())
                .with(authentication(admin)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.journalLineCount").value(6))
            .andExpect(jsonPath("$.trialBalanceBalanced").value(true))
            .andExpect(jsonPath("$.trialBalanceDifference").value(0))
            .andExpect(jsonPath("$.loanCount").value(1))
            .andExpect(jsonPath("$.receiptCount").value(2))
            .andExpect(jsonPath("$.chargeCount").value(1));

        Integer logCount = jdbc.queryForObject("SELECT COUNT(*) FROM sn_core.report_download_log", Integer.class);
        assertThat(logCount).isZero();
    }

    @Test // I4, I5, I6
    void exportsJournalAsXlsxPdfAndFilteredByEntryType() throws Exception {
        Authentication admin = adminAuth(LoanType.BUSINESS);
        String from = today.minusDays(30).toString();
        String to = today.toString();

        // I4: XLSX unfiltered
        MvcResult xlsx = mockMvc.perform(get("/api/reports/auditor/journal/export")
                .param("format", "XLSX")
                .param("from", from)
                .param("to", to)
                .with(authentication(admin)))
            .andExpect(status().isOk())
            .andExpect(header().string("Cache-Control", "no-store"))
            .andReturn();

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx.getResponse().getContentAsByteArray()))) {
            Sheet sheet = wb.getSheet("Journal");
            assertThat(sheet).isNotNull();
            assertThat(sheet.getRow(0).getCell(0).getStringCellValue()).isEqualTo("Shreenidhi Finance");
            boolean foundHandoverDash = false;
            for (Row row : sheet) {
                if (row.getRowNum() >= 5 && row.getCell(2) != null && "HANDOVER".equals(row.getCell(2).getStringCellValue())) {
                    assertThat(row.getCell(3).getStringCellValue()).isEqualTo("—");
                    foundHandoverDash = true;
                }
            }
            assertThat(foundHandoverDash).isTrue();
            Row footer = sheet.getRow(sheet.getLastRowNum());
            assertThat(footer.getCell(2).getStringCellValue()).isEqualTo("Totals");
            BigDecimal debitTotal = BigDecimal.valueOf(footer.getCell(10).getNumericCellValue());
            BigDecimal creditTotal = BigDecimal.valueOf(footer.getCell(11).getNumericCellValue());
            assertThat(debitTotal).isEqualByComparingTo("11000.00");
            assertThat(creditTotal).isEqualByComparingTo("11000.00");
            assertThat(debitTotal).isEqualByComparingTo(creditTotal);
        }

        // I5: PDF
        MvcResult pdf = mockMvc.perform(get("/api/reports/auditor/journal/export")
                .param("format", "PDF")
                .param("from", from)
                .param("to", to)
                .with(authentication(admin)))
            .andExpect(status().isOk())
            .andReturn();
        assertThat(new String(pdf.getResponse().getContentAsByteArray(), 0, 5)).isEqualTo("%PDF-");

        // I6: Filtered by entryType=RECEIPT (only 2 lines)
        MvcResult filtered = mockMvc.perform(get("/api/reports/auditor/journal/export")
                .param("format", "XLSX")
                .param("from", from)
                .param("to", to)
                .param("entryType", "RECEIPT")
                .with(authentication(admin)))
            .andExpect(status().isOk())
            .andReturn();
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(filtered.getResponse().getContentAsByteArray()))) {
            Sheet sheet = wb.getSheet("Journal");
            int receiptRows = 0;
            for (Row row : sheet) {
                if (row.getRowNum() >= 5 && row.getRowNum() < sheet.getLastRowNum()
                    && row.getCell(2) != null && !row.getCell(2).getStringCellValue().isBlank()) {
                    assertThat(row.getCell(2).getStringCellValue()).isEqualTo("RECEIPT");
                    receiptRows++;
                }
            }
            assertThat(receiptRows).isEqualTo(2);
        }

        List<String> logged = jdbc.queryForList(
            "SELECT CONCAT(report_code, ':', format, ':', row_count) FROM sn_core.report_download_log ORDER BY id ASC",
            String.class);
        assertThat(logged).containsExactly(
            "AUDITOR_JOURNAL:XLSX:6",
            "AUDITOR_JOURNAL:PDF:6",
            "AUDITOR_JOURNAL:XLSX:2");
    }

    @Test // I7 & I9
    void exportsTrialBalanceAndIsolatesGroupWorkspace() throws Exception {
        Authentication bizAdmin = adminAuth(LoanType.BUSINESS);
        MvcResult bizXlsx = mockMvc.perform(get("/api/reports/auditor/trial-balance/export")
                .param("format", "XLSX")
                .param("asOf", today.toString())
                .with(authentication(bizAdmin)))
            .andExpect(status().isOk())
            .andReturn();

        List<String> expectedCodes = jdbc.queryForList(
            "SELECT code FROM sn_core.ledger_account ORDER BY code ASC", String.class);
        int totalAccounts = expectedCodes.size();
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bizXlsx.getResponse().getContentAsByteArray()))) {
            Sheet sheet = wb.getSheet("Trial Balance");
            assertThat(sheet).isNotNull();
            // 4 letterhead rows + 1 header + totalAccounts + 1 footer
            assertThat(sheet.getLastRowNum() + 1).isEqualTo(totalAccounts + 6);
            List<String> actualCodes = new ArrayList<>();
            for (int r = 5; r < 5 + totalAccounts; r++) {
                actualCodes.add(sheet.getRow(r).getCell(0).getStringCellValue());
            }
            assertThat(actualCodes).containsExactlyElementsOf(expectedCodes);
            Row footer = sheet.getRow(5 + totalAccounts);
            assertThat(footer.getCell(0).getStringCellValue()).isEqualTo("Totals");
            BigDecimal totalDebit = BigDecimal.valueOf(footer.getCell(3).getNumericCellValue());
            BigDecimal totalCredit = BigDecimal.valueOf(footer.getCell(4).getNumericCellValue());
            BigDecimal diff = BigDecimal.valueOf(footer.getCell(5).getNumericCellValue());
            assertThat(totalDebit).isEqualByComparingTo("11000.00");
            assertThat(totalCredit).isEqualByComparingTo("11000.00");
            assertThat(totalDebit).isEqualByComparingTo(totalCredit);
            assertThat(diff).isEqualByComparingTo("0.00");
        }

        // I9: GROUP workspace trial balance export has no sn_business entries -> all debits/credits/balances 0.00
        Authentication grpAdmin = adminAuth(LoanType.GROUP);
        MvcResult grpXlsx = mockMvc.perform(get("/api/reports/auditor/trial-balance/export")
                .param("format", "XLSX")
                .param("asOf", today.toString())
                .with(authentication(grpAdmin)))
            .andExpect(status().isOk())
            .andReturn();
        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(grpXlsx.getResponse().getContentAsByteArray()))) {
            Sheet sheet = wb.getSheet("Trial Balance");
            assertThat(sheet).isNotNull();
            assertThat(sheet.getLastRowNum() + 1).isEqualTo(totalAccounts + 6);
            for (int r = 5; r < 5 + totalAccounts; r++) {
                Row row = sheet.getRow(r);
                assertThat(BigDecimal.valueOf(row.getCell(3).getNumericCellValue())).isEqualByComparingTo("0.00");
                assertThat(BigDecimal.valueOf(row.getCell(4).getNumericCellValue())).isEqualByComparingTo("0.00");
                assertThat(BigDecimal.valueOf(row.getCell(5).getNumericCellValue())).isEqualByComparingTo("0.00");
            }
            Row footer = sheet.getRow(5 + totalAccounts);
            assertThat(BigDecimal.valueOf(footer.getCell(3).getNumericCellValue())).isEqualByComparingTo("0.00");
            assertThat(BigDecimal.valueOf(footer.getCell(4).getNumericCellValue())).isEqualByComparingTo("0.00");
        }

        List<String> logged = jdbc.queryForList(
            "SELECT CONCAT(report_code, ':', format, ':', row_count, ':', loan_type) FROM sn_core.report_download_log ORDER BY id ASC",
            String.class);
        assertThat(logged).containsExactly(
            "AUDITOR_TRIAL_BALANCE:XLSX:" + totalAccounts + ":BUSINESS",
            "AUDITOR_TRIAL_BALANCE:XLSX:" + totalAccounts + ":GROUP");
    }

    @Test // I10
    void rejectsJournalPdfWhenRowCountExceedsCap() throws Exception {
        // Seed 5,001 lines under one entry (setUp already has 6 lines, total 5,007 > 5,000)
        long bulkEntryId = insertJournalEntry("sn_business", today, "DISBURSEMENT", bizLoanId, "bulk_test", 999L);
        List<Object[]> batchArgs = new ArrayList<>(5_001);
        for (int i = 1; i <= 5_001; i++) {
            batchArgs.add(new Object[]{bulkEntryId, i, accCashId, "DEBIT", new BigDecimal("1.00")});
        }
        jdbc.batchUpdate(
            "INSERT INTO sn_business.journal_line "
                + "(entry_id, line_no, account_id, direction, amount, agent_user_id, created_at, created_by) "
                + "VALUES (?, ?, ?, ?, ?, NULL, NOW(3), 1)",
            batchArgs);

        Authentication admin = adminAuth(LoanType.BUSINESS);
        mockMvc.perform(get("/api/reports/auditor/journal/export")
                .param("format", "PDF")
                .param("from", today.minusDays(30).toString())
                .param("to", today.toString())
                .with(authentication(admin)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("EXPORT_LIMIT_EXCEEDED"));

        Integer logCount = jdbc.queryForObject("SELECT COUNT(*) FROM sn_core.report_download_log", Integer.class);
        assertThat(logCount).isZero();
    }

    @Test // I11
    void reportJdbcRunsInReadOnlyRepeatableReadSnapshot() {
        Map<String, Object> txState = reportJdbc.inSnapshot(() -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            assertThat(TransactionSynchronizationManager.isCurrentTransactionReadOnly()).isTrue();
            return reportJdbc.queryForObject(
                "SELECT @@transaction_isolation AS iso, @@transaction_read_only AS ro",
                Map.of(),
                (rs, n) -> Map.of("iso", rs.getString("iso"), "ro", rs.getInt("ro")));
        });
        assertThat(txState.get("iso")).isEqualTo("REPEATABLE-READ");
        assertThat(txState.get("ro")).isEqualTo(1);
    }

    @Test // I8
    void exportsLoanStatementsThreeSheetPackWithNegativeReversal() throws Exception {
        Authentication admin = adminAuth(LoanType.BUSINESS);
        MvcResult xlsx = mockMvc.perform(get("/api/reports/auditor/loan-statements/export")
                .param("format", "XLSX")
                .param("from", today.minusDays(30).toString())
                .param("to", today.toString())
                .with(authentication(admin)))
            .andExpect(status().isOk())
            .andReturn();

        try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx.getResponse().getContentAsByteArray()))) {
            assertThat(wb.getNumberOfSheets()).isEqualTo(3);
            assertThat(wb.getSheet("Loan Summary")).isNotNull();
            Sheet receipts = wb.getSheet("Receipts");
            assertThat(receipts).isNotNull();
            boolean foundNegative = false;
            for (Row row : receipts) {
                if (row.getRowNum() >= 5 && row.getCell(5) != null && row.getCell(5).getNumericCellValue() < 0) {
                    foundNegative = true;
                }
            }
            assertThat(foundNegative).isTrue();
            assertThat(wb.getSheet("Charges")).isNotNull();
        }

        Map<String, Object> logRow = jdbc.queryForMap(
            "SELECT report_code, format, row_count, branch_id FROM sn_core.report_download_log LIMIT 1");
        assertThat(logRow.get("report_code")).isEqualTo("AUDITOR_LOAN_STATEMENTS");
        assertThat(logRow.get("format")).isEqualTo("XLSX");
        assertThat(((Number) logRow.get("row_count")).intValue()).isEqualTo(4); // 1 loan + 2 receipts + 1 charge
        assertThat(logRow.get("branch_id")).isNull();
    }

    private Long accountId(String code) {
        return jdbc.queryForObject("SELECT id FROM sn_core.ledger_account WHERE code = ?", Long.class, code);
    }

    private BusinessLoanAccount saveLoan(String loanNumber, Long customerId, LocalDate disbursedOn) {
        long appId = TestBusinessApplications.insert(jdbc, customerId, branch1.getId(), bizProdId);
        BusinessLoanAccount loan = new BusinessLoanAccount();
        loan.setApplicationId(appId);
        loan.setLoanNumber(loanNumber);
        loan.setProductId(bizProdId);
        loan.setBorrowerId(customerId);
        loan.setBranchId(branch1.getId());
        loan.setPrincipal(new BigDecimal("10000.00"));
        loan.setInterestRate(new BigDecimal("24.0000"));
        loan.setRateBasis(RateBasis.ANNUAL);
        loan.setInterestMethod(InterestMethod.FLAT);
        loan.setTenureMonths(10);
        loan.setRepaymentFrequency(RepaymentFrequency.MONTHLY);
        loan.setTotalInterest(new BigDecimal("2000.00"));
        loan.setTotalReceivable(new BigDecimal("12000.00"));
        loan.setInstalmentAmount(new BigDecimal("1200.00"));
        loan.setInstalmentCount(10);
        loan.setDisbursedOn(disbursedOn);
        loan.setStartDate(disbursedOn);
        loan.setEndDate(disbursedOn.plusMonths(10));
        loan.setStatus(LoanStatus.ACTIVE);
        loan.setStatusChangedAt(disbursedOn.atStartOfDay());
        loan.setCachedOutstanding(new BigDecimal("12000.00"));
        return bizAccounts.saveAndFlush(loan);
    }

    private long insertReceipt(Long loanId, String rcptNo, LocalDate date, BigDecimal amount, Long reversesId) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                "INSERT INTO sn_business.loan_receipt "
                    + "(loan_id, receipt_number, receipt_date, amount, mode, status, emi_only, collected_by, "
                    + "recorded_by, recorded_at, request_id, reverses_receipt_id, "
                    + "outstanding_after, instalment_due_after, charges_due_after, created_at, created_by) "
                    + "VALUES (?, ?, ?, ?, 'CASH', 'POSTED', 0, 1, 1, NOW(3), ?, ?, 1000.00, 1000.00, 0.00, ?, 1)",
                Statement.RETURN_GENERATED_KEYS);
            ps.setLong(1, loanId);
            ps.setString(2, rcptNo);
            ps.setObject(3, date);
            ps.setBigDecimal(4, amount);
            ps.setString(5, "req-" + rcptNo);
            if (reversesId == null) {
                ps.setNull(6, java.sql.Types.BIGINT);
            } else {
                ps.setLong(6, reversesId);
            }
            ps.setTimestamp(7, Timestamp.from(Instant.parse("2026-12-01T10:00:00Z")));
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    private void insertAllocation(Long receiptId, Long installmentId, String kind, BigDecimal amount) {
        jdbc.update(
            "INSERT INTO sn_business.loan_allocation (receipt_id, installment_id, charge_id, kind, amount, created_at, created_by) "
                + "VALUES (?, ?, NULL, ?, ?, NOW(3), 1)",
            receiptId, installmentId, kind, amount);
    }

    private void insertCharge(Long loanId, LocalDate chargedOn, String type, BigDecimal amount, String reason) {
        jdbc.update(
            "INSERT INTO sn_business.loan_charge (loan_id, charge_type, amount, charged_on, reason, approved_by, created_at, created_by) "
                + "VALUES (?, ?, ?, ?, ?, 1, NOW(3), 1)",
            loanId, type, amount, chargedOn, reason);
    }

    private long insertJournalEntry(
        String schema, LocalDate entryDate, String type, Long loanId, String sourceTable, Long sourceId
    ) {
        KeyHolder kh = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                "INSERT INTO " + schema + ".journal_entry "
                    + "(entry_date, entry_type, loan_id, source_table, source_id, posted_at, created_at, created_by) "
                    + "VALUES (?, ?, ?, ?, ?, NOW(3), NOW(3), 1)",
                Statement.RETURN_GENERATED_KEYS);
            ps.setObject(1, entryDate);
            ps.setString(2, type);
            if (loanId == null) {
                ps.setNull(3, java.sql.Types.BIGINT);
            } else {
                ps.setLong(3, loanId);
            }
            ps.setString(4, sourceTable);
            ps.setLong(5, sourceId);
            return ps;
        }, kh);
        return kh.getKey().longValue();
    }

    private void insertJournalLine(
        String schema, long entryId, int lineNo, long accountId, String dir, BigDecimal amount, Long agentId
    ) {
        jdbc.update(
            "INSERT INTO " + schema + ".journal_line "
                + "(entry_id, line_no, account_id, direction, amount, agent_user_id, created_at, created_by) "
                + "VALUES (?, ?, ?, ?, ?, ?, NOW(3), 1)",
            entryId, lineNo, accountId, dir, amount, agentId);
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
            ps.setString(3, String.format("AUDXX%04dY", seq % 10000));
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

    private Authentication adminAuth(LoanType loanType) {
        return auth(1L, loanType, Set.of(branch1.getId()), Map.of(
            ReportPermissions.REPORT_VIEW, DataScope.ALL,
            ReportPermissions.AUDITOR_EXPORT, DataScope.ALL
        ));
    }

    private static Authentication auth(
        Long userId, LoanType loanType, Set<Long> branches, Map<String, DataScope> grants
    ) {
        return AccessAuthentications.from(
            new AccessClaims(userId, loanType, branches, grants), "t56user", "T56 User");
    }
}
