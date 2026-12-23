package com.shreenidhi.microfin.ledger.reversal;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.business.applications.TestBusinessApplications;
import com.shreenidhi.microfin.business.customers.TestCustomers;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.security.AccessAuthentications;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.CurrentUser;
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
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.domain.InterestMethod;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import com.shreenidhi.microfin.ledger.domain.RepaymentFrequency;
import com.shreenidhi.microfin.ledger.domain.ReversalKind;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanReceiptRepository;
import com.shreenidhi.microfin.ledger.journal.JournalService;
import com.shreenidhi.microfin.ledger.posting.CollectionPermissions;
import com.shreenidhi.microfin.ledger.posting.PostingService;
import com.shreenidhi.microfin.ledger.posting.PostingSupport;
import com.shreenidhi.microfin.ledger.posting.ReceiptCommand;
import com.shreenidhi.microfin.ledger.posting.api.ReceiptResponse;
import com.shreenidhi.microfin.ledger.reversal.api.ReversalRequestDto;
import com.shreenidhi.microfin.ledger.reversal.api.ReversalRow;
import com.shreenidhi.microfin.ledger.schedule.ScheduleRequest;
import com.shreenidhi.microfin.ledger.schedule.ScheduleResult;
import com.shreenidhi.microfin.ledger.schedule.ScheduleService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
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
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.mysql.MySQLContainer;

/** Concurrency integration test I13 for {@link ReversalService#approve}. */
@SpringBootTest
@Import({TestcontainersConfiguration.class, ReversalConcurrencyIntegrationTest.FixedClockConfig.class})
@ActiveProfiles("test")
class ReversalConcurrencyIntegrationTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock fixedReversalConcurrencyClock() {
            return Clock.fixed(Instant.parse("2026-02-20T05:00:00Z"), AppTime.IST);
        }
    }

    private static final LocalDate DISBURSED_ON = LocalDate.of(2026, 1, 15);

    @Autowired MySQLContainer mysqlContainer;
    @Autowired ReversalService reversalService;
    @Autowired PostingService postingService;
    @Autowired ScheduleService scheduleService;
    @Autowired JournalService journalService;
    @Autowired LoanProductRepository loanProductRepository;
    @Autowired StateRepository stateRepository;
    @Autowired RegionRepository regionRepository;
    @Autowired BranchRepository branchRepository;
    @Autowired UserLoginRepository userLoginRepository;
    @Autowired UserRepository userRepository;
    @Autowired UserBranchRepository userBranchRepository;
    @Autowired BusinessLoanAccountRepository bizAccountRepo;
    @Autowired BusinessLoanReceiptRepository bizReceiptRepo;
    @Autowired LedgerRepositories ledgerRepositories;
    @Autowired TransactionTemplate transactionTemplate;

    private Long branchId;
    private Long makerId;
    private Long checker1Id;
    private Long checker2Id;
    private Long loanId;

    @BeforeEach
    void setUp() {
        JobActor.set(SystemUser.ID);
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        for (String schema : List.of("sn_business", "sn_group")) {
            migrateJdbc.update("DELETE FROM " + schema + ".receipt_reversal_request");
            migrateJdbc.update("DELETE FROM " + schema + ".journal_line");
            migrateJdbc.update("DELETE FROM " + schema + ".journal_entry WHERE reversal_of_entry_id IS NOT NULL");
            migrateJdbc.update("DELETE FROM " + schema + ".journal_entry");
            migrateJdbc.update("DELETE FROM " + schema + ".loan_allocation");
            migrateJdbc.update("DELETE FROM " + schema + ".loan_receipt WHERE reverses_receipt_id IS NOT NULL");
            migrateJdbc.update("DELETE FROM " + schema + ".loan_receipt");
            migrateJdbc.update("DELETE FROM " + schema + ".cash_handover");
            migrateJdbc.update("DELETE FROM " + schema + ".loan_charge WHERE reverses_charge_id IS NOT NULL");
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
        migrateJdbc.update("DELETE FROM sn_core.audit_log");
        migrateJdbc.update("DELETE FROM sn_core.number_sequence");
        migrateJdbc.update("DELETE FROM sn_core.user_branch");
        migrateJdbc.update("DELETE FROM sn_core.users WHERE id > 1");
        migrateJdbc.update("DELETE FROM sn_core.user_login WHERE id > 1");
        migrateJdbc.update("DELETE FROM sn_core.branch");
        migrateJdbc.update("DELETE FROM sn_core.region");
        migrateJdbc.update("DELETE FROM sn_core.state");

        State s = new State();
        s.setCode("KA");
        s.setName("Karnataka");
        s.setActive(true);
        s = stateRepository.save(s);

        Region r = new Region();
        r.setStateId(s.getId());
        r.setCode("BLR");
        r.setName("Bengaluru");
        r.setActive(true);
        r = regionRepository.save(r);

        Branch b = new Branch();
        b.setRegionId(r.getId());
        b.setCode("B001");
        b.setName("Main");
        b.setLoanType(RoleLoanType.BOTH);
        b.setActive(true);
        branchId = branchRepository.save(b).getId();

        makerId = createUser("Maker", "maker-conc@example.test");
        checker1Id = createUser("Checker1", "c1-conc@example.test");
        checker2Id = createUser("Checker2", "c2-conc@example.test");

        Long blStdId = loanProductRepository.findByLoanTypeAndActiveTrueOrderByNameAsc(LoanType.BUSINESS).stream()
            .filter(p -> "BL-STD".equals(p.getCode()))
            .findFirst().orElseThrow().getId();

        ScheduleRequest req = new ScheduleRequest(
            new BigDecimal("10000.00"), new BigDecimal("1.5"), RateBasis.MONTHLY,
            InterestMethod.FLAT, 12, RepaymentFrequency.DAILY,
            DISBURSED_ON, null, false, false, d -> false);

        long borrowerId = TestCustomers.insert(migrateJdbc, branchId);
        BusinessLoanAccount loan = new BusinessLoanAccount();
        loan.setApplicationId(TestBusinessApplications.insert(migrateJdbc, borrowerId, branchId, blStdId));
        loan.setLoanNumber("BL-CONC-1");
        loan.setBorrowerId(borrowerId);
        loan.setBranchId(branchId);
        loan.setProductId(blStdId);
        loan.setPrincipal(new BigDecimal("10000.00"));
        loan.setInterestRate(new BigDecimal("1.5000"));
        loan.setRateBasis(RateBasis.MONTHLY);
        loan.setTenureMonths(12);
        loan.setRepaymentFrequency(RepaymentFrequency.DAILY);
        loan.setTotalInterest(new BigDecimal("1800.00"));
        loan.setTotalReceivable(new BigDecimal("11800.00"));
        loan.setInstalmentAmount(new BigDecimal("32.33"));
        loan.setInstalmentCount(365);
        loan.setDisbursedOn(DISBURSED_ON);
        loan.setStartDate(LocalDate.of(2026, 1, 16));
        loan.setEndDate(LocalDate.of(2027, 1, 15));
        loan.setStatus(LoanStatus.ACTIVE);
        loan.setStatusChangedAt(LocalDateTime.of(2026, 1, 15, 10, 0));
        loan.setCachedOutstanding(new BigDecimal("11800.00"));
        loan = bizAccountRepo.saveAndFlush(loan);
        loanId = loan.getId();

        scheduleService.write(LoanType.BUSINESS, loanId, req);
        transactionTemplate.executeWithoutResult(status ->
            journalService.postDisbursement(
                LoanType.BUSINESS, loanId, new BigDecimal("10000.00"),
                new BigDecimal("1800.00"), PaymentMode.CASH, DISBURSED_ON, "DISB-CONC"));
    }

    @AfterEach
    void tearDown() {
        JobActor.clear();
    }

    @Test // I13
    void twoCheckersAndParallelReceiptWithReversal() throws Exception {
        CurrentUser maker = new CurrentUser(
            makerId, "maker", "Maker", LoanType.BUSINESS, Set.of(branchId),
            Map.of(
                CollectionPermissions.COLLECTION_RECORD, DataScope.ALL,
                ReversalPermissions.COLLECTION_REVERSAL_REQUEST, DataScope.ALL));
        ReceiptResponse r1 = postingService.postReceipt(new ReceiptCommand(
            loanId, UUID.randomUUID().toString(), new BigDecimal("500.00"), "CASH", null,
            false, null, null, makerId, null, null), maker);
        ReversalRow req1 = reversalService.request(
            r1.id(), new ReversalRequestDto(ReversalKind.CORRECTION, "Parallel approve test"), maker);

        CurrentUser c1 = new CurrentUser(checker1Id, "c1", "C1", LoanType.BUSINESS, Set.of(branchId),
            Map.of(ReversalPermissions.COLLECTION_REVERSAL_APPROVE, DataScope.ALL));
        CurrentUser c2 = new CurrentUser(checker2Id, "c2", "C2", LoanType.BUSINESS, Set.of(branchId),
            Map.of(ReversalPermissions.COLLECTION_REVERSAL_APPROVE, DataScope.ALL));

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch gate = new CountDownLatch(1);
            Callable<Object> task1 = () -> {
                gate.await();
                setAuth(c1);
                try {
                    return reversalService.approve(req1.id(), "c1", c1);
                } catch (ConflictException ex) {
                    return ex.getCode();
                } finally {
                    SecurityContextHolder.clearContext();
                }
            };
            Callable<Object> task2 = () -> {
                gate.await();
                setAuth(c2);
                try {
                    return reversalService.approve(req1.id(), "c2", c2);
                } catch (ConflictException ex) {
                    return ex.getCode();
                } finally {
                    SecurityContextHolder.clearContext();
                }
            };
            Future<Object> f1 = pool.submit(task1);
            Future<Object> f2 = pool.submit(task2);
            gate.countDown();

            Object o1 = f1.get();
            Object o2 = f2.get();
            assertThat(List.of(o1 instanceof ReversalRow, o2 instanceof ReversalRow))
                .containsExactlyInAnyOrder(true, false);
            assertThat(List.of(o1, o2)).contains("REVERSAL_NOT_PENDING");

            ReceiptResponse r2 = postingService.postReceipt(new ReceiptCommand(
                loanId, UUID.randomUUID().toString(), new BigDecimal("300.00"), "CASH", null,
                false, null, null, makerId, null, null), maker);
            ReversalRow req2 = reversalService.request(
                r2.id(), new ReversalRequestDto(ReversalKind.CORRECTION, "Parallel receipt and reversal"), maker);

            CountDownLatch gate2 = new CountDownLatch(1);
            Future<ReceiptResponse> postF = pool.submit(() -> {
                gate2.await();
                setAuth(maker);
                try {
                    return postingService.postReceipt(new ReceiptCommand(
                        loanId, UUID.randomUUID().toString(), new BigDecimal("200.00"), "CASH", null,
                        false, null, null, makerId, null, null), maker);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });
            Future<ReversalRow> revF = pool.submit(() -> {
                gate2.await();
                setAuth(c1);
                try {
                    return reversalService.approve(req2.id(), "ok", c1);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            });
            gate2.countDown();
            assertThat(postF.get().amount()).isEqualByComparingTo("200.00");
            assertThat(revF.get().status().name()).isEqualTo("APPROVED");

            var receipts = bizReceiptRepo.findByLoanIdOrderByReceiptDateAscIdAsc(loanId);
            assertThat(receipts.stream().filter(r -> r1.id().equals(r.getReversesReceiptId()))).hasSize(1);
            assertThat(receipts.stream().filter(r -> r2.id().equals(r.getReversesReceiptId()))).hasSize(1);
            BusinessLoanAccount finalLoan = bizAccountRepo.findById(loanId).orElseThrow();
            BigDecimal computedOutstanding = PostingSupport.computeCurrentDues(
                ledgerRepositories.forType(LoanType.BUSINESS), loanId, LocalDate.of(2026, 2, 20)).maxCollectible();
            assertThat(finalLoan.getCachedOutstanding()).isEqualByComparingTo(computedOutstanding);
        } finally {
            pool.shutdownNow();
        }
    }

    private static void setAuth(CurrentUser user) {
        SecurityContextHolder.getContext().setAuthentication(
            AccessAuthentications.from(
                new AccessClaims(user.userId(), user.loanType(), user.branchIds(), user.grants()),
                user.username(),
                user.displayName()));
    }

    private Long createUser(String name, String email) {
        UserLogin login = new UserLogin();
        login.setUsername(email);
        login.setPasswordHash("$2a$10$dummyhashfordevtestingonly00000000000000000000000000");
        login.setMustResetPassword(false);
        login.setActive(true);
        login = userLoginRepository.saveAndFlush(login);

        User user = new User();
        user.setLoginId(login.getId());
        user.setFirstName(name);
        user.setLastName("Test");
        user.setActive(true);
        user = userRepository.saveAndFlush(user);

        UserBranch ub = new UserBranch();
        ub.setUserId(user.getId());
        ub.setBranchId(branchId);
        ub.setPrimaryBranch(true);
        userBranchRepository.saveAndFlush(ub);
        return user.getId();
    }
}
