package com.shreenidhi.microfin.ledger.schedule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.ledger.domain.InstallmentStatus;
import com.shreenidhi.microfin.ledger.domain.InterestMethod;
import com.shreenidhi.microfin.ledger.domain.LoanAccountBase;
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
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.mysql.MySQLContainer;

/** Integration tests I10–I12 for {@link ScheduleService#write(LoanType, Long, ScheduleRequest)}. */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class ScheduleServiceWriteIntegrationTest {

    @Autowired ScheduleService scheduleService;
    @Autowired BusinessLoanAccountRepository businessLoanAccounts;
    @Autowired BusinessLoanInstallmentRepository businessInstallments;
    @Autowired GroupLoanAccountRepository groupLoanAccounts;
    @Autowired GroupLoanInstallmentRepository groupInstallments;
    @Autowired MySQLContainer mysqlContainer;

    @BeforeEach
    void cleanLoanTables() {
        JobActor.set(SystemUser.ID);
        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        jdbc.update("DELETE FROM sn_business.loan_installment");
        jdbc.update("DELETE FROM sn_business.loan_account");
        jdbc.update("DELETE FROM sn_group.loan_installment");
        jdbc.update("DELETE FROM sn_group.loan_account");
    }

    @AfterEach
    void tearDownLoanTables() {
        JobActor.clear();
        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        jdbc.update("DELETE FROM sn_business.loan_installment");
        jdbc.update("DELETE FROM sn_business.loan_account");
        jdbc.update("DELETE FROM sn_group.loan_installment");
        jdbc.update("DELETE FROM sn_group.loan_account");
    }

    @Test // I10, I11
    void writesBusinessScheduleRowsAndRejectsDuplicateWrite() {
        BusinessLoanAccount account = new BusinessLoanAccount();
        populateLoanAccount(account, 9001L, "B001/25-26/09001", new BigDecimal("100000.00"),
            new BigDecimal("1.5000"), RepaymentFrequency.DAILY, new BigDecimal("18000.00"),
            new BigDecimal("118000.00"), new BigDecimal("323.29"), 365);
        account = businessLoanAccounts.saveAndFlush(account);

        ScheduleRequest req = new ScheduleRequest(
            new BigDecimal("100000.00"),
            new BigDecimal("1.5"),
            RateBasis.MONTHLY,
            InterestMethod.FLAT,
            12,
            RepaymentFrequency.DAILY,
            LocalDate.of(2026, 1, 15),
            null,
            false,
            false,
            d -> false
        );

        ScheduleResult result = scheduleService.write(LoanType.BUSINESS, account.getId(), req);
        assertThat(result.instalmentCount()).isEqualTo(365);

        List<BusinessLoanInstallment> rows = businessInstallments.findByLoanIdOrderBySeqNo(account.getId());
        assertThat(rows).hasSize(365);

        Set<Integer> seqs = rows.stream().map(BusinessLoanInstallment::getSeqNo).collect(Collectors.toSet());
        assertThat(seqs).hasSize(365);
        assertThat(rows).allSatisfy(row -> {
            assertThat(row.getStatus()).isEqualTo(InstallmentStatus.PENDING);
            assertThat(row.getPaidAmount()).isEqualByComparingTo("0.00");
            assertThat(row.getCreatedBy()).isEqualTo(SystemUser.ID);
        });

        BigDecimal sumPrincipal = rows.stream()
            .map(BusinessLoanInstallment::getPrincipalDue)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal sumInterest = rows.stream()
            .map(BusinessLoanInstallment::getInterestDue)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal sumAmount = rows.stream()
            .map(BusinessLoanInstallment::getAmountDue)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(sumPrincipal).isEqualByComparingTo("100000.00");
        assertThat(sumInterest).isEqualByComparingTo("18000.00");
        assertThat(sumAmount).isEqualByComparingTo("118000.00");

        Long duplicateLoanId = account.getId();
        assertThatThrownBy(() -> scheduleService.write(LoanType.BUSINESS, duplicateLoanId, req))
            .isInstanceOf(ConflictException.class)
            .extracting(ex -> ((ConflictException) ex).getCode())
            .isEqualTo("SCHEDULE_EXISTS");

        assertThat(businessInstallments.findByLoanIdOrderBySeqNo(account.getId())).hasSize(365);
        assertThat(groupInstallments.count()).isZero();
    }

    @Test // I12
    void writesGroupScheduleIntoGroupSchemaOnly() {
        GroupLoanAccount account = new GroupLoanAccount();
        populateLoanAccount(account, 9002L, "G001/25-26/09002", new BigDecimal("30000.00"),
            new BigDecimal("2.0000"), RepaymentFrequency.WEEKLY, new BigDecimal("7200.00"),
            new BigDecimal("37200.00"), new BigDecimal("715.38"), 52);
        account = groupLoanAccounts.saveAndFlush(account);

        ScheduleRequest req = new ScheduleRequest(
            new BigDecimal("30000.00"),
            new BigDecimal("2"),
            RateBasis.MONTHLY,
            InterestMethod.FLAT,
            12,
            RepaymentFrequency.WEEKLY,
            LocalDate.of(2026, 1, 12),
            LocalDate.of(2026, 1, 14),
            false,
            false,
            d -> false
        );

        ScheduleResult result = scheduleService.write(LoanType.GROUP, account.getId(), req);
        assertThat(result.instalmentCount()).isEqualTo(52);

        List<GroupLoanInstallment> rows = groupInstallments.findByLoanIdOrderBySeqNo(account.getId());
        assertThat(rows).hasSize(52);
        assertThat(businessInstallments.count()).isZero();
    }

    private static void populateLoanAccount(
        LoanAccountBase account,
        Long appId,
        String loanNumber,
        BigDecimal principal,
        BigDecimal rate,
        RepaymentFrequency frequency,
        BigDecimal totalInterest,
        BigDecimal totalReceivable,
        BigDecimal instalmentAmount,
        int instalmentCount
    ) {
        account.setApplicationId(appId);
        account.setLoanNumber(loanNumber);
        account.setBorrowerId(11L);
        account.setBranchId(1L);
        account.setProductId(1L);
        account.setPrincipal(principal);
        account.setInterestRate(rate);
        account.setRateBasis(RateBasis.MONTHLY);
        account.setInterestMethod(InterestMethod.FLAT);
        account.setTenureMonths(12);
        account.setRepaymentFrequency(frequency);
        account.setTotalInterest(totalInterest);
        account.setTotalReceivable(totalReceivable);
        account.setInstalmentAmount(instalmentAmount);
        account.setInstalmentCount(instalmentCount);
        account.setDisbursedOn(LocalDate.of(2026, 1, 15));
        account.setStartDate(LocalDate.of(2026, 1, 16));
        account.setEndDate(LocalDate.of(2027, 1, 15));
        account.setStatus(LoanStatus.ACTIVE);
        account.setStatusChangedAt(LocalDateTime.of(2026, 1, 15, 10, 0));
    }
}
