package com.shreenidhi.microfin.ledger.status;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.business.applications.TestBusinessApplications;
import com.shreenidhi.microfin.business.customers.TestCustomers;
import com.shreenidhi.microfin.group.applications.TestGroupApplications;
import com.shreenidhi.microfin.common.LoanType;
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
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.audit.domain.AuditLog;
import com.shreenidhi.microfin.core.audit.domain.AuditLogRepository;
import com.shreenidhi.microfin.core.identity.domain.Permission;
import com.shreenidhi.microfin.core.identity.domain.PermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.Role;
import com.shreenidhi.microfin.core.identity.domain.RolePermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.RoleRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRole;
import com.shreenidhi.microfin.core.identity.domain.UserRoleRepository;
import com.shreenidhi.microfin.core.masters.domain.Branch;
import com.shreenidhi.microfin.core.masters.domain.BranchRepository;
import com.shreenidhi.microfin.core.masters.domain.Region;
import com.shreenidhi.microfin.core.masters.domain.RegionRepository;
import com.shreenidhi.microfin.core.masters.domain.State;
import com.shreenidhi.microfin.core.masters.domain.StateRepository;
import com.shreenidhi.microfin.core.products.domain.LoanProduct;
import com.shreenidhi.microfin.core.products.domain.LoanProductRepository;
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
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanStatusHistoryRepository;
import com.shreenidhi.microfin.ledger.penalty.PenaltyPermissions;
import com.shreenidhi.microfin.ledger.penalty.PenaltyService;
import com.shreenidhi.microfin.ledger.penalty.api.WaiveRequestDto;
import com.shreenidhi.microfin.ledger.posting.CollectionPermissions;
import com.shreenidhi.microfin.ledger.posting.PostingService;
import com.shreenidhi.microfin.ledger.posting.ReceiptCommand;
import com.shreenidhi.microfin.ledger.posting.api.ReceiptResponse;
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
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.mysql.MySQLContainer;

/** Integration tests I1–I12 and I23 for {@link LoanStatusJob}, {@link LoanStatusListener}, and V18. */
@SpringBootTest
@Import({TestcontainersConfiguration.class, LoanStatusJobIntegrationTest.MutableClockConfig.class})
@ActiveProfiles("test")
@ExtendWith(OutputCaptureExtension.class)
class LoanStatusJobIntegrationTest {

    static class MutableClock extends Clock {
        private final AtomicReference<Instant> current =
            new AtomicReference<>(Instant.parse("2026-03-10T05:00:00Z"));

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
        MutableClock testStatusClock() {
            return new MutableClock();
        }
    }

    @Autowired MutableClock testClock;
    @Autowired LoanStatusJob loanStatusJob;
    @Autowired PostingService postingService;
    @Autowired PenaltyService penaltyService;
    @Autowired MySQLContainer mysqlContainer;
    @Autowired JdbcTemplate jdbc;
    @Autowired JobRunLogRepository jobRunLogRepository;
    @Autowired AuditLogRepository auditLogRepository;
    @Autowired PermissionRepository permissionRepository;
    @Autowired RoleRepository roleRepository;
    @Autowired RolePermissionRepository rolePermissionRepository;
    @Autowired UserRoleRepository userRoleRepository;
    @Autowired StateRepository stateRepository;
    @Autowired RegionRepository regionRepository;
    @Autowired BranchRepository branchRepository;
    @Autowired LoanProductRepository loanProductRepository;
    @Autowired BusinessLoanAccountRepository businessAccounts;
    @Autowired BusinessLoanInstallmentRepository businessInstallments;
    @Autowired BusinessLoanChargeRepository businessCharges;
    @Autowired BusinessLoanReceiptRepository businessReceipts;
    @Autowired BusinessLoanStatusHistoryRepository businessHistory;
    @Autowired GroupLoanAccountRepository groupAccounts;
    @Autowired GroupLoanInstallmentRepository groupInstallments;
    @Autowired GroupLoanStatusHistoryRepository groupHistory;

    private Branch branch;
    private Long businessProductId;
    private Long groupProductId;

    @BeforeEach
    void setUp() {
        testClock.setDate(LocalDate.of(2026, 3, 10));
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

    @Test // I1 & I2 & I3
    void jobMovesOverdueNpaSkipsRepeatRunAndKeepsNpaSticky() {
        LocalDate d = LocalDate.of(2026, 3, 10);
        testClock.setDate(d);

        BusinessLoanAccount overdueLoan = saveBusinessLoan("BL-I1-01", businessProductId, LoanStatus.ACTIVE, "100.00");
        saveBusinessInst(overdueLoan.getId(), 1, d.minusDays(1), "100.00", "0.00", InstallmentStatus.PENDING);

        BusinessLoanAccount npaLoan = saveBusinessLoan("BL-I2-01", businessProductId, LoanStatus.ACTIVE, "100.00");
        saveBusinessInst(npaLoan.getId(), 1, d.minusDays(90), "100.00", "0.00", InstallmentStatus.PENDING);

        loanStatusJob.run();

        BusinessLoanAccount reloadedOverdue = businessAccounts.findById(overdueLoan.getId()).orElseThrow();
        assertThat(reloadedOverdue.getStatus()).isEqualTo(LoanStatus.OVERDUE);
        assertThat(businessInstallments.findByLoanIdOrderBySeqNo(overdueLoan.getId()).get(0).getStatus())
            .isEqualTo(InstallmentStatus.OVERDUE);

        List<BusinessLoanStatusHistory> hist1 = businessHistory.findByLoanIdOrderByChangedAtDescIdDesc(overdueLoan.getId());
        assertThat(hist1).hasSize(1);
        assertThat(hist1.get(0).getChangedBy()).isEqualTo(SystemUser.ID);
        assertThat(hist1.get(0).getReason()).startsWith("DPD 1 (");

        List<AuditLog> audits = auditLogRepository.findAll().stream()
            .filter(a -> "loan_account".equals(a.getTableName()) && a.getAction() == AuditAction.STATUS)
            .toList();
        assertThat(audits).hasSize(2);

        JobRunLog log = jobRunLogRepository.findByJobNameAndRunDate(LoanStatusJob.JOB_NAME, d).orElseThrow();
        assertThat(log.getStatus()).isEqualTo(JobRunStatus.SUCCESS);
        assertThat(log.getRowsAffected()).isEqualTo(2);

        assertThat(businessAccounts.findById(npaLoan.getId()).orElseThrow().getStatus()).isEqualTo(LoanStatus.NPA);

        // I2: second run on same date is skipped by JobRunner
        loanStatusJob.run();
        assertThat(businessHistory.findByLoanIdOrderByChangedAtDescIdDesc(npaLoan.getId())).hasSize(1);

        // I3: next day, NPA loan with DPD 10 stays NPA and adds no history row
        testClock.setDate(d.plusDays(1));
        JobActor.set(SystemUser.ID);
        try {
            BusinessLoanInstallment npaInst = businessInstallments.findByLoanIdOrderBySeqNo(npaLoan.getId()).get(0);
            npaInst.setDueDate(d.plusDays(1).minusDays(10));
            businessInstallments.save(npaInst);
        } finally {
            JobActor.clear();
        }

        loanStatusJob.run();
        assertThat(businessAccounts.findById(npaLoan.getId()).orElseThrow().getStatus()).isEqualTo(LoanStatus.NPA);
        assertThat(businessHistory.findByLoanIdOrderByChangedAtDescIdDesc(npaLoan.getId())).hasSize(1);
    }

    @Test // I4
    void jobEvaluatesGroupLoanInSnGroup() {
        LocalDate d = LocalDate.of(2026, 3, 10);
        testClock.setDate(d);

        GroupLoanAccount groupLoan = saveGroupLoan("GL-I4-01", groupProductId, LoanStatus.ACTIVE, "200.00");
        saveGroupInst(groupLoan.getId(), 1, d.minusDays(8), "200.00", "0.00", InstallmentStatus.PENDING);

        loanStatusJob.run();

        assertThat(groupAccounts.findById(groupLoan.getId()).orElseThrow().getStatus()).isEqualTo(LoanStatus.OVERDUE);
        assertThat(groupHistory.findByLoanIdOrderByChangedAtDescIdDesc(groupLoan.getId())).hasSize(1);
    }

    @Test // I5
    void jobSkipsLoanWithMissingProductAndStillSucceedsForOthers() {
        LocalDate d = LocalDate.of(2026, 3, 10);
        testClock.setDate(d);

        BusinessLoanAccount bad = saveBusinessLoan("BL-I5-BAD", 999_999_999L, LoanStatus.ACTIVE, "100.00");
        saveBusinessInst(bad.getId(), 1, d.minusDays(2), "100.00", "0.00", InstallmentStatus.PENDING);

        BusinessLoanAccount good = saveBusinessLoan("BL-I5-GOOD", businessProductId, LoanStatus.ACTIVE, "100.00");
        saveBusinessInst(good.getId(), 1, d.minusDays(2), "100.00", "0.00", InstallmentStatus.PENDING);

        loanStatusJob.run();

        assertThat(businessAccounts.findById(bad.getId()).orElseThrow().getStatus()).isEqualTo(LoanStatus.ACTIVE);
        assertThat(businessAccounts.findById(good.getId()).orElseThrow().getStatus()).isEqualTo(LoanStatus.OVERDUE);
        JobRunLog log = jobRunLogRepository.findByJobNameAndRunDate(LoanStatusJob.JOB_NAME, d).orElseThrow();
        assertThat(log.getStatus()).isEqualTo(JobRunStatus.SUCCESS);
        assertThat(log.getRowsAffected()).isEqualTo(1);
    }

    @Test // I6 & I7
    void jobClosesZeroOutstandingLoanWithLastReceiptDateAndLogsDrift(CapturedOutput output) {
        LocalDate d = LocalDate.of(2026, 3, 10);
        testClock.setDate(d);

        BusinessLoanAccount zeroLoan = saveBusinessLoan("BL-I6-01", businessProductId, LoanStatus.ACTIVE, "0.00");
        saveBusinessInst(zeroLoan.getId(), 1, d.minusDays(5), "100.00", "100.00", InstallmentStatus.PAID);
        LocalDate receiptDate = LocalDate.of(2026, 3, 4);
        savePostedReceipt(zeroLoan.getId(), "RCP-I6-01", receiptDate, "100.00");

        // I7: wrong cached_outstanding on an open loan
        BusinessLoanAccount driftLoan = saveBusinessLoan("BL-I7-01", businessProductId, LoanStatus.ACTIVE, "999.00");
        saveBusinessInst(driftLoan.getId(), 1, d.plusDays(5), "100.00", "0.00", InstallmentStatus.PENDING);

        loanStatusJob.run();

        BusinessLoanAccount closed = businessAccounts.findById(zeroLoan.getId()).orElseThrow();
        assertThat(closed.getStatus()).isEqualTo(LoanStatus.CLOSED);
        assertThat(closed.getClosedOn()).isEqualTo(receiptDate);

        BusinessLoanAccount drifted = businessAccounts.findById(driftLoan.getId()).orElseThrow();
        assertThat(drifted.getCachedOutstanding()).isEqualByComparingTo("999.00");
        assertThat(output.getAll())
            .contains("cached_outstanding drift:")
            .contains(String.valueOf(driftLoan.getId()));
    }

    @Test // I8, I9, I10, I11
    void listenersHandleReceiptCloseArrearClearStickyNpaAndWaiverClose() {
        // A recorder other than the system user (id 1) and a back-dated receipt, so changed_by = recorder and
        // closed_on = receipt date cannot pass by accident (they would equal the system user / today otherwise).
        JdbcTemplate rootJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        createRecorder(rootJdbc);
        rootJdbc.update("UPDATE sn_core.loan_product SET backdate_limit_days = 3 WHERE id = ?", businessProductId);
        try {
            runListenerScenarios();
        } finally {
            rootJdbc.update("UPDATE sn_core.loan_product SET backdate_limit_days = 0 WHERE id = ?", businessProductId);
            dropRecorder(rootJdbc);
        }
    }

    private static final long RECORDER_ID = 9_011L;

    private void createRecorder(JdbcTemplate rootJdbc) {
        dropRecorder(rootJdbc);
        rootJdbc.update("INSERT INTO sn_core.user_login (id, username, password_hash, must_reset_password, active,"
            + " created_at, created_by) VALUES (?, 't11.recorder', '!', 0, 1, CURRENT_TIMESTAMP(3), 1)", RECORDER_ID);
        rootJdbc.update("INSERT INTO sn_core.users (id, login_id, first_name, last_name, active, created_at, created_by)"
            + " VALUES (?, ?, 'Test', 'Recorder', 1, CURRENT_TIMESTAMP(3), 1)", RECORDER_ID, RECORDER_ID);
        rootJdbc.update("INSERT INTO sn_core.user_role (user_id, role_id, created_at, created_by)"
            + " SELECT ?, id, CURRENT_TIMESTAMP(3), 1 FROM sn_core.roles WHERE code = 'ADMIN'", RECORDER_ID);
    }

    private void dropRecorder(JdbcTemplate rootJdbc) {
        rootJdbc.update("DELETE FROM sn_core.user_role WHERE user_id = ?", RECORDER_ID);
        rootJdbc.update("DELETE FROM sn_core.users WHERE id = ?", RECORDER_ID);
        rootJdbc.update("DELETE FROM sn_core.user_login WHERE id = ?", RECORDER_ID);
    }

    private void runListenerScenarios() {
        LocalDate d = LocalDate.of(2026, 3, 10);
        testClock.setDate(d);
        CurrentUser collector = new CurrentUser(
            RECORDER_ID, "t11.recorder", "Test Recorder", LoanType.BUSINESS,
            Set.of(branch.getId()),
            Map.of(
                CollectionPermissions.COLLECTION_RECORD, DataScope.ALL,
                CollectionPermissions.COLLECTION_BACKDATE, DataScope.ALL,
                PenaltyPermissions.PENALTY_WAIVE, DataScope.ALL
            )
        );

        // I8: back-dated receipt paying full outstanding closes loan with closed_on = receiptDate
        BusinessLoanAccount fullPayLoan = saveBusinessLoan("BL-I8-01", businessProductId, LoanStatus.OVERDUE, "100.00");
        saveBusinessInst(fullPayLoan.getId(), 1, d.minusDays(3), "100.00", "0.00", InstallmentStatus.OVERDUE);
        LocalDate backDated = d.minusDays(2);
        JobActor.set(RECORDER_ID);
        try {
            postingService.postReceipt(
                new ReceiptCommand(fullPayLoan.getId(), "req-i8-" + UUID.randomUUID(),
                    new BigDecimal("100.00"), "CASH", null, false, backDated, "Collected on field visit",
                    RECORDER_ID, null, null),
                collector
            );
        } finally {
            JobActor.clear();
        }
        BusinessLoanAccount closed = businessAccounts.findById(fullPayLoan.getId()).orElseThrow();
        assertThat(closed.getStatus()).isEqualTo(LoanStatus.CLOSED);
        assertThat(closed.getClosedOn()).isEqualTo(backDated);
        List<BusinessLoanStatusHistory> hist8 = businessHistory.findByLoanIdOrderByChangedAtDescIdDesc(fullPayLoan.getId());
        assertThat(hist8.get(0).getChangedBy()).isEqualTo(RECORDER_ID);
        assertThat(hist8.get(0).getReason()).startsWith("Fully paid by receipt ");

        // I9: receipt clearing arrears of OVERDUE loan with future instalment -> ACTIVE
        BusinessLoanAccount arrearLoan = saveBusinessLoan("BL-I9-01", businessProductId, LoanStatus.OVERDUE, "200.00");
        saveBusinessInst(arrearLoan.getId(), 1, d.minusDays(3), "100.00", "0.00", InstallmentStatus.OVERDUE);
        saveBusinessInst(arrearLoan.getId(), 2, d.plusDays(10), "100.00", "0.00", InstallmentStatus.PENDING);
        ReceiptResponse i9Receipt;
        JobActor.set(RECORDER_ID);
        try {
            i9Receipt = postingService.postReceipt(
                new ReceiptCommand(arrearLoan.getId(), "req-i9-" + UUID.randomUUID(),
                    new BigDecimal("100.00"), "CASH", null, false, d, null, RECORDER_ID, null, null),
                collector
            );
        } finally {
            JobActor.clear();
        }
        assertThat(businessAccounts.findById(arrearLoan.getId()).orElseThrow().getStatus()).isEqualTo(LoanStatus.ACTIVE);
        BusinessLoanStatusHistory hist9 =
            businessHistory.findByLoanIdOrderByChangedAtDescIdDesc(arrearLoan.getId()).get(0);
        assertThat(hist9.getReason()).contains(i9Receipt.receiptNumber());
        assertThat(hist9.getChangedBy()).isEqualTo(RECORDER_ID);

        // I10: receipt on NPA loan clearing part of arrears -> stays NPA
        BusinessLoanAccount npaLoan = saveBusinessLoan("BL-I10-01", businessProductId, LoanStatus.NPA, "200.00");
        saveBusinessInst(npaLoan.getId(), 1, d.minusDays(95), "100.00", "0.00", InstallmentStatus.OVERDUE);
        saveBusinessInst(npaLoan.getId(), 2, d.minusDays(65), "100.00", "0.00", InstallmentStatus.OVERDUE);
        JobActor.set(RECORDER_ID);
        try {
            postingService.postReceipt(
                new ReceiptCommand(npaLoan.getId(), "req-i10-" + UUID.randomUUID(),
                    new BigDecimal("100.00"), "CASH", null, false, d, null, RECORDER_ID, null, null),
                collector
            );
        } finally {
            JobActor.clear();
        }
        assertThat(businessAccounts.findById(npaLoan.getId()).orElseThrow().getStatus()).isEqualTo(LoanStatus.NPA);

        // I11: waive last penalty of fully paid loan -> CLOSED
        Role adminRole = roleRepository.findByCode("ADMIN").orElseThrow();
        if (jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.user_role WHERE user_id = 1 AND role_id = ?",
            Integer.class, adminRole.getId()) == 0) {
            JobActor.set(SystemUser.ID);
            try {
                UserRole ur = new UserRole();
                ur.setUserId(1L);
                ur.setRoleId(adminRole.getId());
                userRoleRepository.saveAndFlush(ur);
            } finally {
                JobActor.clear();
            }
        }
        BusinessLoanAccount penaltyLoan = saveBusinessLoan("BL-I11-01", businessProductId, LoanStatus.ACTIVE, "50.00");
        saveBusinessInst(penaltyLoan.getId(), 1, d.minusDays(5), "100.00", "100.00", InstallmentStatus.PAID);
        BusinessLoanCharge penalty = savePenaltyCharge(penaltyLoan.getId(), d.minusDays(1), "50.00");
        JobActor.set(RECORDER_ID);
        try {
            penaltyService.waive(LoanType.BUSINESS, penaltyLoan.getId(), penalty.getId(),
                new WaiveRequestDto("Goodwill waiver for closure"), collector);
        } finally {
            JobActor.clear();
        }
        BusinessLoanAccount waivedClosed = businessAccounts.findById(penaltyLoan.getId()).orElseThrow();
        assertThat(waivedClosed.getStatus()).isEqualTo(LoanStatus.CLOSED);
        assertThat(waivedClosed.getClosedOn()).isEqualTo(d);
        BusinessLoanStatusHistory hist11 =
            businessHistory.findByLoanIdOrderByChangedAtDescIdDesc(penaltyLoan.getId()).get(0);
        assertThat(hist11.getChangedBy()).isEqualTo(RECORDER_ID);
        assertThat(hist11.getReason()).isEqualTo("Fully paid after penalty waiver");
    }

    @Test // I12
    void listenerFailureRollsBackReceiptTransaction() {
        LocalDate d = LocalDate.of(2026, 3, 10);
        testClock.setDate(d);
        CurrentUser collector = new CurrentUser(
            1L, "admin", "Admin", LoanType.BUSINESS,
            Set.of(branch.getId()),
            Map.of(CollectionPermissions.COLLECTION_RECORD, DataScope.ALL)
        );
        BusinessLoanAccount badProductLoan = saveBusinessLoan("BL-I12-01", 999_999_999L, LoanStatus.OVERDUE, "100.00");
        saveBusinessInst(badProductLoan.getId(), 1, d.minusDays(2), "100.00", "0.00", InstallmentStatus.OVERDUE);

        JobActor.set(1L);
        try {
            assertThatThrownBy(() -> postingService.postReceipt(
                new ReceiptCommand(badProductLoan.getId(), "req-i12-" + UUID.randomUUID(),
                    new BigDecimal("100.00"), "CASH", null, false, d, null, 1L, null, null),
                collector
            )).isInstanceOf(RuntimeException.class);
        } finally {
            JobActor.clear();
        }

        assertThat(businessReceipts.findByLoanIdOrderByReceiptDateAscIdAsc(badProductLoan.getId())).isEmpty();
        assertThat(jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_business.loan_allocation", Integer.class)).isZero(); // table emptied in setUp
        assertThat(jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_business.journal_entry WHERE loan_id = ?",
            Integer.class, badProductLoan.getId())).isZero();
        assertThat(businessAccounts.findById(badProductLoan.getId()).orElseThrow().getStatus())
            .isEqualTo(LoanStatus.OVERDUE);
    }

    @Test // I23
    void v18PermissionsAdminGrantsAndMenuItemPresentOnceAndRerunSafe() {
        // Re-run the migration body: NOT EXISTS guards keep every row single
        new ResourceDatabasePopulator(new ClassPathResource(
            "db/migration/V18__T-11_loan_status_write_off_permissions.sql"))
            .execute(TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer).getDataSource());
        assertThat(jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.permission WHERE code IN ('loan.status.view', 'loan.write_off')",
            Integer.class)).isEqualTo(2);

        Permission view = permissionRepository.findByCode(LoanStatusPermissions.LOAN_STATUS_VIEW).orElseThrow();
        Permission writeOff = permissionRepository.findByCode(LoanStatusPermissions.LOAN_WRITE_OFF).orElseThrow();
        assertThat(view.getKind()).isEqualTo(PermissionKind.SCREEN);
        assertThat(writeOff.getKind()).isEqualTo(PermissionKind.BUTTON);
        assertThat(writeOff.getParentId()).isEqualTo(view.getId());

        Role admin = roleRepository.findByCode("ADMIN").orElseThrow();
        Integer grantCount = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.role_permission WHERE role_id = ? AND permission_id IN (?, ?)",
            Integer.class, admin.getId(), view.getId(), writeOff.getId()
        );
        assertThat(grantCount).isEqualTo(2);

        Integer menuCount = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.menu_item WHERE item_key = 'loan-status' AND path = '/app/loans/status'",
            Integer.class
        );
        assertThat(menuCount).isEqualTo(1);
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
        rootJdbc.update("DELETE FROM sn_core.job_run_log WHERE job_name = 'loan-status'");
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

    private BusinessLoanAccount saveBusinessLoan(
        String number, Long productId, LoanStatus status, String cachedOutstanding
    ) {
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        long borrowerId = TestCustomers.insert(migrateJdbc, branch.getId());
        BusinessLoanAccount a = new BusinessLoanAccount();
        a.setApplicationId(TestBusinessApplications.insert(migrateJdbc, borrowerId, branch.getId()));
        a.setLoanNumber(number);
        a.setBorrowerId(borrowerId);
        a.setBranchId(branch.getId());
        a.setProductId(productId);
        a.setPrincipal(new BigDecimal("100.00"));
        a.setInterestRate(new BigDecimal("12.0000"));
        a.setRateBasis(RateBasis.ANNUAL);
        a.setInterestMethod(InterestMethod.FLAT);
        a.setTenureMonths(1);
        a.setRepaymentFrequency(RepaymentFrequency.MONTHLY);
        a.setTotalInterest(BigDecimal.ZERO);
        a.setTotalReceivable(new BigDecimal("100.00"));
        a.setInstalmentAmount(new BigDecimal("100.00"));
        a.setInstalmentCount(1);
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

    private BusinessLoanInstallment saveBusinessInst(
        Long loanId, int seq, LocalDate dueDate, String amountDue, String paid, InstallmentStatus status
    ) {
        BusinessLoanInstallment i = new BusinessLoanInstallment();
        i.setLoanId(loanId);
        i.setSeqNo(seq);
        i.setDueDate(dueDate);
        i.setPrincipalDue(new BigDecimal(amountDue));
        i.setInterestDue(BigDecimal.ZERO);
        i.setAmountDue(new BigDecimal(amountDue));
        i.setPaidAmount(new BigDecimal(paid));
        i.setStatus(status);
        JobActor.set(SystemUser.ID);
        try {
            return businessInstallments.save(i);
        } finally {
            JobActor.clear();
        }
    }

    private GroupLoanAccount saveGroupLoan(
        String number, Long productId, LoanStatus status, String cachedOutstanding
    ) {
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        long memberId = TestGroupApplications.insertMember(migrateJdbc, branch.getId());
        GroupLoanAccount a = new GroupLoanAccount();
        a.setApplicationId(TestGroupApplications.insert(migrateJdbc, memberId, branch.getId(), productId));
        a.setLoanNumber(number);
        a.setBorrowerId(memberId);
        a.setBranchId(branch.getId());
        a.setProductId(productId);
        a.setPrincipal(new BigDecimal("200.00"));
        a.setInterestRate(new BigDecimal("12.0000"));
        a.setRateBasis(RateBasis.ANNUAL);
        a.setInterestMethod(InterestMethod.FLAT);
        a.setTenureMonths(1);
        a.setRepaymentFrequency(RepaymentFrequency.WEEKLY);
        a.setTotalInterest(BigDecimal.ZERO);
        a.setTotalReceivable(new BigDecimal("200.00"));
        a.setInstalmentAmount(new BigDecimal("200.00"));
        a.setInstalmentCount(1);
        a.setDisbursedOn(LocalDate.of(2026, 1, 1));
        a.setStartDate(LocalDate.of(2026, 1, 1));
        a.setEndDate(LocalDate.of(2026, 6, 1));
        a.setStatus(status);
        a.setStatusChangedAt(LocalDateTime.of(2026, 1, 1, 9, 0));
        a.setCachedOutstanding(new BigDecimal(cachedOutstanding));
        JobActor.set(SystemUser.ID);
        try {
            return groupAccounts.save(a);
        } finally {
            JobActor.clear();
        }
    }

    private GroupLoanInstallment saveGroupInst(
        Long loanId, int seq, LocalDate dueDate, String amountDue, String paid, InstallmentStatus status
    ) {
        GroupLoanInstallment i = new GroupLoanInstallment();
        i.setLoanId(loanId);
        i.setSeqNo(seq);
        i.setDueDate(dueDate);
        i.setPrincipalDue(new BigDecimal(amountDue));
        i.setInterestDue(BigDecimal.ZERO);
        i.setAmountDue(new BigDecimal(amountDue));
        i.setPaidAmount(new BigDecimal(paid));
        i.setStatus(status);
        JobActor.set(SystemUser.ID);
        try {
            return groupInstallments.save(i);
        } finally {
            JobActor.clear();
        }
    }

    private void savePostedReceipt(Long loanId, String receiptNumber, LocalDate receiptDate, String amount) {
        BusinessLoanReceipt r = new BusinessLoanReceipt();
        r.setLoanId(loanId);
        r.setReceiptNumber(receiptNumber);
        r.setReceiptDate(receiptDate);
        r.setAmount(new BigDecimal(amount));
        r.setMode(PaymentMode.CASH);
        r.setCollectedBy(1L);
        r.setRecordedBy(1L);
        r.setRequestId("req-" + UUID.randomUUID());
        r.setStatus(ReceiptStatus.POSTED);
        r.setRecordedAt(receiptDate.atTime(10, 0));
        r.setInstalmentDueAfter(BigDecimal.ZERO);
        r.setChargesDueAfter(BigDecimal.ZERO);
        r.setOutstandingAfter(BigDecimal.ZERO);
        JobActor.set(SystemUser.ID);
        try {
            businessReceipts.save(r);
        } finally {
            JobActor.clear();
        }
    }

    private BusinessLoanCharge savePenaltyCharge(Long loanId, LocalDate chargedOn, String amount) {
        BusinessLoanCharge c = new BusinessLoanCharge();
        c.setLoanId(loanId);
        c.setChargeType(ChargeType.PENALTY);
        c.setAmount(new BigDecimal(amount));
        c.setChargedOn(chargedOn);
        c.setPeriodKey(chargedOn.toString());
        c.setReason("Test penalty");
        JobActor.set(SystemUser.ID);
        try {
            return businessCharges.save(c);
        } finally {
            JobActor.clear();
        }
    }
}
