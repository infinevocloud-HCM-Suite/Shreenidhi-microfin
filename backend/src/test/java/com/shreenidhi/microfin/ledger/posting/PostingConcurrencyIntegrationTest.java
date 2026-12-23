package com.shreenidhi.microfin.ledger.posting;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.business.applications.TestBusinessApplications;
import com.shreenidhi.microfin.business.customers.TestCustomers;
import com.shreenidhi.microfin.common.LoanType;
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
import com.shreenidhi.microfin.ledger.domain.InterestMethod;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import com.shreenidhi.microfin.ledger.domain.RepaymentFrequency;
import com.shreenidhi.microfin.core.products.domain.LoanProductRepository;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallment;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanReceipt;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanReceiptRepository;
import com.shreenidhi.microfin.ledger.posting.api.ReceiptResponse;
import com.shreenidhi.microfin.ledger.schedule.ScheduleRequest;
import com.shreenidhi.microfin.ledger.schedule.ScheduleService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.mysql.MySQLContainer;

/** Concurrency integration tests I12 and I13 for {@link PostingService#postReceipt}. */
@SpringBootTest
@Import({TestcontainersConfiguration.class, PostingConcurrencyIntegrationTest.FixedClockConfig.class})
@ActiveProfiles("test")
class PostingConcurrencyIntegrationTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock fixedConcurrencyClock() {
            return Clock.fixed(Instant.parse("2026-02-20T05:00:00Z"), AppTime.IST);
        }
    }

    @Autowired MySQLContainer mysqlContainer;
    @Autowired PostingService postingService;
    @Autowired ScheduleService scheduleService;
    @Autowired StateRepository stateRepository;
    @Autowired RegionRepository regionRepository;
    @Autowired BranchRepository branchRepository;
    @Autowired UserLoginRepository userLoginRepository;
    @Autowired UserRepository userRepository;
    @Autowired UserBranchRepository userBranchRepository;
    @Autowired LoanProductRepository loanProductRepository;
    @Autowired BusinessLoanAccountRepository businessAccounts;
    @Autowired BusinessLoanInstallmentRepository businessInstallments;
    @Autowired BusinessLoanReceiptRepository businessReceipts;

    private Branch branch;
    private CurrentUser actor;
    private BusinessLoanAccount loan;

    @BeforeEach
    void setUp() {
        cleanAll();
        JobActor.set(SystemUser.ID);

        State state = new State();
        state.setCode("KA");
        state.setName("Karnataka");
        state = stateRepository.saveAndFlush(state);

        Region region = new Region();
        region.setStateId(state.getId());
        region.setCode("BLR");
        region.setName("Bengaluru");
        region = regionRepository.saveAndFlush(region);

        branch = new Branch();
        branch.setRegionId(region.getId());
        branch.setCode("B001");
        branch.setName("Main");
        branch.setLoanType(RoleLoanType.BOTH);
        branch = branchRepository.saveAndFlush(branch);

        UserLogin login = new UserLogin();
        login.setUsername("t08.conc");
        login.setPasswordHash("$2a$10$dummyhashfordevtestingonly00000000000000000000000000");
        login.setMustResetPassword(false);
        login.setActive(true);
        login = userLoginRepository.saveAndFlush(login);

        User user = new User();
        user.setLoginId(login.getId());
        user.setFirstName("Conc");
        user.setLastName("Agent");
        user.setActive(true);
        user = userRepository.saveAndFlush(user);

        UserBranch ub = new UserBranch();
        ub.setUserId(user.getId());
        ub.setBranchId(branch.getId());
        ub.setPrimaryBranch(true);
        userBranchRepository.saveAndFlush(ub);

        actor = new CurrentUser(
            user.getId(), "t08.conc", "Conc Agent", LoanType.BUSINESS,
            Set.of(branch.getId()),
            Map.of(CollectionPermissions.COLLECTION_RECORD, DataScope.ALL));

        Long productId = loanProductRepository.findByLoanTypeAndActiveTrueOrderByNameAsc(LoanType.BUSINESS).stream()
            .filter(p -> "BL-STD".equals(p.getCode()))
            .findFirst().orElseThrow().getId();

        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        long borrowerId = TestCustomers.insert(migrateJdbc, branch.getId());
        loan = new BusinessLoanAccount();
        loan.setApplicationId(TestBusinessApplications.insert(migrateJdbc, borrowerId, branch.getId(), productId));
        loan.setLoanNumber("B001/25-26/00201");
        loan.setBorrowerId(borrowerId);
        loan.setBranchId(branch.getId());
        loan.setProductId(productId);
        loan.setPrincipal(new BigDecimal("10000.00"));
        loan.setInterestRate(new BigDecimal("1.5000"));
        accountRateSetup(loan);
        loan = businessAccounts.saveAndFlush(loan);

        scheduleService.write(LoanType.BUSINESS, loan.getId(), new ScheduleRequest(
            new BigDecimal("10000.00"), new BigDecimal("1.5"), RateBasis.MONTHLY, InterestMethod.FLAT,
            12, RepaymentFrequency.DAILY, LocalDate.of(2026, 1, 15), null, false, false, d -> false));
    }

    @AfterEach
    void tearDown() {
        JobActor.clear();
        SecurityContextHolder.clearContext();
        cleanAll();
    }

    private void cleanAll() {
        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        for (String schema : List.of("sn_business", "sn_group")) {
            jdbc.update("DELETE FROM " + schema + ".journal_line");
            jdbc.update("DELETE FROM " + schema + ".journal_entry");
            jdbc.update("DELETE FROM " + schema + ".loan_allocation");
            jdbc.update("DELETE FROM " + schema + ".loan_receipt");
            jdbc.update("DELETE FROM " + schema + ".cash_handover");
            jdbc.update("DELETE FROM " + schema + ".loan_charge");
            jdbc.update("DELETE FROM " + schema + ".loan_installment");
            jdbc.update("DELETE FROM " + schema + ".loan_status_history");
            jdbc.update("DELETE FROM " + schema + ".loan_account");
        }
        jdbc.update("DELETE FROM sn_business.application_file");
        jdbc.update("DELETE FROM sn_business.guarantor");
        jdbc.update("DELETE FROM sn_business.guarantor_lock");
        jdbc.update("DELETE FROM sn_business.loan_application");
        jdbc.update("DELETE FROM sn_business.customer_file");
        jdbc.update("DELETE FROM sn_business.customer");
        jdbc.update("DELETE FROM sn_core.audit_log");
        jdbc.update("DELETE FROM sn_core.number_sequence");
        jdbc.update("DELETE FROM sn_core.user_branch");
        jdbc.update("DELETE FROM sn_core.users WHERE id > 1");
        jdbc.update("DELETE FROM sn_core.user_login WHERE id > 1");
        jdbc.update("DELETE FROM sn_core.branch");
        jdbc.update("DELETE FROM sn_core.region");
        jdbc.update("DELETE FROM sn_core.state");
    }

    @Test // I12
    void eightConcurrentDistinctReceiptsPostSequentiallyWithExactPaidSum() throws Exception {
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch gate = new CountDownLatch(1);
        List<Future<ReceiptResponse>> futures = new ArrayList<>();

        for (int t = 0; t < threads; t++) {
            final int idx = t;
            Callable<ReceiptResponse> task = () -> {
                SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken(actor, "n/a", Set.of()));
                try {
                    gate.await();
                    return postingService.postReceipt(new ReceiptCommand(
                        loan.getId(),
                        "conc-distinct-" + idx,
                        new BigDecimal("100.00"),
                        "CASH",
                        null,
                        false,
                        null,
                        null,
                        null,
                        null,
                        null), actor);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            };
            futures.add(pool.submit(task));
        }

        gate.countDown();
        Set<String> numbers = new HashSet<>();
        for (Future<ReceiptResponse> f : futures) {
            ReceiptResponse r = f.get();
            assertThat(r.replayed()).isFalse();
            numbers.add(r.receiptNumber());
        }
        pool.shutdown();

        assertThat(numbers).hasSize(8);
        for (int i = 1; i <= 8; i++) {
            assertThat(numbers).contains("B001/25-26/0000" + i);
        }

        BigDecimal totalPaid = businessInstallments.findByLoanIdOrderBySeqNo(loan.getId()).stream()
            .map(BusinessLoanInstallment::getPaidAmount)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(totalPaid).isEqualByComparingTo("800.00");
    }

    @Test // I13
    void eightConcurrentSameRequestIdYieldSingleReceipt() throws Exception {
        int threads = 8;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch gate = new CountDownLatch(1);
        List<Future<ReceiptResponse>> futures = new ArrayList<>();

        for (int t = 0; t < threads; t++) {
            Callable<ReceiptResponse> task = () -> {
                SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken(actor, "n/a", Set.of()));
                try {
                    gate.await();
                    return postingService.postReceipt(new ReceiptCommand(
                        loan.getId(),
                        "conc-same-req-001",
                        new BigDecimal("100.00"),
                        "CASH",
                        null,
                        false,
                        null,
                        null,
                        null,
                        null,
                        null), actor);
                } finally {
                    SecurityContextHolder.clearContext();
                }
            };
            futures.add(pool.submit(task));
        }

        gate.countDown();
        Set<Long> ids = new HashSet<>();
        for (Future<ReceiptResponse> f : futures) {
            ids.add(f.get().id());
        }
        pool.shutdown();

        assertThat(ids).hasSize(1);
        List<BusinessLoanReceipt> rows = businessReceipts.findByLoanIdOrderByReceiptDateAscIdAsc(loan.getId());
        assertThat(rows).hasSize(1);
    }

    private static void accountRateSetup(BusinessLoanAccount loan) {
        loan.setRateBasis(com.shreenidhi.microfin.ledger.domain.RateBasis.MONTHLY);
        loan.setTenureMonths(12);
        loan.setRepaymentFrequency(com.shreenidhi.microfin.ledger.domain.RepaymentFrequency.DAILY);
        loan.setTotalInterest(new BigDecimal("1800.00"));
        loan.setTotalReceivable(new BigDecimal("11800.00"));
        loan.setInstalmentAmount(new BigDecimal("32.33"));
        loan.setInstalmentCount(365);
        loan.setDisbursedOn(LocalDate.of(2026, 1, 15));
        loan.setStartDate(LocalDate.of(2026, 1, 16));
        loan.setEndDate(LocalDate.of(2027, 1, 15));
        loan.setStatus(LoanStatus.ACTIVE);
        loan.setStatusChangedAt(LocalDateTime.of(2026, 1, 15, 10, 0));
    }
}
