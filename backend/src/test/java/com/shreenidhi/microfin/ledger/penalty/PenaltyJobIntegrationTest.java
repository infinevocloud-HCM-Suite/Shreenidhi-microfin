package com.shreenidhi.microfin.ledger.penalty;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.business.applications.TestBusinessApplications;
import com.shreenidhi.microfin.business.customers.TestCustomers;
import com.shreenidhi.microfin.group.applications.TestGroupApplications;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.jobs.JobResult;
import com.shreenidhi.microfin.common.jobs.JobRunLog;
import com.shreenidhi.microfin.common.jobs.JobRunLogRepository;
import com.shreenidhi.microfin.common.jobs.JobRunStatus;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.PermissionKind;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.accounts.api.AccountCode;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.audit.domain.AuditLog;
import com.shreenidhi.microfin.core.audit.domain.AuditLogRepository;
import com.shreenidhi.microfin.core.identity.domain.Permission;
import com.shreenidhi.microfin.core.identity.domain.PermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.Role;
import com.shreenidhi.microfin.core.identity.domain.RolePermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.RoleRepository;
import com.shreenidhi.microfin.core.masters.domain.Branch;
import com.shreenidhi.microfin.core.masters.domain.BranchRepository;
import com.shreenidhi.microfin.core.masters.domain.Region;
import com.shreenidhi.microfin.core.masters.domain.RegionRepository;
import com.shreenidhi.microfin.core.masters.domain.State;
import com.shreenidhi.microfin.core.masters.domain.StateRepository;
import com.shreenidhi.microfin.core.products.domain.LoanProduct;
import com.shreenidhi.microfin.core.products.domain.LoanProductRepository;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.InterestMethod;
import com.shreenidhi.microfin.ledger.domain.JournalEntryType;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import com.shreenidhi.microfin.ledger.domain.RepaymentFrequency;
import com.shreenidhi.microfin.ledger.domain.business.BusinessJournalEntry;
import com.shreenidhi.microfin.ledger.domain.business.BusinessJournalEntryRepository;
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
import com.shreenidhi.microfin.ledger.domain.group.GroupJournalEntry;
import com.shreenidhi.microfin.ledger.domain.group.GroupJournalEntryRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccount;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAllocation;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAllocationRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanCharge;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanChargeRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanInstallment;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.domain.ReceiptStatus;
import com.shreenidhi.microfin.ledger.journal.JournalService;
import com.shreenidhi.microfin.ledger.journal.api.TrialBalance;
import com.shreenidhi.microfin.ledger.journal.api.TrialBalanceRow;
import com.shreenidhi.microfin.ledger.penalty.api.PenaltyFilter;
import com.shreenidhi.microfin.ledger.penalty.api.PenaltyListResponse;
import com.shreenidhi.microfin.ledger.posting.CollectionPermissions;
import com.shreenidhi.microfin.ledger.posting.PostingService;
import com.shreenidhi.microfin.ledger.posting.ReceiptCommand;
import com.shreenidhi.microfin.ledger.schedule.ScheduleGenerator;
import com.shreenidhi.microfin.ledger.schedule.ScheduleRequest;
import com.shreenidhi.microfin.ledger.schedule.ScheduleResult;
import com.shreenidhi.microfin.ledger.schedule.ScheduleService;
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
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.mysql.MySQLContainer;

/** Integration tests I1–I5 and I11 for {@link PenaltyJob} and {@link PenaltyService}. */
@SpringBootTest
@Import({TestcontainersConfiguration.class, PenaltyJobIntegrationTest.MutableClockConfig.class})
@ActiveProfiles("test")
class PenaltyJobIntegrationTest {

    static class MutableClock extends Clock {
        private final AtomicReference<Instant> current =
            new AtomicReference<>(Instant.parse("2026-02-01T05:00:00Z"));

        void setDate(LocalDate date) {
            current.set(date.atTime(10, 30).atZone(AppTime.IST).toInstant());
        }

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
        MutableClock testPenaltyClock() {
            return new MutableClock();
        }
    }

    @Autowired MutableClock testClock;
    @Autowired PenaltyJob penaltyJob;
    @Autowired PenaltyQueryService penaltyQueryService;
    @Autowired ScheduleService scheduleService;
    @Autowired PostingService postingService;
    @Autowired JournalService journalService;
    @Autowired TransactionTemplate txTemplate;
    @Autowired MySQLContainer mysqlContainer;
    @Autowired JdbcTemplate jdbc;
    @Autowired JobRunLogRepository jobRunLogRepository;
    @Autowired AuditLogRepository auditLogRepository;
    @Autowired PermissionRepository permissionRepository;
    @Autowired RoleRepository roleRepository;
    @Autowired RolePermissionRepository rolePermissionRepository;
    @Autowired StateRepository stateRepository;
    @Autowired RegionRepository regionRepository;
    @Autowired BranchRepository branchRepository;
    @Autowired LoanProductRepository loanProductRepository;
    @Autowired BusinessLoanAccountRepository businessAccounts;
    @Autowired BusinessLoanInstallmentRepository businessInstallments;
    @Autowired BusinessLoanChargeRepository businessCharges;
    @Autowired BusinessLoanAllocationRepository businessAllocations;
    @Autowired BusinessLoanReceiptRepository businessReceipts;
    @Autowired BusinessJournalEntryRepository businessJournalEntries;
    @Autowired GroupLoanAccountRepository groupAccounts;
    @Autowired GroupLoanInstallmentRepository groupInstallments;
    @Autowired GroupLoanChargeRepository groupCharges;
    @Autowired GroupLoanAllocationRepository groupAllocations;
    @Autowired GroupJournalEntryRepository groupJournalEntries;

    private Branch branch;
    private Long businessProductId;
    private Long groupProductId;

    @BeforeEach
    void setUp() {
        testClock.setDate(LocalDate.of(2026, 2, 1));
        cleanLedgerAndLogs();
        JobActor.set(SystemUser.ID);
        try {
            branch = ensureBranch();
        } finally {
            JobActor.clear();
        }
        LoanProduct bp = loanProductRepository.findAll().stream()
            .filter(p -> p.getLoanType() == LoanType.BUSINESS && p.isActive())
            .findFirst()
            .orElseThrow();
        LoanProduct gp = loanProductRepository.findAll().stream()
            .filter(p -> p.getLoanType() == LoanType.GROUP && p.isActive())
            .findFirst()
            .orElseThrow();
        businessProductId = bp.getId();
        groupProductId = gp.getId();
    }

    @AfterEach
    void tearDown() {
        JobActor.clear();
        cleanLedgerAndLogs();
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
        rootJdbc.update("DELETE FROM sn_group.member_loan_application");
        rootJdbc.update("DELETE FROM sn_group.centre");
        rootJdbc.update("DELETE FROM sn_group.member");
        rootJdbc.update("DELETE FROM sn_core.job_run_log WHERE job_name = 'penalty-charge'");
        rootJdbc.update("DELETE FROM sn_core.audit_log WHERE table_name = 'loan_charge'");
    }

    private Branch ensureBranch() {
        return branchRepository.findByCode("BR01").orElseGet(() -> {
            State state = stateRepository.findByCode("KA").orElseGet(() -> {
                State s = new State();
                s.setCode("KA");
                s.setName("Karnataka");
                s.setActive(true);
                return stateRepository.saveAndFlush(s);
            });
            Region region = regionRepository.findByCode("BLR").orElseGet(() -> {
                Region r = new Region();
                r.setStateId(state.getId());
                r.setCode("BLR");
                r.setName("Bengaluru");
                r.setActive(true);
                return regionRepository.saveAndFlush(r);
            });
            Branch b = new Branch();
            b.setRegionId(region.getId());
            b.setCode("BR01");
            b.setName("Main Branch");
            b.setLoanType(RoleLoanType.BOTH);
            b.setActive(true);
            return branchRepository.saveAndFlush(b);
        });
    }

    private BusinessLoanAccount createBusinessLoanU6() {
        LocalDate disbursed = LocalDate.of(2026, 1, 15);
        ScheduleRequest req = new ScheduleRequest(
            new BigDecimal("100000.00"), new BigDecimal("1.5000"), RateBasis.MONTHLY, InterestMethod.FLAT,
            12, RepaymentFrequency.DAILY, disbursed, null, false, false, null);
        ScheduleResult sched = ScheduleGenerator.generate(req);

        BusinessLoanAccount acc = new BusinessLoanAccount();
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        long borrowerId = TestCustomers.insert(migrateJdbc, branch.getId());
        acc.setApplicationId(TestBusinessApplications.insert(migrateJdbc, borrowerId, branch.getId()));
        acc.setLoanNumber("BL-T10-" + UUID.randomUUID().toString().substring(0, 6));
        acc.setBorrowerId(borrowerId);
        acc.setBranchId(branch.getId());
        acc.setProductId(businessProductId);
        acc.setPrincipal(new BigDecimal("100000.00"));
        acc.setInterestRate(new BigDecimal("1.5000"));
        acc.setRateBasis(RateBasis.MONTHLY);
        acc.setInterestMethod(InterestMethod.FLAT);
        acc.setTenureMonths(12);
        acc.setRepaymentFrequency(RepaymentFrequency.DAILY);
        acc.setTotalInterest(sched.interest().totalInterest());
        acc.setTotalReceivable(sched.interest().totalReceivable());
        acc.setInstalmentAmount(sched.instalmentAmount());
        acc.setInstalmentCount(sched.rows().size());
        acc.setDisbursedOn(disbursed);
        acc.setStartDate(sched.startDate());
        acc.setEndDate(sched.endDate());
        acc.setStatus(LoanStatus.ACTIVE);
        acc.setStatusChangedAt(LocalDateTime.of(2026, 1, 15, 10, 0));
        JobActor.set(SystemUser.ID);
        try {
            acc = businessAccounts.saveAndFlush(acc);
            scheduleService.write(LoanType.BUSINESS, acc.getId(), req);
            final Long loanId = acc.getId();
            txTemplate.executeWithoutResult(s -> journalService.postDisbursement(
                LoanType.BUSINESS, loanId, new BigDecimal("100000.00"), sched.interest().totalInterest(),
                PaymentMode.CASH, disbursed, "DISB-B-" + loanId));
        } finally {
            JobActor.clear();
        }
        return acc;
    }

    private GroupLoanAccount createGroupLoanU8() {
        LocalDate disbursed = LocalDate.of(2026, 1, 12);
        LocalDate firstDue = LocalDate.of(2026, 1, 14);
        ScheduleRequest req = new ScheduleRequest(
            new BigDecimal("30000.00"), new BigDecimal("2.0000"), RateBasis.MONTHLY, InterestMethod.FLAT,
            12, RepaymentFrequency.WEEKLY, disbursed, firstDue, false, false, null);
        ScheduleResult sched = ScheduleGenerator.generate(req);

        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        long memberId = TestGroupApplications.insertMember(migrateJdbc, branch.getId());
        GroupLoanAccount acc = new GroupLoanAccount();
        acc.setApplicationId(TestGroupApplications.insert(migrateJdbc, memberId, branch.getId(), groupProductId));
        acc.setLoanNumber("GL-T10-" + UUID.randomUUID().toString().substring(0, 6));
        acc.setBorrowerId(memberId);
        acc.setBranchId(branch.getId());
        acc.setProductId(groupProductId);
        acc.setPrincipal(new BigDecimal("30000.00"));
        acc.setInterestRate(new BigDecimal("2.0000"));
        acc.setRateBasis(RateBasis.MONTHLY);
        acc.setInterestMethod(InterestMethod.FLAT);
        acc.setTenureMonths(12);
        acc.setRepaymentFrequency(RepaymentFrequency.WEEKLY);
        acc.setTotalInterest(sched.interest().totalInterest());
        acc.setTotalReceivable(sched.interest().totalReceivable());
        acc.setInstalmentAmount(sched.instalmentAmount());
        acc.setInstalmentCount(sched.rows().size());
        acc.setDisbursedOn(disbursed);
        acc.setStartDate(sched.startDate());
        acc.setEndDate(sched.endDate());
        acc.setStatus(LoanStatus.ACTIVE);
        acc.setStatusChangedAt(LocalDateTime.of(2026, 1, 12, 10, 0));
        JobActor.set(SystemUser.ID);
        try {
            acc = groupAccounts.saveAndFlush(acc);
            scheduleService.write(LoanType.GROUP, acc.getId(), req);
            final Long loanId = acc.getId();
            txTemplate.executeWithoutResult(s -> journalService.postDisbursement(
                LoanType.GROUP, loanId, new BigDecimal("30000.00"), sched.interest().totalInterest(),
                PaymentMode.CASH, disbursed, "DISB-G-" + loanId));
        } finally {
            JobActor.clear();
        }
        return acc;
    }

    @Test // I1
    void flywaySeedsPermissionsAndRoleLimitColumn() {
        Integer colCount = jdbc.queryForObject(
            "SELECT COUNT(*) FROM information_schema.columns "
                + "WHERE table_schema = 'sn_core' AND table_name = 'roles' AND column_name = 'penalty_waive_limit'",
            Integer.class);
        assertThat(colCount).isEqualTo(1);

        Permission view = permissionRepository.findByCode(PenaltyPermissions.PENALTY_VIEW).orElseThrow();
        Permission waive = permissionRepository.findByCode(PenaltyPermissions.PENALTY_WAIVE).orElseThrow();
        assertThat(view.getKind()).isEqualTo(PermissionKind.SCREEN);
        assertThat(waive.getKind()).isEqualTo(PermissionKind.BUTTON);
        assertThat(view.isScopeApplies()).isTrue();
        assertThat(waive.isScopeApplies()).isTrue();
        assertThat(waive.getParentId()).isEqualTo(view.getId());

        Role admin = roleRepository.findByCode("ADMIN").orElseThrow();
        assertThat(rolePermissionRepository.findByRoleId(admin.getId()))
            .filteredOn(rp -> rp.getPermissionId().equals(view.getId()) || rp.getPermissionId().equals(waive.getId()))
            .hasSize(2)
            .allSatisfy(rp -> assertThat(rp.getScope()).isEqualTo(DataScope.ALL));
    }

    @Test // I2, I3
    void jobChargesBothSchemasAndIsIdempotent() {
        BusinessLoanAccount bl = createBusinessLoanU6();
        GroupLoanAccount gl = createGroupLoanU8();

        JobResult first = penaltyJob.run();
        assertThat(first.isRan()).isTrue();
        JobRunLog log = jobRunLogRepository.findByJobNameAndRunDate(PenaltyJob.JOB_NAME, LocalDate.of(2026, 2, 1))
            .orElseThrow();
        assertThat(log.getStatus()).isEqualTo(JobRunStatus.SUCCESS);

        List<BusinessLoanCharge> bCharges = businessCharges.findByLoanIdOrderByChargedOnAscIdAsc(bl.getId());
        assertThat(bCharges).hasSize(1);
        assertThat(bCharges.get(0).getChargeType()).isEqualTo(ChargeType.PENALTY);
        assertThat(bCharges.get(0).getAmount()).isEqualByComparingTo("500.00");
        assertThat(bCharges.get(0).getPeriodKey()).isEqualTo("2026-01");
        assertThat(bCharges.get(0).getChargedOn()).isEqualTo(LocalDate.of(2026, 1, 31));

        // Group rows due <= 2026-01-31: 01-14 (dpd 18 -> 145.00), 01-21 (dpd 11 -> 75.00), 01-28 (dpd 4 -> 20.00)
        List<GroupLoanInstallment> gRows = groupInstallments.findByLoanIdOrderBySeqNo(gl.getId());
        List<GroupLoanCharge> gCharges = groupCharges.findByLoanIdOrderByChargedOnAscIdAsc(gl.getId());
        assertThat(gCharges).hasSize(3);
        assertThat(gCharges.stream().filter(c -> c.getInstallmentId().equals(gRows.get(0).getId()))
            .map(GroupLoanCharge::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("145.00");
        assertThat(gCharges.stream().filter(c -> c.getInstallmentId().equals(gRows.get(1).getId()))
            .map(GroupLoanCharge::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("75.00");
        assertThat(gCharges.stream().filter(c -> c.getInstallmentId().equals(gRows.get(2).getId()))
            .map(GroupLoanCharge::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("20.00");
        BigDecimal groupSum = gCharges.stream().map(GroupLoanCharge::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(groupSum).isEqualByComparingTo("240.00");

        List<BusinessJournalEntry> bChargeEntries = businessJournalEntries.findAll().stream()
            .filter(je -> je.getEntryType() == JournalEntryType.CHARGE).toList();
        assertThat(bChargeEntries).hasSize(1);
        assertThat(bChargeEntries.get(0).getSourceTable()).isEqualTo("loan_charge");
        assertThat(bChargeEntries.get(0).getSourceId()).isEqualTo(bCharges.get(0).getId());

        List<GroupJournalEntry> gChargeEntries = groupJournalEntries.findAll().stream()
            .filter(je -> je.getEntryType() == JournalEntryType.CHARGE).toList();
        assertThat(gChargeEntries).hasSize(3);
        assertThat(gChargeEntries).allSatisfy(je -> assertThat(je.getSourceTable()).isEqualTo("loan_charge"));
        assertThat(gChargeEntries).extracting(GroupJournalEntry::getSourceId)
            .containsExactlyInAnyOrderElementsOf(gCharges.stream().map(GroupLoanCharge::getId).toList());

        List<AuditLog> audits = auditLogRepository.findAll().stream()
            .filter(a -> "loan_charge".equals(a.getTableName()) && a.getAction() == AuditAction.POST)
            .toList();
        assertThat(audits).hasSize(4);

        TrialBalance tb = journalService.trialBalance(null, LocalDate.of(2026, 2, 1));
        TrialBalanceRow rec = tb.rows().stream()
            .filter(r -> AccountCode.PENALTY_RECEIVABLE.code().equals(r.accountCode())).findFirst().orElseThrow();
        TrialBalanceRow inc = tb.rows().stream()
            .filter(r -> AccountCode.PENALTY_INCOME.code().equals(r.accountCode())).findFirst().orElseThrow();
        assertThat(rec.balance()).isEqualByComparingTo("740.00");
        assertThat(inc.balance()).isEqualByComparingTo("740.00");

        // I3: run again same date -> skipped
        JobResult second = penaltyJob.run();
        assertThat(second.isRan()).isFalse();
        assertThat(second.reason()).isEqualTo("already-success");

        // I3: mark FAILED by SQL and run again -> idempotent, writes nothing
        jdbc.update("UPDATE sn_core.job_run_log SET status = 'FAILED' WHERE job_name = ? AND run_date = ?",
            PenaltyJob.JOB_NAME, LocalDate.of(2026, 2, 1));
        JobResult rerun = penaltyJob.run();
        assertThat(rerun.isRan()).isTrue();
        assertThat(rerun.rowsAffected()).isZero();
        assertThat(businessCharges.findByLoanIdOrderByChargedOnAscIdAsc(bl.getId())).hasSize(1);
        assertThat(groupCharges.findByLoanIdOrderByChargedOnAscIdAsc(gl.getId())).hasSize(3);
    }

    @Test // I4
    void catchUpMatchesEveryNightSeries() {
        BusinessLoanAccount bl = createBusinessLoanU6();
        GroupLoanAccount gl = createGroupLoanU8();

        List<GroupLoanInstallment> gRows = groupInstallments.findByLoanIdOrderBySeqNo(gl.getId());

        penaltyJob.run(); // 02-01
        testClock.setDate(LocalDate.of(2026, 2, 2));
        penaltyJob.run(); // 02-02: no business row, 1 day delta for group
        assertThat(businessCharges.findByLoanIdOrderByChargedOnAscIdAsc(bl.getId())).hasSize(1);
        List<GroupLoanCharge> feb2Charges = groupCharges.findByLoanIdOrderByChargedOnAscIdAsc(gl.getId()).stream()
            .filter(c -> LocalDate.of(2026, 2, 2).equals(c.getChargedOn())).toList();
        assertThat(feb2Charges).hasSize(3);
        assertThat(feb2Charges.stream().filter(c -> c.getInstallmentId().equals(gRows.get(0).getId()))
            .findFirst().orElseThrow().getAmount()).isEqualByComparingTo("10.00");
        assertThat(feb2Charges.stream().filter(c -> c.getInstallmentId().equals(gRows.get(1).getId()))
            .findFirst().orElseThrow().getAmount()).isEqualByComparingTo("10.00");
        assertThat(feb2Charges.stream().filter(c -> c.getInstallmentId().equals(gRows.get(2).getId()))
            .findFirst().orElseThrow().getAmount()).isEqualByComparingTo("5.00");

        testClock.setDate(LocalDate.of(2026, 2, 10));
        penaltyJob.run(); // 02-10: 8-day catch-up in 1 row per instalment

        assertThat(businessCharges.findByLoanIdOrderByChargedOnAscIdAsc(bl.getId())).hasSize(1);

        // Row 1 due 01-14 (dpd 27 -> 235.00), Row 2 due 01-21 (dpd 20 -> 165.00),
        // Row 3 due 01-28 (dpd 13 -> 95.00), Row 4 due 02-04 (dpd 6 -> 30.00)
        List<GroupLoanCharge> allFeb10 = groupCharges.findByLoanIdOrderByChargedOnAscIdAsc(gl.getId());
        List<GroupLoanCharge> feb10Rows = allFeb10.stream()
            .filter(c -> LocalDate.of(2026, 2, 10).equals(c.getChargedOn())).toList();
        assertThat(feb10Rows).hasSize(4); // catch-up: one row per late instalment, not one per missed night
        assertThat(feb10Rows).extracting(GroupLoanCharge::getInstallmentId).doesNotHaveDuplicates();
        assertThat(sumForInstallment(allFeb10, gRows.get(0).getId())).isEqualByComparingTo("235.00");
        assertThat(sumForInstallment(allFeb10, gRows.get(1).getId())).isEqualByComparingTo("165.00");
        assertThat(sumForInstallment(allFeb10, gRows.get(2).getId())).isEqualByComparingTo("95.00");
        assertThat(sumForInstallment(allFeb10, gRows.get(3).getId())).isEqualByComparingTo("30.00");
    }

    private static BigDecimal sumForInstallment(List<GroupLoanCharge> charges, Long installmentId) {
        return charges.stream()
            .filter(c -> installmentId.equals(c.getInstallmentId()))
            .map(GroupLoanCharge::getAmount)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Test // I5
    void payingInstalmentStopsFurtherPenalties() {
        GroupLoanAccount gl = createGroupLoanU8();
        penaltyJob.run(); // 02-01: row 1 gets 145.00

        CurrentUser groupUser = new CurrentUser(
            1L, "admin", "Admin", LoanType.GROUP,
            Set.of(branch.getId()),
            Map.of(CollectionPermissions.COLLECTION_RECORD, DataScope.ALL));

        // Pay all 3 open penalty charges (145 + 75 + 20 = 240.00) + row 1 EMI (715.38) = 955.38
        JobActor.set(1L);
        try {
            postingService.postReceipt(new ReceiptCommand(
                gl.getId(), "REQ-T10-I5-01", new BigDecimal("955.38"), "CASH", null,
                false, LocalDate.of(2026, 2, 1), null, null, null, null), groupUser);
        } finally {
            JobActor.clear();
        }

        List<GroupLoanCharge> feb1Charges = groupCharges.findByLoanIdOrderByChargedOnAscIdAsc(gl.getId());
        List<GroupLoanAllocation> allocs = groupAllocations.findByChargeIdIn(
            feb1Charges.stream().map(GroupLoanCharge::getId).toList());
        assertThat(allocs).hasSize(3);
        assertThat(allocs).extracting(GroupLoanAllocation::getChargeId, GroupLoanAllocation::getAmount)
            .containsExactlyInAnyOrder(
                org.assertj.core.groups.Tuple.tuple(feb1Charges.get(0).getId(), new BigDecimal("145.00")),
                org.assertj.core.groups.Tuple.tuple(feb1Charges.get(1).getId(), new BigDecimal("75.00")),
                org.assertj.core.groups.Tuple.tuple(feb1Charges.get(2).getId(), new BigDecimal("20.00"))
            );

        CurrentUser viewUser = new CurrentUser(
            1L, "admin", "Admin", LoanType.GROUP,
            Set.of(branch.getId()),
            Map.of(PenaltyPermissions.PENALTY_VIEW, DataScope.ALL));
        PenaltyListResponse afterPay = penaltyQueryService.list(LoanType.GROUP, gl.getId(), PenaltyFilter.ALL, viewUser);
        assertThat(afterPay.items()).allSatisfy(item -> assertThat(item.balance()).isEqualByComparingTo("0.00"));
        assertThat(afterPay.unpaidTotal()).isEqualByComparingTo("0.00");

        testClock.setDate(LocalDate.of(2026, 2, 5));
        penaltyJob.run();

        List<GroupLoanInstallment> gRows = groupInstallments.findByLoanIdOrderBySeqNo(gl.getId());
        List<GroupLoanCharge> row1Charges = groupCharges.findByLoanIdOrderByChargedOnAscIdAsc(gl.getId()).stream()
            .filter(c -> c.getInstallmentId().equals(gRows.get(0).getId()))
            .toList();
        assertThat(row1Charges).hasSize(1);
    }

    @Test // I5: penalty-first allocation pays the oldest penalty charge first (T-08 rule 14)
    void partialReceiptPaysOldestPenaltyFirst() {
        GroupLoanAccount gl = createGroupLoanU8();
        penaltyJob.run(); // 02-01: rows 1..3 get 145.00, 75.00, 20.00

        List<GroupLoanCharge> penalties = groupCharges.findByLoanIdOrderByChargedOnAscIdAsc(gl.getId());
        assertThat(penalties).extracting(GroupLoanCharge::getAmount)
            .usingElementComparator(BigDecimal::compareTo)
            .containsExactly(new BigDecimal("145.00"), new BigDecimal("75.00"), new BigDecimal("20.00"));

        CurrentUser groupUser = new CurrentUser(
            1L, "admin", "Admin", LoanType.GROUP,
            Set.of(branch.getId()),
            Map.of(CollectionPermissions.COLLECTION_RECORD, DataScope.ALL));
        JobActor.set(1L);
        try {
            postingService.postReceipt(new ReceiptCommand(
                gl.getId(), "REQ-T10-I5-02", new BigDecimal("200.00"), "CASH", null,
                false, LocalDate.of(2026, 2, 1), null, null, null, null), groupUser);
        } finally {
            JobActor.clear();
        }

        List<GroupLoanAllocation> allocs = groupAllocations.findByChargeIdIn(
            penalties.stream().map(GroupLoanCharge::getId).toList());
        Map<Long, BigDecimal> paidByCharge = new java.util.HashMap<>();
        allocs.forEach(a -> paidByCharge.merge(a.getChargeId(), a.getAmount(), BigDecimal::add));
        assertThat(paidByCharge.get(penalties.get(0).getId())).isEqualByComparingTo("145.00");
        assertThat(paidByCharge.get(penalties.get(1).getId())).isEqualByComparingTo("55.00");
        assertThat(paidByCharge).doesNotContainKey(penalties.get(2).getId());
    }

    @Test // I11
    void concurrentWithReceipt() throws Exception {
        BusinessLoanAccount bl = createBusinessLoanU6();
        CurrentUser bizUser = new CurrentUser(
            1L, "admin", "Admin", LoanType.BUSINESS,
            Set.of(branch.getId()),
            Map.of(CollectionPermissions.COLLECTION_RECORD, DataScope.ALL));

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Integer> jobTask = () -> {
                ready.countDown();
                start.await();
                JobActor.set(SystemUser.ID);
                try {
                    return penaltyJob.run().rowsAffected();
                } finally {
                    JobActor.clear();
                }
            };
            Callable<Void> receiptTask = () -> {
                ready.countDown();
                start.await();
                JobActor.set(1L);
                try {
                    postingService.postReceipt(new ReceiptCommand(
                        bl.getId(), "REQ-T10-CONC-01", new BigDecimal("500.00"), "CASH", null,
                        false, LocalDate.of(2026, 2, 1), null, null, null, null), bizUser);
                } finally {
                    JobActor.clear();
                }
                return null;
            };
            Future<Integer> f1 = pool.submit(jobTask);
            Future<Void> f2 = pool.submit(receiptTask);
            ready.await();
            start.countDown();
            Integer jobRows = f1.get(120, TimeUnit.SECONDS);
            f2.get(120, TimeUnit.SECONDS);
            assertThat(jobRows).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }

        List<BusinessLoanReceipt> receipts = businessReceipts.findAll();
        assertThat(receipts).hasSize(1);
        assertThat(receipts.get(0).getStatus()).isEqualTo(ReceiptStatus.POSTED);

        List<BusinessLoanCharge> charges = businessCharges.findByLoanIdOrderByChargedOnAscIdAsc(bl.getId());
        assertThat(charges).hasSize(1);
        assertThat(charges.get(0).getChargeType()).isEqualTo(ChargeType.PENALTY);
        assertThat(charges.get(0).getAmount()).isEqualByComparingTo("500.00");

        List<BusinessLoanAllocation> receiptAllocs = businessAllocations.findByReceiptId(receipts.get(0).getId());
        assertThat(receiptAllocs).isNotEmpty();
        BigDecimal paidToPenalty = receiptAllocs.stream()
            .filter(a -> charges.get(0).getId().equals(a.getChargeId()))
            .map(BusinessLoanAllocation::getAmount)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal expectedUnpaid = charges.get(0).getAmount().subtract(paidToPenalty);

        CurrentUser viewUser = new CurrentUser(
            1L, "admin", "Admin", LoanType.BUSINESS,
            Set.of(branch.getId()),
            Map.of(PenaltyPermissions.PENALTY_VIEW, DataScope.ALL));
        PenaltyListResponse list = penaltyQueryService.list(LoanType.BUSINESS, bl.getId(), PenaltyFilter.ALL, viewUser);
        assertThat(list.items()).hasSize(1);
        assertThat(list.items().get(0).balance()).isEqualByComparingTo(expectedUnpaid);
        assertThat(list.unpaidTotal()).isEqualByComparingTo(expectedUnpaid);
    }
}
