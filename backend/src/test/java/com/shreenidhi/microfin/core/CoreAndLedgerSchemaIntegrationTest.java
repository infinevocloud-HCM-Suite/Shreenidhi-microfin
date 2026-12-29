package com.shreenidhi.microfin.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.business.applications.TestBusinessApplications;
import com.shreenidhi.microfin.business.customers.TestCustomers;
import com.shreenidhi.microfin.group.applications.TestGroupApplications;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.audit.domain.AuditLog;
import com.shreenidhi.microfin.core.audit.domain.AuditLogRepository;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.core.masters.domain.Branch;
import com.shreenidhi.microfin.core.masters.domain.BranchRepository;
import com.shreenidhi.microfin.core.masters.domain.Region;
import com.shreenidhi.microfin.core.masters.domain.RegionRepository;
import com.shreenidhi.microfin.core.masters.domain.State;
import com.shreenidhi.microfin.core.masters.domain.StateRepository;
import com.shreenidhi.microfin.core.notify.OutboxService;
import com.shreenidhi.microfin.core.notify.domain.Channel;
import com.shreenidhi.microfin.core.notify.domain.NotificationOutbox;
import com.shreenidhi.microfin.core.notify.domain.NotificationOutboxRepository;
import com.shreenidhi.microfin.core.notify.domain.OutboxStatus;
import com.shreenidhi.microfin.core.numbers.NumberGenerator;
import com.shreenidhi.microfin.core.numbers.domain.NumberKind;
import com.shreenidhi.microfin.core.numbers.domain.NumberSequence;
import com.shreenidhi.microfin.core.numbers.domain.NumberSequenceRepository;
import com.shreenidhi.microfin.core.pipeline.domain.Stage;
import com.shreenidhi.microfin.core.pipeline.domain.StageRepository;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.domain.AllocationKind;
import com.shreenidhi.microfin.ledger.domain.InstallmentStatus;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import com.shreenidhi.microfin.ledger.domain.RepaymentFrequency;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAllocation;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAllocationRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallment;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanReceipt;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanReceiptRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccount;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccountRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.mysql.MySQLContainer;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class CoreAndLedgerSchemaIntegrationTest {

    @Autowired
    MySQLContainer mysqlContainer;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @Autowired
    TransactionTemplate transactionTemplate;

    @Autowired
    StateRepository stateRepository;

    @Autowired
    RegionRepository regionRepository;

    @Autowired
    BranchRepository branchRepository;

    @Autowired
    StageRepository stageRepository;

    @Autowired
    NumberSequenceRepository numberSequenceRepository;

    @Autowired
    NumberGenerator numberGenerator;

    @Autowired
    AuditLogService auditLogService;

    @Autowired
    AuditLogRepository auditLogRepository;

    @Autowired
    OutboxService outboxService;

    @Autowired
    NotificationOutboxRepository outboxRepository;

    @Autowired
    BusinessLoanAccountRepository businessLoanAccounts;

    @Autowired
    BusinessLoanInstallmentRepository businessLoanInstallments;

    @Autowired
    BusinessLoanReceiptRepository businessLoanReceipts;

    @Autowired
    BusinessLoanAllocationRepository businessLoanAllocations;

    @Autowired
    GroupLoanAccountRepository groupLoanAccounts;

    @Autowired
    LedgerRepositories ledgerRepositories;

    @BeforeEach
    void cleanNonSeedRows() {
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        for (String schema : List.of("sn_business", "sn_group")) {
            migrateJdbc.update("DELETE FROM " + schema + ".foreclosure");
            migrateJdbc.update("DELETE FROM " + schema + ".receipt_reversal_request");
            migrateJdbc.update("DELETE FROM " + schema + ".journal_line");
            migrateJdbc.update("DELETE FROM " + schema + ".journal_entry");
            migrateJdbc.update("DELETE FROM " + schema + ".loan_allocation");
            migrateJdbc.update("DELETE FROM " + schema + ".loan_receipt");
            migrateJdbc.update("DELETE FROM " + schema + ".cash_handover");
            migrateJdbc.update("DELETE FROM " + schema + ".loan_charge");
            migrateJdbc.update("DELETE FROM " + schema + ".loan_installment");
            migrateJdbc.update("DELETE FROM " + schema + ".loan_status_history");
            migrateJdbc.update("DELETE FROM " + schema + ".loan_account");
        }
        migrateJdbc.update("DELETE FROM sn_business.application_file");
        migrateJdbc.update("DELETE FROM sn_business.guarantor");
        migrateJdbc.update("DELETE FROM sn_business.guarantor_lock");
        migrateJdbc.update("DELETE FROM sn_business.loan_application");
        migrateJdbc.update("DELETE FROM sn_business.customer_file");
        migrateJdbc.update("DELETE FROM sn_business.customer");
        migrateJdbc.update("DELETE FROM sn_group.member_loan_application");
        migrateJdbc.update("DELETE FROM sn_group.centre");
        migrateJdbc.update("DELETE FROM sn_group.member");
        migrateJdbc.update("DELETE FROM sn_core.notification_outbox");
        migrateJdbc.update("DELETE FROM sn_core.audit_log");
        migrateJdbc.update("DELETE FROM sn_core.number_sequence");
        migrateJdbc.update("DELETE FROM sn_core.user_branch");
        migrateJdbc.update("DELETE FROM sn_core.branch");
        migrateJdbc.update("DELETE FROM sn_core.region");
        migrateJdbc.update("DELETE FROM sn_core.state");
        JobActor.set(SystemUser.ID);
    }

    @AfterEach
    void clearActor() {
        JobActor.clear();
        SecurityContextHolder.clearContext();
    }

    @Test // I1, I2, I3, I4
    void flywayTableCountsParityAndSeedsMatchSpec() {
        String currentUser = jdbcTemplate.queryForObject(
            "SELECT SUBSTRING_INDEX(CURRENT_USER(), '@', 1)", String.class);
        assertThat(currentUser).isEqualTo(TestcontainersConfiguration.APP_USER);

        List<String> installedBy = jdbcTemplate.queryForList(
            "SELECT installed_by FROM sn_core.flyway_schema_history WHERE success = 1 ORDER BY installed_rank",
            String.class);
        assertThat(installedBy).hasSizeGreaterThanOrEqualTo(2).containsOnly(TestcontainersConfiguration.MIGRATE_USER);

        // V1..V25: 32 in sn_core + V26 2 + V32 (T-40 password_reset_token) 1 = 35; 18 in sn_business + V26 6 = 24; 11 in sn_group + V26 12 = 23.
        assertThat(tableCount("sn_core")).isEqualTo(35);
        assertThat(tableCount("sn_business")).isEqualTo(24);
        assertThat(tableCount("sn_group")).isEqualTo(23);

        List<String> bizCols = columnSignatures("sn_business");
        List<String> grpCols = columnSignatures("sn_group");
        assertThat(bizCols).isNotEmpty().isEqualTo(grpCols);

        List<String> bizIdx = indexSignatures("sn_business");
        List<String> grpIdx = indexSignatures("sn_group");
        assertThat(bizIdx).isNotEmpty().isEqualTo(grpIdx);

        Map<String, Object> sysLogin = jdbcTemplate.queryForMap(
            "SELECT id, username, password_hash, must_reset_password, active FROM sn_core.user_login WHERE id = 1");
        assertThat(sysLogin.get("username")).isEqualTo("system");
        assertThat(sysLogin.get("password_hash")).isEqualTo("!");
        assertThat(sysLogin.get("must_reset_password")).isEqualTo(false);
        assertThat(sysLogin.get("active")).isEqualTo(false);

        Integer sysUserCount = jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM sn_core.users WHERE id = 1 AND login_id = 1 AND active = 0", Integer.class);
        assertThat(sysUserCount).isEqualTo(1);

        List<Stage> businessStages = stageRepository.findByLoanTypeOrderBySortOrderAsc(LoanType.BUSINESS);
        assertThat(businessStages)
            .extracting(Stage::getCode, Stage::getSortOrder, Stage::getPermissionCode, Stage::isActive)
            .containsExactly(
                org.assertj.core.groups.Tuple.tuple("APPLY", 10, "pipeline.apply.act", true),
                org.assertj.core.groups.Tuple.tuple("DOCUMENTS", 20, "pipeline.documents.act", true),
                org.assertj.core.groups.Tuple.tuple("TELE_VERIFICATION", 30, "pipeline.tele_verification.act", true),
                org.assertj.core.groups.Tuple.tuple("FEE", 40, "pipeline.fee.act", true),
                org.assertj.core.groups.Tuple.tuple("SHOP_VERIFICATION", 50, "pipeline.shop_verification.act", true),
                org.assertj.core.groups.Tuple.tuple("DISBURSEMENT", 60, "pipeline.disbursement.act", true));

        List<Stage> groupStages = stageRepository.findByLoanTypeOrderBySortOrderAsc(LoanType.GROUP);
        assertThat(groupStages)
            .extracting(Stage::getCode, Stage::getSortOrder, Stage::getPermissionCode, Stage::isActive)
            .containsExactly(
                org.assertj.core.groups.Tuple.tuple("APPLY", 10, "pipeline.apply.act", true),
                org.assertj.core.groups.Tuple.tuple("DOCUMENTS", 20, "pipeline.documents.act", true),
                org.assertj.core.groups.Tuple.tuple("TELE_VERIFICATION", 30, "pipeline.tele_verification.act", true),
                org.assertj.core.groups.Tuple.tuple("FEE", 40, "pipeline.fee.act", true),
                org.assertj.core.groups.Tuple.tuple("DISBURSEMENT", 60, "pipeline.disbursement.act", true));
        assertThat(groupStages).extracting(Stage::getCode).doesNotContain("SHOP_VERIFICATION");

        Integer permCount = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM sn_core.permission", Integer.class);
        assertThat(permCount).isGreaterThanOrEqualTo(2);
    }

    @Test // I5
    void allowsMultipleNullCashReferencesButRejectsDuplicateNonCashReference() {
        BusinessLoanAccount loan = createBusinessLoanAccount(1001L, "B001/25-26/00001");

        BusinessLoanReceipt cash1 = newCashReceipt(loan.getId(), "B001/25-26/00001");
        BusinessLoanReceipt cash2 = newCashReceipt(loan.getId(), "B001/25-26/00002");
        businessLoanReceipts.saveAndFlush(cash1);
        businessLoanReceipts.saveAndFlush(cash2);

        BusinessLoanReceipt upi1 = newCashReceipt(loan.getId(), "B001/25-26/00003");
        upi1.setMode(PaymentMode.UPI);
        upi1.setReference("UTR-998877");
        businessLoanReceipts.saveAndFlush(upi1);

        BusinessLoanReceipt upi2 = newCashReceipt(loan.getId(), "B001/25-26/00004");
        upi2.setMode(PaymentMode.UPI);
        upi2.setReference("UTR-998877");
        assertThatThrownBy(() -> businessLoanReceipts.saveAndFlush(upi2))
            .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test // I6
    void generatesSequentialGapFreeNumbersAcrossEightConcurrentThreads() throws Exception {
        Branch branch = createBranch("B001");
        int threads = 8;
        int callsPerThread = 25;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch startGate = new CountDownLatch(1);
        List<Future<List<String>>> futures = new ArrayList<>();

        for (int t = 0; t < threads; t++) {
            Callable<List<String>> task = () -> {
                JobActor.set(SystemUser.ID);
                try {
                    startGate.await();
                    List<String> results = new ArrayList<>(callsPerThread);
                    for (int i = 0; i < callsPerThread; i++) {
                        String number = transactionTemplate.execute(status -> numberGenerator.next(
                            NumberKind.LOAN, LoanType.BUSINESS, branch.getId(), LocalDate.of(2026, 1, 15)));
                        results.add(number);
                    }
                    return results;
                } finally {
                    JobActor.clear();
                }
            };
            futures.add(pool.submit(task));
        }

        startGate.countDown();
        Set<String> all = new HashSet<>();
        for (Future<List<String>> future : futures) {
            all.addAll(future.get());
        }
        pool.shutdown();

        assertThat(all).hasSize(threads * callsPerThread);
        for (int i = 1; i <= 200; i++) {
            assertThat(all).contains("B001/25-26/" + String.format("%05d", i));
        }

        NumberSequence seq = numberSequenceRepository
            .findByKindAndLoanTypeAndBranchIdAndFyCode(NumberKind.LOAN, LoanType.BUSINESS, branch.getId(), "25-26")
            .orElseThrow();
        assertThat(seq.getNextValue()).isEqualTo(201L);
    }

    @Test // I7, I8
    void rollsBackSequenceOnCallerRollbackAndRequiresActiveTransaction() {
        Branch branch = createBranch("B002");

        assertThatThrownBy(() -> numberGenerator.next(
            NumberKind.RECEIPT, LoanType.BUSINESS, branch.getId(), LocalDate.of(2026, 1, 15)))
            .isInstanceOf(IllegalTransactionStateException.class);

        String rolledBackNumber = transactionTemplate.execute(status -> {
            String n = numberGenerator.next(
                NumberKind.RECEIPT, LoanType.BUSINESS, branch.getId(), LocalDate.of(2026, 1, 15));
            status.setRollbackOnly();
            return n;
        });

        String committedNumber = transactionTemplate.execute(status -> numberGenerator.next(
            NumberKind.RECEIPT, LoanType.BUSINESS, branch.getId(), LocalDate.of(2026, 1, 15)));

        assertThat(rolledBackNumber).isEqualTo("B002/25-26/00001");
        assertThat(committedNumber).isEqualTo("B002/25-26/00001");
    }

    @Test // I9, I13
    void enforcesAllocationXorCheckAndInstallmentSequenceUniqueness() {
        BusinessLoanAccount loan = createBusinessLoanAccount(1002L, "B001/25-26/00010");
        BusinessLoanReceipt receipt = businessLoanReceipts.saveAndFlush(
            newCashReceipt(loan.getId(), "B001/25-26/00011"));

        BusinessLoanAllocation invalidAllocation = new BusinessLoanAllocation();
        invalidAllocation.setReceiptId(receipt.getId());
        invalidAllocation.setAmount(new BigDecimal("100.00"));
        invalidAllocation.setKind(AllocationKind.PRINCIPAL);
        assertThatThrownBy(() -> businessLoanAllocations.saveAndFlush(invalidAllocation))
            .isInstanceOf(DataIntegrityViolationException.class);

        BusinessLoanInstallment inst1 = new BusinessLoanInstallment();
        inst1.setLoanId(loan.getId());
        inst1.setSeqNo(1);
        inst1.setDueDate(LocalDate.of(2026, 2, 1));
        inst1.setPrincipalDue(new BigDecimal("1000.00"));
        inst1.setInterestDue(new BigDecimal("100.00"));
        inst1.setAmountDue(new BigDecimal("1100.00"));
        inst1.setStatus(InstallmentStatus.PENDING);
        businessLoanInstallments.saveAndFlush(inst1);

        BusinessLoanInstallment instDup = new BusinessLoanInstallment();
        instDup.setLoanId(loan.getId());
        instDup.setSeqNo(1);
        instDup.setDueDate(LocalDate.of(2026, 2, 2));
        instDup.setAmountDue(new BigDecimal("1100.00"));
        assertThatThrownBy(() -> businessLoanInstallments.saveAndFlush(instDup))
            .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test // I10
    void isolatesGroupLoanAccountsIntoGroupSchemaCatalogOnly() {
        long memberId = TestGroupApplications.insertMember(jdbcTemplate, 1L);
        long appId = TestGroupApplications.insert(jdbcTemplate, memberId, 1L, 1L);
        GroupLoanAccount groupLoan = new GroupLoanAccount();
        groupLoan.setApplicationId(appId);
        groupLoan.setLoanNumber("G001/25-26/00001");
        groupLoan.setBorrowerId(memberId);
        groupLoan.setBranchId(1L);
        groupLoan.setProductId(1L);
        groupLoan.setPrincipal(new BigDecimal("25000.00"));
        groupLoan.setInterestRate(new BigDecimal("2.0000"));
        groupLoan.setRateBasis(RateBasis.MONTHLY);
        groupLoan.setTenureMonths(12);
        groupLoan.setRepaymentFrequency(RepaymentFrequency.WEEKLY);
        groupLoan.setTotalInterest(new BigDecimal("6000.00"));
        groupLoan.setTotalReceivable(new BigDecimal("31000.00"));
        groupLoan.setInstalmentAmount(new BigDecimal("645.83"));
        groupLoan.setInstalmentCount(48);
        groupLoan.setDisbursedOn(LocalDate.of(2026, 1, 10));
        groupLoan.setStartDate(LocalDate.of(2026, 1, 17));
        groupLoan.setEndDate(LocalDate.of(2026, 12, 12));
        groupLoan.setStatus(LoanStatus.ACTIVE);
        groupLoan.setStatusChangedAt(LocalDateTime.of(2026, 1, 10, 10, 0));

        GroupLoanAccount saved = groupLoanAccounts.saveAndFlush(groupLoan);

        assertThat(ledgerRepositories.forType(LoanType.GROUP).accounts().findById(saved.getId())).isPresent();
        assertThat(businessLoanAccounts.count()).isZero();
        assertThat(ledgerRepositories.forType(LoanType.BUSINESS).accounts().count()).isZero();
    }

    @Test // I11, I12
    void persistsCommittedAuditRollsBackAbortedAuditAndRoundTripsOutboxJson() {
        transactionTemplate.executeWithoutResult(status -> auditLogService.record(new AuditEvent(
            "sn_core",
            "branch",
            42L,
            AuditAction.INSERT,
            null,
            Map.of("code", "B042", "phones", List.of("9876543210")),
            "committed audit test")));

        List<AuditLog> committed = auditLogRepository
            .findBySchemaNameAndTableNameAndRowIdOrderByAtAsc("sn_core", "branch", 42L);
        assertThat(committed).hasSize(1);
        assertThat(committed.get(0).getUserId()).isEqualTo(SystemUser.ID);
        assertThat(committed.get(0).getAction()).isEqualTo(AuditAction.INSERT);
        assertThat(committed.get(0).getReason()).isEqualTo("committed audit test");
        assertThat(committed.get(0).getAfterJson()).contains("B042").contains("••••••3210");

        transactionTemplate.executeWithoutResult(status -> {
            auditLogService.record(new AuditEvent(
                "sn_core", "branch", 99L, AuditAction.INSERT, null, Map.of("code", "B999"), "rollback test"));
            status.setRollbackOnly();
        });
        assertThat(auditLogRepository.findBySchemaNameAndTableNameAndRowIdOrderByAtAsc("sn_core", "branch", 99L))
            .isEmpty();

        LocalDateTime sendAfter = LocalDateTime.of(2026, 4, 1, 10, 30, 0);
        Long outboxId = transactionTemplate.execute(status -> outboxService.enqueue(
            Channel.EMAIL, "a@b.c", "TEST", Map.of("name", "Test Borrower", "attempt", 1), sendAfter));

        NotificationOutbox saved = outboxRepository.findById(outboxId).orElseThrow();
        assertThat(saved.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(saved.getAttempts()).isZero();
        assertThat(saved.getToAddress()).isEqualTo("a@b.c");
        assertThat(saved.getTemplateCode()).isEqualTo("TEST");
        assertThat(saved.getPayloadJson()).contains("\"Test Borrower\"").contains("\"attempt\"");
    }

    @Test // I14
    void stampsCreatedByAndUpdatedByFromCurrentUserPrincipal() {
        JobActor.clear();
        CurrentUser principal = new CurrentUser(7L, "user7", "User Seven", LoanType.BUSINESS, Set.of(1L), Set.of());
        SecurityContextHolder.getContext()
            .setAuthentication(new UsernamePasswordAuthenticationToken(principal, "n/a", Set.of()));

        State state = new State();
        state.setCode("KA");
        state.setName("Karnataka");
        State created = stateRepository.saveAndFlush(state);
        assertThat(created.getCreatedBy()).isEqualTo(7L);

        created.setName("Karnataka Updated");
        State updated = stateRepository.saveAndFlush(created);
        assertThat(updated.getUpdatedBy()).isEqualTo(7L);
    }

    private Integer tableCount(String schema) {
        return jdbcTemplate.queryForObject(
            "SELECT COUNT(*) FROM information_schema.tables "
                + "WHERE table_schema = ? AND table_type = 'BASE TABLE'",
            Integer.class,
            schema);
    }

    private static final String SHARED_MONEY_TABLES =
        "('loan_account','loan_installment','loan_charge','cash_handover',"
            + "'loan_receipt','loan_allocation','loan_status_history','journal_entry','journal_line',"
            + "'receipt_reversal_request','foreclosure')";

    private List<String> columnSignatures(String schema) {
        return jdbcTemplate.query(
            "SELECT CONCAT(table_name, '.', column_name, ':', column_type, ':', is_nullable, ':', "
                + "COALESCE(column_default, '<null>')) "
                + "FROM information_schema.columns "
                + "WHERE table_schema = ? AND table_name IN " + SHARED_MONEY_TABLES + " "
                + "ORDER BY table_name, ordinal_position",
            (rs, i) -> rs.getString(1),
            schema);
    }

    private List<String> indexSignatures(String schema) {
        return jdbcTemplate.query(
            "SELECT CONCAT(table_name, '.', index_name, ':', non_unique, ':', seq_in_index, ':', column_name) "
                + "FROM information_schema.statistics "
                + "WHERE table_schema = ? AND table_name IN " + SHARED_MONEY_TABLES + " "
                + "ORDER BY table_name, index_name, seq_in_index",
            (rs, i) -> rs.getString(1),
            schema);
    }

    private Branch createBranch(String code) {
        State state = new State();
        state.setCode("S" + code);
        state.setName("State " + code);
        State savedState = stateRepository.saveAndFlush(state);

        Region region = new Region();
        region.setStateId(savedState.getId());
        region.setCode("R" + code);
        region.setName("Region " + code);
        Region savedRegion = regionRepository.saveAndFlush(region);

        Branch branch = new Branch();
        branch.setRegionId(savedRegion.getId());
        branch.setCode(code);
        branch.setName("Branch " + code);
        branch.setLoanType(RoleLoanType.BOTH);
        return branchRepository.saveAndFlush(branch);
    }

    private BusinessLoanAccount createBusinessLoanAccount(Long applicationId, String loanNumber) {
        long borrowerId = TestCustomers.insert(jdbcTemplate, 1L);
        long appId = TestBusinessApplications.insert(jdbcTemplate, borrowerId, 1L);
        BusinessLoanAccount account = new BusinessLoanAccount();
        account.setApplicationId(appId);
        account.setLoanNumber(loanNumber);
        account.setBorrowerId(borrowerId);
        account.setBranchId(1L);
        account.setProductId(1L);
        account.setPrincipal(new BigDecimal("50000.00"));
        account.setInterestRate(new BigDecimal("2.0000"));
        account.setRateBasis(RateBasis.MONTHLY);
        account.setTenureMonths(12);
        account.setRepaymentFrequency(RepaymentFrequency.MONTHLY);
        account.setTotalInterest(new BigDecimal("12000.00"));
        account.setTotalReceivable(new BigDecimal("62000.00"));
        account.setInstalmentAmount(new BigDecimal("5166.67"));
        account.setInstalmentCount(12);
        account.setDisbursedOn(LocalDate.of(2026, 1, 1));
        account.setStartDate(LocalDate.of(2026, 2, 1));
        account.setEndDate(LocalDate.of(2027, 1, 1));
        account.setStatus(LoanStatus.ACTIVE);
        account.setStatusChangedAt(LocalDateTime.of(2026, 1, 1, 9, 0));
        return businessLoanAccounts.saveAndFlush(account);
    }

    private BusinessLoanReceipt newCashReceipt(Long loanId, String receiptNumber) {
        BusinessLoanReceipt receipt = new BusinessLoanReceipt();
        receipt.setLoanId(loanId);
        receipt.setReceiptNumber(receiptNumber);
        receipt.setRequestId(UUID.randomUUID().toString());
        receipt.setReceiptDate(LocalDate.of(2026, 1, 20));
        receipt.setAmount(new BigDecimal("1000.00"));
        receipt.setMode(PaymentMode.CASH);
        receipt.setCollectedBy(1L);
        receipt.setRecordedBy(1L);
        receipt.setRecordedAt(LocalDateTime.of(2026, 1, 20, 14, 0));
        receipt.setOutstandingAfter(BigDecimal.ZERO);
        receipt.setInstalmentDueAfter(BigDecimal.ZERO);
        receipt.setChargesDueAfter(BigDecimal.ZERO);
        return receipt;
    }
}
