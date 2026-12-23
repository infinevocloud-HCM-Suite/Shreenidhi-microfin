package com.shreenidhi.microfin.ledger.journal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.business.applications.TestBusinessApplications;
import com.shreenidhi.microfin.business.customers.TestCustomers;
import com.shreenidhi.microfin.group.applications.TestGroupApplications;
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
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccount;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.posting.CollectionPermissions;
import com.shreenidhi.microfin.ledger.posting.PostingService;
import com.shreenidhi.microfin.ledger.posting.ReceiptCommand;
import com.shreenidhi.microfin.ledger.posting.api.ReceiptResponse;
import com.shreenidhi.microfin.ledger.schedule.ScheduleRequest;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Integration tests I14 and I15 for {@code GET /api/ledger/trial-balance}. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TrialBalanceIntegrationTest.FixedClockConfig.class})
@ActiveProfiles("test")
class TrialBalanceIntegrationTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock fixedTrialBalanceClock() {
            return Clock.fixed(Instant.parse("2026-02-20T05:00:00Z"), AppTime.IST);
        }
    }

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired MySQLContainer mysqlContainer;
    @Autowired JdbcTemplate appJdbc;
    @Autowired TransactionTemplate transactionTemplate;
    @Autowired JournalService journalService;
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
    @Autowired GroupLoanAccountRepository groupAccounts;
    @Autowired GroupLoanInstallmentRepository groupInstallments;

    private Branch branch;
    private Long staffId;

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
        login.setUsername("t08.tb");
        login.setPasswordHash("$2a$10$dummyhashfordevtestingonly00000000000000000000000000");
        login.setMustResetPassword(false);
        login.setActive(true);
        login = userLoginRepository.saveAndFlush(login);

        User user = new User();
        user.setLoginId(login.getId());
        user.setFirstName("TB");
        user.setLastName("User");
        user.setActive(true);
        user = userRepository.saveAndFlush(user);
        staffId = user.getId();

        UserBranch ub = new UserBranch();
        ub.setUserId(staffId);
        ub.setBranchId(branch.getId());
        ub.setPrimaryBranch(true);
        userBranchRepository.saveAndFlush(ub);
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
        jdbc.update("DELETE FROM sn_group.member_loan_application");
        jdbc.update("DELETE FROM sn_group.centre");
        jdbc.update("DELETE FROM sn_group.member");
        jdbc.update("DELETE FROM sn_core.audit_log");
        jdbc.update("DELETE FROM sn_core.number_sequence");
        jdbc.update("DELETE FROM sn_core.user_branch");
        jdbc.update("DELETE FROM sn_core.users WHERE id > 1");
        jdbc.update("DELETE FROM sn_core.user_login WHERE id > 1");
        jdbc.update("DELETE FROM sn_core.branch");
        jdbc.update("DELETE FROM sn_core.region");
        jdbc.update("DELETE FROM sn_core.state");
    }

    @Test // I14, I15
    void trialBalanceAcrossBothSchemasTiesToScheduleBalancesAndEnforcesAction() throws Exception {
        Long blProd = loanProductRepository.findByLoanTypeAndActiveTrueOrderByNameAsc(LoanType.BUSINESS).stream()
            .filter(p -> "BL-STD".equals(p.getCode())).findFirst().orElseThrow().getId();
        Long glProd = loanProductRepository.findByLoanTypeAndActiveTrueOrderByNameAsc(LoanType.GROUP).stream()
            .filter(p -> "GL-STD".equals(p.getCode())).findFirst().orElseThrow().getId();

        LocalDate disbursed = LocalDate.of(2026, 1, 15);
        long borrowerId = TestCustomers.insert(appJdbc, branch.getId());
        BusinessLoanAccount biz = new BusinessLoanAccount();
        biz.setApplicationId(TestBusinessApplications.insert(appJdbc, borrowerId, branch.getId(), blProd));
        biz.setLoanNumber("B001/25-26/00301");
        biz.setBorrowerId(borrowerId);
        biz.setBranchId(branch.getId());
        biz.setProductId(blProd);
        biz.setPrincipal(new BigDecimal("100000.00"));
        biz.setInterestRate(new BigDecimal("1.5000"));
        biz.setRateBasis(com.shreenidhi.microfin.ledger.domain.RateBasis.MONTHLY);
        biz.setTenureMonths(12);
        biz.setRepaymentFrequency(com.shreenidhi.microfin.ledger.domain.RepaymentFrequency.DAILY);
        biz.setTotalInterest(new BigDecimal("18000.00"));
        biz.setTotalReceivable(new BigDecimal("118000.00"));
        biz.setInstalmentAmount(new BigDecimal("323.29"));
        biz.setInstalmentCount(365);
        biz.setDisbursedOn(disbursed);
        biz.setStartDate(LocalDate.of(2026, 1, 16));
        biz.setEndDate(LocalDate.of(2027, 1, 15));
        biz.setStatus(LoanStatus.ACTIVE);
        biz.setStatusChangedAt(LocalDateTime.of(2026, 1, 15, 10, 0));
        biz = businessAccounts.saveAndFlush(biz);
        scheduleService.write(LoanType.BUSINESS, biz.getId(), new ScheduleRequest(
            new BigDecimal("100000.00"), new BigDecimal("1.5"), RateBasis.MONTHLY, InterestMethod.FLAT,
            12, RepaymentFrequency.DAILY, disbursed, null, false, false, d -> false));

        long memberId = TestGroupApplications.insertMember(appJdbc, branch.getId());
        GroupLoanAccount grp = new GroupLoanAccount();
        grp.setApplicationId(TestGroupApplications.insert(appJdbc, memberId, branch.getId(), glProd));
        grp.setLoanNumber("G001/25-26/00301");
        grp.setBorrowerId(memberId);
        grp.setBranchId(branch.getId());
        grp.setProductId(glProd);
        grp.setPrincipal(new BigDecimal("25000.00"));
        grp.setInterestRate(new BigDecimal("1.5000"));
        grp.setRateBasis(com.shreenidhi.microfin.ledger.domain.RateBasis.MONTHLY);
        grp.setTenureMonths(12);
        grp.setRepaymentFrequency(com.shreenidhi.microfin.ledger.domain.RepaymentFrequency.WEEKLY);
        grp.setTotalInterest(new BigDecimal("4500.00"));
        grp.setTotalReceivable(new BigDecimal("29500.00"));
        grp.setInstalmentAmount(new BigDecimal("567.31"));
        grp.setInstalmentCount(52);
        grp.setDisbursedOn(disbursed);
        grp.setStartDate(LocalDate.of(2026, 1, 22));
        grp.setEndDate(LocalDate.of(2027, 1, 14));
        grp.setStatus(LoanStatus.ACTIVE);
        grp.setStatusChangedAt(LocalDateTime.of(2026, 1, 15, 10, 0));
        grp = groupAccounts.saveAndFlush(grp);
        scheduleService.write(LoanType.GROUP, grp.getId(), new ScheduleRequest(
            new BigDecimal("25000.00"), new BigDecimal("1.5"), RateBasis.MONTHLY, InterestMethod.FLAT,
            12, RepaymentFrequency.WEEKLY, disbursed, LocalDate.of(2026, 1, 22), false, false, d -> false));

        final Long bizId = biz.getId();
        final Long grpId = grp.getId();
        transactionTemplate.executeWithoutResult(status -> {
            journalService.postDisbursement(
                LoanType.BUSINESS, bizId, new BigDecimal("100000.00"), new BigDecimal("18000.00"),
                PaymentMode.BANK_TRANSFER, disbursed, "disb-biz-" + bizId);
            journalService.postDisbursement(
                LoanType.GROUP, grpId, new BigDecimal("25000.00"), new BigDecimal("4500.00"),
                PaymentMode.BANK_TRANSFER, disbursed, "disb-grp-" + grpId);
        });

        CurrentUser bizPoster = new CurrentUser(
            staffId, "t08.tb", "TB User", LoanType.BUSINESS, Set.of(branch.getId()),
            Map.of(CollectionPermissions.COLLECTION_RECORD, DataScope.ALL));
        CurrentUser grpPoster = new CurrentUser(
            staffId, "t08.tb", "TB User", LoanType.GROUP, Set.of(branch.getId()),
            Map.of(CollectionPermissions.COLLECTION_RECORD, DataScope.ALL));

        ReceiptResponse bizRec = postingService.postReceipt(new ReceiptCommand(
            bizId, "tb-biz-rec-0001", new BigDecimal("1000.00"), "CASH", null, false, null, null, null, null, null),
            bizPoster);
        ReceiptResponse grpRec = postingService.postReceipt(new ReceiptCommand(
            grpId, "tb-grp-rec-0001", new BigDecimal("500.00"), "CASH", null, false, null, null, null, null, null),
            grpPoster);

        BigDecimal interestApplied = bizRec.interestApplied().add(grpRec.interestApplied());
        BigDecimal bizUnpaid = businessInstallments.findByLoanIdOrderBySeqNo(bizId).stream()
            .map(i -> i.getAmountDue().subtract(i.getPaidAmount()))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal grpUnpaid = groupInstallments.findByLoanIdOrderBySeqNo(grpId).stream()
            .map(i -> i.getAmountDue().subtract(i.getPaidAmount()))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal expectedReceivable = bizUnpaid.add(grpUnpaid);
        BigDecimal expectedUnearned = new BigDecimal("22500.00").subtract(interestApplied);

        // I14
        MvcResult tbRes = mockMvc.perform(get("/api/ledger/trial-balance")
                .param("book", "BOTH")
                .with(authentication(auth(staffId, LoanType.BUSINESS, Set.of(branch.getId()),
                    Map.of(LedgerPermissions.TRIAL_BALANCE_VIEW, DataScope.ALL)))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.rows.length()").value(12))
            .andReturn();

        JsonNode json = objectMapper.readTree(tbRes.getResponse().getContentAsString());
        assertThat(json.get("totalDebit").decimalValue())
            .isEqualByComparingTo(json.get("totalCredit").decimalValue());

        assertThat(balanceFor(json, AccountCode.LOAN_RECEIVABLE.code()))
            .isEqualByComparingTo(expectedReceivable);
        assertThat(balanceFor(json, AccountCode.UNEARNED_INTEREST.code()))
            .isEqualByComparingTo(expectedUnearned);
        assertThat(balanceFor(json, AccountCode.CASH_IN_HAND.code()))
            .isEqualByComparingTo("1500.00");

        // Future date -> 400 DATE_IN_FUTURE
        mockMvc.perform(get("/api/ledger/trial-balance")
                .param("asOf", "2026-02-21")
                .with(authentication(auth(staffId, LoanType.BUSINESS, Set.of(branch.getId()),
                    Map.of(LedgerPermissions.TRIAL_BALANCE_VIEW, DataScope.ALL)))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("DATE_IN_FUTURE"));

        // I15: without permission -> 403
        mockMvc.perform(get("/api/ledger/trial-balance")
                .with(authentication(auth(staffId, LoanType.BUSINESS, Set.of(branch.getId()),
                    Map.of("home.view", DataScope.ALL)))))
            .andExpect(status().isForbidden());
    }

    private static BigDecimal balanceFor(JsonNode tbJson, String accountCode) {
        for (JsonNode row : tbJson.get("rows")) {
            if (accountCode.equals(row.get("accountCode").asText())) {
                return row.get("balance").decimalValue();
            }
        }
        throw new AssertionError("Missing account " + accountCode);
    }

    private static Authentication auth(
        Long userId,
        LoanType loanType,
        Set<Long> branches,
        Map<String, DataScope> grants
    ) {
        return AccessAuthentications.from(
            new AccessClaims(userId, loanType, branches, grants),
            "t08tb",
            "TB User"
        );
    }
}
