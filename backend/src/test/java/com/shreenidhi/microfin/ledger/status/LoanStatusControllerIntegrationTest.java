package com.shreenidhi.microfin.ledger.status;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.business.applications.TestBusinessApplications;
import com.shreenidhi.microfin.business.customers.TestCustomers;
import com.shreenidhi.microfin.common.error.ApiException;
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
import com.shreenidhi.microfin.core.masters.domain.Branch;
import com.shreenidhi.microfin.core.masters.domain.BranchRepository;
import com.shreenidhi.microfin.core.masters.domain.Region;
import com.shreenidhi.microfin.core.masters.domain.RegionRepository;
import com.shreenidhi.microfin.core.masters.domain.State;
import com.shreenidhi.microfin.core.masters.domain.StateRepository;
import com.shreenidhi.microfin.core.products.domain.LoanProduct;
import com.shreenidhi.microfin.core.products.domain.LoanProductRepository;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.Direction;
import com.shreenidhi.microfin.ledger.domain.InstallmentStatus;
import com.shreenidhi.microfin.ledger.domain.InterestMethod;
import com.shreenidhi.microfin.ledger.domain.JournalEntryType;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import com.shreenidhi.microfin.ledger.domain.RepaymentFrequency;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanCharge;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanChargeRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallment;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanStatusHistory;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanStatusHistoryRepository;
import com.shreenidhi.microfin.ledger.journal.JournalEntryRequest;
import com.shreenidhi.microfin.ledger.journal.JournalLineRequest;
import com.shreenidhi.microfin.ledger.journal.JournalService;
import com.shreenidhi.microfin.ledger.journal.api.TrialBalance;
import com.shreenidhi.microfin.ledger.journal.api.TrialBalanceRow;
import com.shreenidhi.microfin.ledger.penalty.PenaltyJob;
import com.shreenidhi.microfin.ledger.penalty.PenaltyPermissions;
import com.shreenidhi.microfin.ledger.penalty.PenaltyService;
import com.shreenidhi.microfin.ledger.penalty.api.WaiveRequestDto;
import com.shreenidhi.microfin.ledger.posting.CollectionPermissions;
import com.shreenidhi.microfin.ledger.posting.PostingService;
import com.shreenidhi.microfin.ledger.posting.ReceiptCommand;
import com.shreenidhi.microfin.ledger.status.api.WriteOffRequest;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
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
import java.util.concurrent.TimeUnit;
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
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.mysql.MySQLContainer;

/** Integration tests I13–I22 for {@link LoanStatusController} and {@link WriteOffService}. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, LoanStatusControllerIntegrationTest.MutableClockConfig.class})
@ActiveProfiles("test")
class LoanStatusControllerIntegrationTest {

    static class MutableClock extends Clock {
        private final AtomicReference<Instant> current =
            new AtomicReference<>(Instant.parse("2026-03-10T05:00:00Z"));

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
        MutableClock testStatusControllerClock() {
            return new MutableClock();
        }
    }

    @Autowired MockMvc mockMvc;
    @Autowired MySQLContainer mysqlContainer;
    @Autowired JdbcTemplate jdbc;
    @Autowired JournalService journalService;
    @Autowired PostingService postingService;
    @Autowired PenaltyService penaltyService;
    @Autowired PenaltyJob penaltyJob;
    @Autowired WriteOffService writeOffService;
    @Autowired TransactionTemplate txTemplate;
    @Autowired AuditLogRepository auditLogRepository;
    @Autowired StateRepository stateRepository;
    @Autowired RegionRepository regionRepository;
    @Autowired BranchRepository branchRepository;
    @Autowired LoanProductRepository loanProductRepository;
    @Autowired BusinessLoanAccountRepository businessAccounts;
    @Autowired BusinessLoanInstallmentRepository businessInstallments;
    @Autowired BusinessLoanChargeRepository businessCharges;
    @Autowired BusinessLoanStatusHistoryRepository businessHistory;

    private Branch branch;
    private Long businessProductId;

    @BeforeEach
    void setUp() {
        cleanLedgerAndLogs();
        JobActor.set(SystemUser.ID);
        try {
            branch = ensureBranch();
        } finally {
            JobActor.clear();
        }
        businessProductId = loanProductRepository.findAll().stream()
            .filter(p -> p.getLoanType() == LoanType.BUSINESS && p.isActive())
            .findFirst()
            .orElseThrow()
            .getId();
    }

    @AfterEach
    void tearDown() {
        JobActor.clear();
        cleanLedgerAndLogs();
    }

    @Test // I13, I14, I22
    void statusPanelScopeAndAuthorization() throws Exception {
        BusinessLoanAccount loan = saveLoan("BL-I13-01", LoanStatus.OVERDUE, "500.00");
        LocalDate today = LocalDate.of(2026, 3, 10);
        saveInst(loan.getId(), 1, today.minusDays(5), "400.00", "100.00", "0.00", InstallmentStatus.OVERDUE);
        saveHistory(loan.getId(), LoanStatus.ACTIVE, LoanStatus.OVERDUE,
            LocalDateTime.of(2026, 3, 6, 1, 0), "Oldest");
        saveHistory(loan.getId(), LoanStatus.OVERDUE, LoanStatus.NPA,
            LocalDateTime.of(2026, 3, 7, 1, 0), "Newest");

        Authentication viewAll = auth(1L,
            Map.of(LoanStatusPermissions.LOAN_STATUS_VIEW, DataScope.ALL),
            Set.of(branch.getId()));

        // I13: panel returned, history newest first, canWriteOff false without loan.write_off
        LoanProduct product = loanProductRepository.findById(businessProductId).orElseThrow();
        mockMvc.perform(get("/api/loans/{id}/status", loan.getId()).with(authentication(viewAll)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.loanNumber").value("BL-I13-01"))
            .andExpect(jsonPath("$.dpd").value(5))
            .andExpect(jsonPath("$.overdueAfterDays").value(product.getOverdueAfterDays()))
            .andExpect(jsonPath("$.npaAfterDays").value(product.getNpaAfterDays()))
            .andExpect(jsonPath("$.outstanding").value(500.00))
            .andExpect(jsonPath("$.canWriteOff").value(false))
            .andExpect(jsonPath("$.history[0].reason").value("Newest"))
            .andExpect(jsonPath("$.history[1].reason").value("Oldest"));

        // I14: out of BRANCH scope -> 404
        Authentication otherBranch = auth(1L,
            Map.of(LoanStatusPermissions.LOAN_STATUS_VIEW, DataScope.BRANCH),
            Set.of(branch.getId() + 999L));
        mockMvc.perform(get("/api/loans/{id}/status", loan.getId()).with(authentication(otherBranch)))
            .andExpect(status().isNotFound());

        // I22: 403 without required permission
        Authentication noPerm = auth(1L, Map.of(), Set.of(branch.getId()));
        mockMvc.perform(get("/api/loans/{id}/status", loan.getId()).with(authentication(noPerm)))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/loans/{id}/write-off/preview", loan.getId()).with(authentication(viewAll)))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/loans/{id}/write-off", loan.getId())
                .with(authentication(viewAll))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comment\":\"Borrower absconded\",\"expectedTotal\":500.00}"))
            .andExpect(status().isForbidden());
    }

    @Test // I15, I16, I17, I18, I19, I20
    void writeOffPreviewExecuteValidationAndPostWriteOffBlocks() throws Exception {
        LocalDate today = LocalDate.of(2026, 3, 10);
        BusinessLoanAccount loan = saveLoan("BL-I16-01", LoanStatus.NPA, "1065.00");
        saveInst(loan.getId(), 1, today.minusDays(95), "400.00", "100.00", "40.00", InstallmentStatus.OVERDUE);
        saveInst(loan.getId(), 2, today.minusDays(65), "400.00", "100.00", "0.00", InstallmentStatus.PENDING);
        BusinessLoanCharge penalty = saveCharge(loan.getId(), ChargeType.PENALTY, today.minusDays(10), "50.00");
        BusinessLoanCharge bounce = saveCharge(loan.getId(), ChargeType.BOUNCE, today.minusDays(9), "25.00");
        BusinessLoanCharge fee = saveCharge(loan.getId(), ChargeType.OTHER_FEE, today.minusDays(8), "30.00");

        // Seed matching disbursement & charge journal entries so trial balance nets receivables after write-off
        JobActor.set(SystemUser.ID);
        try {
            txTemplate.executeWithoutResult(status -> {
                journalService.postDisbursement(
                    LoanType.BUSINESS, loan.getId(), new BigDecimal("800.00"), new BigDecimal("200.00"),
                    PaymentMode.BANK_TRANSFER, today.minusDays(100), "disb-" + loan.getId());
                // The 40.00 already paid on instalment 1 (all interest), so the loan receivable nets to 0
                journalService.post(LoanType.BUSINESS, new JournalEntryRequest(
                    JournalEntryType.RECEIPT, today.minusDays(90), loan.getId(), "loan_receipt", loan.getId(),
                    "Receipt", null, null, List.of(
                        new JournalLineRequest(AccountCode.BANK, Direction.DEBIT, new BigDecimal("40.00"), null, "Receipt"),
                        new JournalLineRequest(AccountCode.LOAN_RECEIVABLE, Direction.CREDIT, new BigDecimal("40.00"), null, "Receipt"),
                        new JournalLineRequest(AccountCode.UNEARNED_INTEREST, Direction.DEBIT, new BigDecimal("40.00"), null, "Interest earned"),
                        new JournalLineRequest(AccountCode.INTEREST_INCOME, Direction.CREDIT, new BigDecimal("40.00"), null, "Interest earned")
                    )));
                journalService.post(LoanType.BUSINESS, new JournalEntryRequest(
                    JournalEntryType.CHARGE, today.minusDays(10), loan.getId(), "loan_charge", penalty.getId(),
                    "Penalty", null, null, List.of(
                        new JournalLineRequest(AccountCode.PENALTY_RECEIVABLE, Direction.DEBIT, new BigDecimal("50.00"), null, "Penalty"),
                        new JournalLineRequest(AccountCode.PENALTY_INCOME, Direction.CREDIT, new BigDecimal("50.00"), null, "Penalty")
                    )));
                journalService.post(LoanType.BUSINESS, new JournalEntryRequest(
                    JournalEntryType.CHARGE, today.minusDays(9), loan.getId(), "loan_charge", bounce.getId(),
                    "Bounce", null, null, List.of(
                        new JournalLineRequest(AccountCode.PENALTY_RECEIVABLE, Direction.DEBIT, new BigDecimal("25.00"), null, "Bounce"),
                        new JournalLineRequest(AccountCode.PENALTY_INCOME, Direction.CREDIT, new BigDecimal("25.00"), null, "Bounce")
                    )));
                journalService.post(LoanType.BUSINESS, new JournalEntryRequest(
                    JournalEntryType.CHARGE, today.minusDays(8), loan.getId(), "loan_charge", fee.getId(),
                    "Fee", null, null, List.of(
                        new JournalLineRequest(AccountCode.FEE_RECEIVABLE, Direction.DEBIT, new BigDecimal("30.00"), null, "Fee"),
                        new JournalLineRequest(AccountCode.FEE_INCOME, Direction.CREDIT, new BigDecimal("30.00"), null, "Fee")
                    )));
            });
        } finally {
            JobActor.clear();
        }

        Authentication adminAuth = auth(1L, Map.of(
            LoanStatusPermissions.LOAN_STATUS_VIEW, DataScope.ALL,
            LoanStatusPermissions.LOAN_WRITE_OFF, DataScope.ALL,
            CollectionPermissions.COLLECTION_RECORD, DataScope.ALL,
            PenaltyPermissions.PENALTY_WAIVE, DataScope.ALL
        ), Set.of(branch.getId()));

        // I15: preview returns split and writes nothing
        mockMvc.perform(get("/api/loans/{id}/write-off/preview", loan.getId()).with(authentication(adminAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.principal").value(800.00))
            .andExpect(jsonPath("$.interest").value(160.00))
            .andExpect(jsonPath("$.penalty").value(75.00))
            .andExpect(jsonPath("$.fee").value(30.00))
            .andExpect(jsonPath("$.total").value(1065.00));
        assertNothingWritten(loan.getId());

        // I18: comment 9 chars / blank -> 400 WRITE_OFF_COMMENT_REQUIRED
        for (String comment : List.of("Too short", "   ", "  Too short  ")) {
            mockMvc.perform(post("/api/loans/{id}/write-off", loan.getId())
                    .with(authentication(adminAuth))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"comment\":\"" + comment + "\",\"expectedTotal\":1065.00}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("WRITE_OFF_COMMENT_REQUIRED"));
        }
        // missing expectedTotal -> standard validation 400
        mockMvc.perform(post("/api/loans/{id}/write-off", loan.getId())
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comment\":\"Borrower absconded\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        assertNothingWritten(loan.getId());

        // I17: stale expectedTotal -> 409 WRITE_OFF_AMOUNT_CHANGED
        mockMvc.perform(post("/api/loans/{id}/write-off", loan.getId())
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comment\":\"Borrower absconded\",\"expectedTotal\":999.00}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("WRITE_OFF_AMOUNT_CHANGED"))
            .andExpect(jsonPath("$.currentTotal").value(1065.00));
        assertNothingWritten(loan.getId());

        // I16: valid write-off -> 201
        mockMvc.perform(post("/api/loans/{id}/write-off", loan.getId())
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comment\":\"Borrower absconded after field visit\",\"expectedTotal\":1065.00}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("WRITTEN_OFF"))
            .andExpect(jsonPath("$.total").value(1065.00));

        BusinessLoanAccount after = businessAccounts.findById(loan.getId()).orElseThrow();
        assertThat(after.getStatus()).isEqualTo(LoanStatus.WRITTEN_OFF);
        assertThat(after.getClosedOn()).isEqualTo(today);
        assertThat(after.getCachedOutstanding()).isEqualByComparingTo("0.00");

        List<BusinessLoanCharge> woCharges = businessCharges.findByLoanIdOrderByChargedOnAscIdAsc(loan.getId()).stream()
            .filter(c -> c.getChargeType() == ChargeType.WRITE_OFF)
            .toList();
        assertThat(woCharges).hasSize(1);
        assertThat(woCharges.get(0).getAmount()).isEqualByComparingTo("-1065.00");

        List<BusinessLoanStatusHistory> hist = businessHistory.findByLoanIdOrderByChangedAtDescIdDesc(loan.getId());
        assertThat(hist.get(0).getReason()).isEqualTo("Borrower absconded after field visit");

        Long woChargeId = woCharges.get(0).getId();
        assertThat(woCharges.get(0).getReason()).isEqualTo("Borrower absconded after field visit");
        assertThat(woCharges.get(0).getApprovedBy()).isEqualTo(1L);
        assertThat(woCharges.get(0).getInstallmentId()).isNull();
        assertThat(woCharges.get(0).getPeriodKey()).isNull();
        assertThat(woCharges.get(0).getReversesChargeId()).isNull();

        List<AuditLog> audits = auditLogRepository.findAll();
        assertThat(audits.stream().filter(a -> "loan_account".equals(a.getTableName())
            && loan.getId().equals(a.getRowId()) && a.getAction() == AuditAction.STATUS)).hasSize(1);
        assertThat(audits.stream().filter(a -> "loan_charge".equals(a.getTableName())
            && woChargeId.equals(a.getRowId()) && a.getAction() == AuditAction.POST)).hasSize(1);

        // Rule 16: one WRITE_OFF entry, sourced from the charge, lines exactly as T-08's posting table
        List<Map<String, Object>> entries = jdbc.queryForList(
            "SELECT id, entry_date, source_table, source_id FROM sn_business.journal_entry"
                + " WHERE loan_id = ? AND entry_type = 'WRITE_OFF'", loan.getId());
        assertThat(entries).hasSize(1);
        assertThat(entries.get(0).get("source_table")).isEqualTo("loan_charge");
        assertThat(((Number) entries.get(0).get("source_id")).longValue()).isEqualTo(woChargeId);
        assertThat(entries.get(0).get("entry_date").toString()).isEqualTo(today.toString());
        List<String> lines = jdbc.queryForList(
            "SELECT CONCAT(a.code, ' ', l.direction, ' ', l.amount) FROM sn_business.journal_line l"
                + " JOIN sn_core.ledger_account a ON a.id = l.account_id WHERE l.entry_id = ?",
            String.class, ((Number) entries.get(0).get("id")).longValue());
        assertThat(lines).containsExactlyInAnyOrder(
            AccountCode.WRITE_OFF_EXPENSE.code() + " DEBIT 800.00",
            AccountCode.UNEARNED_INTEREST.code() + " DEBIT 160.00",
            AccountCode.PENALTY_INCOME.code() + " DEBIT 75.00",
            AccountCode.FEE_INCOME.code() + " DEBIT 30.00",
            AccountCode.LOAN_RECEIVABLE.code() + " CREDIT 960.00",
            AccountCode.PENALTY_RECEIVABLE.code() + " CREDIT 75.00",
            AccountCode.FEE_RECEIVABLE.code() + " CREDIT 30.00");

        // Trial balance: every receivable of the loan nets to 0
        TrialBalance tb = journalService.trialBalance(LoanType.BUSINESS, today);
        assertThat(tb.totalDebit()).isEqualByComparingTo(tb.totalCredit());
        assertThat(balanceOf(tb, AccountCode.LOAN_RECEIVABLE)).isEqualByComparingTo("0.00");
        assertThat(balanceOf(tb, AccountCode.PENALTY_RECEIVABLE)).isEqualByComparingTo("0.00");
        assertThat(balanceOf(tb, AccountCode.FEE_RECEIVABLE)).isEqualByComparingTo("0.00");

        // I19: write-off on a CLOSED loan, and again on the WRITTEN_OFF one -> 409 LOAN_NOT_OPEN
        BusinessLoanAccount closedLoan = saveLoan("BL-I19-CLOSED", LoanStatus.CLOSED, "0.00");
        for (Long id : List.of(closedLoan.getId(), loan.getId())) {
            mockMvc.perform(post("/api/loans/{id}/write-off", id)
                    .with(authentication(adminAuth))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"comment\":\"Retry write off\",\"expectedTotal\":1065.00}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("LOAN_NOT_OPEN"));
        }

        // I19: ACTIVE loan with 0 outstanding -> 409 NOTHING_OWED
        BusinessLoanAccount zeroLoan = saveLoan("BL-I19-ZERO", LoanStatus.ACTIVE, "0.00");
        mockMvc.perform(post("/api/loans/{id}/write-off", zeroLoan.getId())
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"comment\":\"Zero balance check\",\"expectedTotal\":0.00}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("NOTHING_OWED"));

        // I20: after write-off, receipt and waive return LOAN_NOT_OPEN
        CurrentUser adminUser = new CurrentUser(1L, "admin", "Admin", LoanType.BUSINESS,
            Set.of(branch.getId()), Map.of(
                CollectionPermissions.COLLECTION_RECORD, DataScope.ALL,
                PenaltyPermissions.PENALTY_WAIVE, DataScope.ALL));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> postingService.postReceipt(
            new ReceiptCommand(loan.getId(), "req-i20-" + UUID.randomUUID(),
                new BigDecimal("10.00"), "CASH", null, false, today, null, 1L, null, null),
            adminUser))
            .isInstanceOf(com.shreenidhi.microfin.common.error.ApiException.class)
            .extracting("code").isEqualTo("LOAN_NOT_OPEN");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> penaltyService.waive(
            LoanType.BUSINESS, loan.getId(), penalty.getId(),
            new WaiveRequestDto("Waive after write-off"), adminUser))
            .isInstanceOf(com.shreenidhi.microfin.common.error.ApiException.class)
            .extracting("code").isEqualTo("LOAN_NOT_OPEN");
        long chargesBefore = businessCharges.findByLoanIdOrderByChargedOnAscIdAsc(loan.getId()).size();
        penaltyJob.run();
        assertThat(businessCharges.findByLoanIdOrderByChargedOnAscIdAsc(loan.getId())).hasSize((int) chargesBefore);
    }

    /** I15 / I17 / I18: a refused or read-only call leaves no charge, journal entry or history row behind. */
    private void assertNothingWritten(Long loanId) {
        assertThat(businessAccounts.findById(loanId).orElseThrow().getStatus()).isEqualTo(LoanStatus.NPA);
        assertThat(businessCharges.findByLoanIdOrderByChargedOnAscIdAsc(loanId))
            .noneMatch(c -> c.getChargeType() == ChargeType.WRITE_OFF);
        assertThat(jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_business.journal_entry WHERE loan_id = ? AND entry_type = 'WRITE_OFF'",
            Integer.class, loanId)).isZero();
        assertThat(businessHistory.findByLoanIdOrderByChangedAtDescIdDesc(loanId)).isEmpty();
    }

    @Test // I21
    void concurrentWriteOffAndReceiptOnSameLoanExactlyOneSucceeds() throws Exception {
        LocalDate today = LocalDate.of(2026, 3, 10);
        BusinessLoanAccount loan = saveLoan("BL-I21-01", LoanStatus.OVERDUE, "200.00");
        saveInst(loan.getId(), 1, today.minusDays(5), "200.00", "0.00", "0.00", InstallmentStatus.OVERDUE);

        CurrentUser actor = new CurrentUser(1L, "admin", "Admin", LoanType.BUSINESS,
            Set.of(branch.getId()), Map.of(
                LoanStatusPermissions.LOAN_WRITE_OFF, DataScope.ALL,
                CollectionPermissions.COLLECTION_RECORD, DataScope.ALL));

        CountDownLatch start = new CountDownLatch(1);
        List<String> loserCodes = new java.util.concurrent.CopyOnWriteArrayList<>();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Boolean> doWriteOff = () -> {
                start.await(5, TimeUnit.SECONDS);
                JobActor.set(actor.userId());
                try {
                    writeOffService.writeOff(LoanType.BUSINESS, loan.getId(),
                        new WriteOffRequest("Concurrent write-off test", new BigDecimal("200.00")), actor);
                    return true;
                } catch (LoanStatusException e) {
                    loserCodes.add(e.getCode());
                    return false;
                } finally {
                    JobActor.clear();
                }
            };
            Callable<Boolean> doReceipt = () -> {
                start.await(5, TimeUnit.SECONDS);
                JobActor.set(actor.userId());
                try {
                    postingService.postReceipt(
                        new ReceiptCommand(loan.getId(), "req-i21-" + UUID.randomUUID(),
                            new BigDecimal("200.00"), "CASH", null, false, today, null, 1L, null, null),
                        actor);
                    return true;
                } catch (ApiException e) {
                    loserCodes.add(e.getCode());
                    return false;
                } finally {
                    JobActor.clear();
                }
            };
            Future<Boolean> f1 = pool.submit(doWriteOff);
            Future<Boolean> f2 = pool.submit(doReceipt);
            start.countDown();
            boolean woOk = f1.get(15, TimeUnit.SECONDS);
            boolean rcOk = f2.get(15, TimeUnit.SECONDS);
            assertThat(woOk ^ rcOk).isTrue();
            // the loser is refused because the loan is no longer open, not by a deadlock or other error
            assertThat(loserCodes).containsExactly("LOAN_NOT_OPEN");
        } finally {
            pool.shutdownNow();
        }

        TrialBalance tb = journalService.trialBalance(LoanType.BUSINESS, today);
        assertThat(tb.totalDebit()).isEqualByComparingTo(tb.totalCredit());
    }

    private static BigDecimal balanceOf(TrialBalance tb, AccountCode code) {
        return tb.rows().stream()
            .filter(r -> r.accountCode().equals(code.code()))
            .findFirst()
            .map(TrialBalanceRow::balance)
            .orElse(BigDecimal.ZERO);
    }

    private static Authentication auth(Long userId, Map<String, DataScope> actions, Set<Long> branches) {
        return AccessAuthentications.from(
            new AccessClaims(userId, LoanType.BUSINESS, branches, actions),
            "user" + userId,
            "User " + userId);
    }

    private void cleanLedgerAndLogs() {
        JdbcTemplate rootJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        for (String schema : List.of("sn_business", "sn_group")) {
            rootJdbc.update("DELETE FROM " + schema + ".journal_line");
            rootJdbc.update("DELETE FROM " + schema + ".journal_entry");
            rootJdbc.update("DELETE FROM " + schema + ".loan_allocation");
            rootJdbc.update("DELETE FROM " + schema + ".loan_receipt");
            rootJdbc.update("DELETE FROM " + schema + ".cash_handover");
            rootJdbc.update("DELETE FROM " + schema + ".loan_charge WHERE reverses_charge_id IS NOT NULL");
            rootJdbc.update("DELETE FROM " + schema + ".loan_charge");
            rootJdbc.update("DELETE FROM " + schema + ".loan_installment");
            rootJdbc.update("DELETE FROM " + schema + ".loan_status_history");
            rootJdbc.update("DELETE FROM " + schema + ".loan_account");
        }
        rootJdbc.update("DELETE FROM sn_business.application_file");
        rootJdbc.update("DELETE FROM sn_business.guarantor");
        rootJdbc.update("DELETE FROM sn_business.guarantor_lock");
        rootJdbc.update("DELETE FROM sn_business.loan_application");
        rootJdbc.update("DELETE FROM sn_business.customer_file");
        rootJdbc.update("DELETE FROM sn_business.customer");
        rootJdbc.update("DELETE FROM sn_core.job_run_log WHERE job_name IN ('loan-status', 'penalty-charge')");
        rootJdbc.update("DELETE FROM sn_core.audit_log WHERE table_name IN ('loan_account', 'loan_charge')");
    }

    private Branch ensureBranch() {
        return branchRepository.findAll().stream().findFirst().orElseGet(() -> {
            State s = stateRepository.findByCode("KA").orElseGet(() -> {
                State st = new State();
                st.setCode("KA");
                st.setName("Karnataka");
                st.setActive(true);
                return stateRepository.saveAndFlush(st);
            });

            Region r = regionRepository.findByCode("BLR").orElseGet(() -> {
                Region rg = new Region();
                rg.setStateId(s.getId());
                rg.setCode("BLR");
                rg.setName("Bengaluru");
                rg.setActive(true);
                return regionRepository.saveAndFlush(rg);
            });

            Branch b = new Branch();
            b.setRegionId(r.getId());
            b.setCode("BLR01");
            b.setName("Bengaluru Main");
            b.setLoanType(RoleLoanType.BOTH);
            b.setActive(true);
            return branchRepository.saveAndFlush(b);
        });
    }

    private BusinessLoanAccount saveLoan(String number, LoanStatus status, String cachedOutstanding) {
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        long borrowerId = TestCustomers.insert(migrateJdbc, branch.getId());
        BusinessLoanAccount a = new BusinessLoanAccount();
        a.setApplicationId(TestBusinessApplications.insert(migrateJdbc, borrowerId, branch.getId()));
        a.setLoanNumber(number);
        a.setBorrowerId(borrowerId);
        a.setBranchId(branch.getId());
        a.setProductId(businessProductId);
        a.setPrincipal(new BigDecimal("800.00"));
        a.setInterestRate(new BigDecimal("12.0000"));
        a.setRateBasis(RateBasis.ANNUAL);
        a.setInterestMethod(InterestMethod.FLAT);
        a.setTenureMonths(2);
        a.setRepaymentFrequency(RepaymentFrequency.MONTHLY);
        a.setTotalInterest(new BigDecimal("200.00"));
        a.setTotalReceivable(new BigDecimal("1000.00"));
        a.setInstalmentAmount(new BigDecimal("500.00"));
        a.setInstalmentCount(2);
        a.setDisbursedOn(LocalDate.of(2026, 1, 1));
        a.setStartDate(LocalDate.of(2026, 1, 1));
        a.setEndDate(LocalDate.of(2026, 6, 1));
        a.setStatus(status);
        a.setStatusChangedAt(LocalDateTime.of(2026, 1, 1, 9, 0));
        a.setCachedOutstanding(new BigDecimal(cachedOutstanding));
        JobActor.set(SystemUser.ID);
        try {
            return businessAccounts.save(a);
        } finally {
            JobActor.clear();
        }
    }

    private void saveInst(
        Long loanId, int seq, LocalDate dueDate, String principal, String interest, String paid, InstallmentStatus status
    ) {
        BusinessLoanInstallment i = new BusinessLoanInstallment();
        i.setLoanId(loanId);
        i.setSeqNo(seq);
        i.setDueDate(dueDate);
        i.setPrincipalDue(new BigDecimal(principal));
        i.setInterestDue(new BigDecimal(interest));
        i.setAmountDue(new BigDecimal(principal).add(new BigDecimal(interest)));
        i.setPaidAmount(new BigDecimal(paid));
        i.setStatus(status);
        JobActor.set(SystemUser.ID);
        try {
            businessInstallments.save(i);
        } finally {
            JobActor.clear();
        }
    }

    private BusinessLoanCharge saveCharge(Long loanId, ChargeType type, LocalDate chargedOn, String amount) {
        BusinessLoanCharge c = new BusinessLoanCharge();
        c.setLoanId(loanId);
        c.setChargeType(type);
        c.setAmount(new BigDecimal(amount));
        c.setChargedOn(chargedOn);
        c.setReason("Test " + type);
        JobActor.set(SystemUser.ID);
        try {
            return businessCharges.save(c);
        } finally {
            JobActor.clear();
        }
    }

    private void saveHistory(Long loanId, LoanStatus from, LoanStatus to, LocalDateTime at, String reason) {
        BusinessLoanStatusHistory h = new BusinessLoanStatusHistory();
        h.setLoanId(loanId);
        h.setFromStatus(from);
        h.setToStatus(to);
        h.setChangedAt(at);
        h.setChangedBy(1L);
        h.setReason(reason);
        JobActor.set(SystemUser.ID);
        try {
            businessHistory.save(h);
        } finally {
            JobActor.clear();
        }
    }
}
