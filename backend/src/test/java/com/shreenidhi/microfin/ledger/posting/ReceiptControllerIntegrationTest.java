package com.shreenidhi.microfin.ledger.posting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.business.applications.TestBusinessApplications;
import com.shreenidhi.microfin.business.customers.TestCustomers;
import com.shreenidhi.microfin.group.applications.TestGroupApplications;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.AccessAuthentications;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.PermissionKind;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.accounts.ChartOfAccounts;
import com.shreenidhi.microfin.core.accounts.api.AccountCode;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.audit.domain.AuditLog;
import com.shreenidhi.microfin.core.audit.domain.AuditLogRepository;
import com.shreenidhi.microfin.core.identity.domain.Permission;
import com.shreenidhi.microfin.core.identity.domain.PermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.Role;
import com.shreenidhi.microfin.core.identity.domain.RolePermission;
import com.shreenidhi.microfin.core.identity.domain.RolePermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.RoleRepository;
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
import com.shreenidhi.microfin.core.menu.domain.MenuItemRepository;
import com.shreenidhi.microfin.core.menu.domain.MenuItemRepository.MenuItemRow;
import com.shreenidhi.microfin.core.products.ProductService;
import com.shreenidhi.microfin.core.products.api.InterestMethod;
import com.shreenidhi.microfin.core.products.api.PenaltyRuleDto;
import com.shreenidhi.microfin.core.products.api.PenaltyRuleType;
import com.shreenidhi.microfin.core.products.api.ProductRequest;
import com.shreenidhi.microfin.core.products.api.ProductResponse;
import com.shreenidhi.microfin.core.products.api.RangeDto;
import com.shreenidhi.microfin.core.products.api.RateBasis;
import com.shreenidhi.microfin.core.products.api.RepaymentFrequency;
import com.shreenidhi.microfin.core.products.domain.LoanProductRepository;
import com.shreenidhi.microfin.ledger.domain.InstallmentStatus;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.business.BusinessJournalEntryRepository;
import com.shreenidhi.microfin.ledger.domain.Direction;
import com.shreenidhi.microfin.ledger.domain.business.BusinessJournalLine;
import com.shreenidhi.microfin.ledger.domain.business.BusinessJournalLineRepository;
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
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccount;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccountRepository;
import com.shreenidhi.microfin.ledger.journal.LedgerPermissions;
import com.shreenidhi.microfin.ledger.posting.api.ReceiptResponse;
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
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Integration tests I1–I11 and I17–I19 for receipt posting, queries, and V12 seeds. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, ReceiptControllerIntegrationTest.FixedClockConfig.class})
@ActiveProfiles("test")
class ReceiptControllerIntegrationTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock fixedT08Clock() {
            return Clock.fixed(Instant.parse("2026-02-20T05:00:00Z"), AppTime.IST);
        }
    }

    private static final LocalDate DISBURSED_ON = LocalDate.of(2026, 1, 15);
    private static final LocalDate TODAY = LocalDate.of(2026, 2, 20);

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired MySQLContainer mysqlContainer;
    @Autowired JdbcTemplate appJdbc;
    @Autowired StateRepository stateRepository;
    @Autowired RegionRepository regionRepository;
    @Autowired BranchRepository branchRepository;
    @Autowired UserLoginRepository userLoginRepository;
    @Autowired UserRepository userRepository;
    @Autowired UserBranchRepository userBranchRepository;
    @Autowired LoanProductRepository loanProductRepository;
    @Autowired ProductService productService;
    @Autowired ScheduleService scheduleService;
    @Autowired PostingService postingService;
    @Autowired ChartOfAccounts chartOfAccounts;
    @Autowired BusinessLoanAccountRepository businessAccounts;
    @Autowired BusinessLoanInstallmentRepository businessInstallments;
    @Autowired BusinessLoanChargeRepository businessCharges;
    @Autowired BusinessLoanReceiptRepository businessReceipts;
    @Autowired BusinessLoanAllocationRepository businessAllocations;
    @Autowired BusinessJournalEntryRepository businessJournalEntries;
    @Autowired BusinessJournalLineRepository businessJournalLines;
    @Autowired GroupLoanAccountRepository groupAccounts;
    @Autowired AuditLogRepository auditLogRepository;
    @Autowired PermissionRepository permissionRepository;
    @Autowired RoleRepository roleRepository;
    @Autowired RolePermissionRepository rolePermissionRepository;
    @Autowired MenuItemRepository menuItemRepository;

    private Branch branch1;
    private Branch branch2;
    private User collector1;
    private User collector2;
    private Long blStdId;
    private Long glStdId;
    private BusinessLoanAccount bizLoan1;
    private BusinessLoanAccount bizLoan2;
    private GroupLoanAccount grpLoan1;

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

        branch1 = createBranch(region.getId(), "B001", "Bengaluru Main");
        branch2 = createBranch(region.getId(), "B002", "Mysuru Branch");

        collector1 = createStaff("t08.agent1", "Agent", "One", branch1.getId());
        collector2 = createStaff("t08.agent2", "Agent", "Two", branch1.getId());

        blStdId = loanProductRepository.findByLoanTypeAndActiveTrueOrderByNameAsc(LoanType.BUSINESS).stream()
            .filter(p -> "BL-STD".equals(p.getCode()))
            .findFirst().orElseThrow().getId();
        glStdId = loanProductRepository.findByLoanTypeAndActiveTrueOrderByNameAsc(LoanType.GROUP).stream()
            .filter(p -> "GL-STD".equals(p.getCode()))
            .findFirst().orElseThrow().getId();

        bizLoan1 = createWorkedExampleBusinessLoan(8001L, "B001/25-26/00101", branch1.getId(), blStdId);
        bizLoan2 = createSimpleBusinessLoan(8002L, "B002/25-26/00102", branch2.getId(), blStdId);
        grpLoan1 = createWeeklyGroupLoan(8003L, "G001/25-26/00101", branch1.getId(), glStdId);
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
        jdbc.update("DELETE ps FROM sn_core.penalty_slab ps JOIN sn_core.penalty_rule pr ON ps.penalty_rule_id = pr.id JOIN sn_core.loan_product p ON pr.product_id = p.id WHERE p.code LIKE 'T08-%'");
        jdbc.update("DELETE pr FROM sn_core.penalty_rule pr JOIN sn_core.loan_product p ON pr.product_id = p.id WHERE p.code LIKE 'T08-%'");
        jdbc.update("DELETE lpr FROM sn_core.loan_product_range lpr JOIN sn_core.loan_product p ON lpr.product_id = p.id WHERE p.code LIKE 'T08-%'");
        jdbc.update("DELETE pd FROM sn_core.product_document pd JOIN sn_core.loan_product p ON pd.product_id = p.id WHERE p.code LIKE 'T08-%'");
        jdbc.update("DELETE FROM sn_core.loan_product WHERE code LIKE 'T08-%'");
        jdbc.update("DELETE FROM sn_core.user_branch");
        jdbc.update("DELETE FROM sn_core.user_role WHERE user_id > 1");
        jdbc.update("DELETE FROM sn_core.users WHERE id > 1");
        jdbc.update("DELETE FROM sn_core.user_login WHERE id > 1");
        jdbc.update("DELETE FROM sn_core.branch");
        jdbc.update("DELETE FROM sn_core.region");
        jdbc.update("DELETE FROM sn_core.state");
    }

    @Test // I1, I2
    void postReceiptWorkedExampleAndIdempotentReplay() throws Exception {
        String reqId = "req-t08-i1-0001";
        String body = """
            {"requestId": "%s", "amount": 1000.00, "mode": "CASH"}
            """.formatted(reqId);

        MvcResult postRes = mockMvc.perform(post("/api/loans/{id}/receipts", bizLoan1.getId())
                .with(authentication(auth(collector1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
                    Map.of(CollectionPermissions.COLLECTION_RECORD, DataScope.ALL))))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isCreated())
            .andExpect(header().exists("Location"))
            .andExpect(jsonPath("$.receiptNumber").value("B001/25-26/00001"))
            .andExpect(jsonPath("$.penaltyApplied").value(50.00))
            .andExpect(jsonPath("$.interestApplied").value(147.96))
            .andExpect(jsonPath("$.principalApplied").value(802.04))
            .andExpect(jsonPath("$.replayed").value(false))
            .andExpect(jsonPath("$.allocations.length()").value(8))
            .andReturn();

        JsonNode created = objectMapper.readTree(postRes.getResponse().getContentAsString());
        long receiptId = created.get("id").asLong();
        long journalEntryId = created.get("journalEntryId").asLong();

        // DB assertions
        List<BusinessLoanAllocation> allocs = businessAllocations.findByReceiptId(receiptId);
        assertThat(allocs).hasSize(8);
        List<BusinessLoanInstallment> insts = businessInstallments.findByLoanIdOrderBySeqNo(bizLoan1.getId());
        assertThat(insts.get(30).getStatus()).isEqualTo(InstallmentStatus.PAID); // seq 31
        assertThat(insts.get(30).getPaidOn()).isEqualTo(TODAY);
        assertThat(insts.get(31).getStatus()).isEqualTo(InstallmentStatus.PAID); // seq 32
        assertThat(insts.get(32).getStatus()).isEqualTo(InstallmentStatus.PAID); // seq 33
        assertThat(insts.get(33).getStatus()).isEqualTo(InstallmentStatus.PARTLY_PAID); // seq 34
        assertThat(insts.get(33).getPaidAmount()).isEqualByComparingTo("80.13");

        List<BusinessJournalLine> jLines = businessJournalLines.findByEntryIdOrderByLineNoAsc(journalEntryId);
        assertThat(jLines).hasSize(5);
        assertThat(jLines).extracting(BusinessJournalLine::getAccountId, BusinessJournalLine::getDirection,
                l -> l.getAmount().setScale(2), BusinessJournalLine::getAgentUserId)
            .containsExactly(
                tuple(chartOfAccounts.idOf(AccountCode.CASH_IN_HAND), Direction.DEBIT, new BigDecimal("1000.00"),
                    collector1.getId()),
                tuple(chartOfAccounts.idOf(AccountCode.LOAN_RECEIVABLE), Direction.CREDIT, new BigDecimal("950.00"),
                    null),
                tuple(chartOfAccounts.idOf(AccountCode.PENALTY_RECEIVABLE), Direction.CREDIT, new BigDecimal("50.00"),
                    null),
                tuple(chartOfAccounts.idOf(AccountCode.UNEARNED_INTEREST), Direction.DEBIT, new BigDecimal("147.96"),
                    null),
                tuple(chartOfAccounts.idOf(AccountCode.INTEREST_INCOME), Direction.CREDIT, new BigDecimal("147.96"),
                    null));

        List<AuditLog> audits = auditLogRepository.findBySchemaNameAndTableNameAndRowIdOrderByAtAsc(
            "sn_business", "loan_receipt", receiptId);
        assertThat(audits).hasSize(1);
        assertThat(audits.getFirst().getAction()).isEqualTo(AuditAction.POST);

        // Rule 19: cached_outstanding checked against the instalment rows read back (penalty fully paid -> 0 charges)
        BigDecimal unpaidFromRows = businessInstallments.findByLoanIdOrderBySeqNo(bizLoan1.getId()).stream()
            .map(i -> i.getAmountDue().subtract(i.getPaidAmount()))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BusinessLoanAccount refreshedLoan = businessAccounts.findById(bizLoan1.getId()).orElseThrow();
        assertThat(refreshedLoan.getCachedOutstanding()).isEqualByComparingTo(unpaidFromRows);
        assertThat(created.get("outstandingAfter").decimalValue()).isEqualByComparingTo(unpaidFromRows);
        assertThat(created.get("chargesDueAfter").decimalValue()).isEqualByComparingTo("0.00");

        // I2: Replay same requestId -> 200 OK, row counts unchanged
        long receiptCountBefore = businessReceipts.count();
        long allocCountBefore = businessAllocations.count();
        long journalCountBefore = businessJournalEntries.count();
        long journalLineCountBefore = businessJournalLines.count();
        long auditCountBefore = auditLogRepository.count();
        List<BigDecimal> paidBefore = businessInstallments.findByLoanIdOrderBySeqNo(bizLoan1.getId()).stream()
            .map(i -> i.getPaidAmount().setScale(2)).toList();

        mockMvc.perform(post("/api/loans/{id}/receipts", bizLoan1.getId())
                .with(authentication(auth(collector1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
                    Map.of(CollectionPermissions.COLLECTION_RECORD, DataScope.ALL))))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(receiptId))
            .andExpect(jsonPath("$.replayed").value(true));

        assertThat(businessReceipts.count()).isEqualTo(receiptCountBefore);
        assertThat(businessAllocations.count()).isEqualTo(allocCountBefore);
        assertThat(businessJournalEntries.count()).isEqualTo(journalCountBefore);
        assertThat(businessJournalLines.count()).isEqualTo(journalLineCountBefore);
        assertThat(auditLogRepository.count()).isEqualTo(auditCountBefore);
        assertThat(businessInstallments.findByLoanIdOrderBySeqNo(bizLoan1.getId()).stream()
            .map(i -> i.getPaidAmount().setScale(2)).toList()).isEqualTo(paidBefore);

        // Second receipt reduces current balances further, but old receipt GET + replay retain original snapshots
        String secondBody = """
            {"requestId": "req-t08-second-02", "amount": 200.00, "mode": "CASH"}
            """;
        mockMvc.perform(post("/api/loans/{id}/receipts", bizLoan1.getId())
                .with(authentication(auth(collector1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
                    Map.of(CollectionPermissions.COLLECTION_RECORD, DataScope.ALL))))
                .contentType(MediaType.APPLICATION_JSON)
                .content(secondBody))
            .andExpect(status().isCreated());

        mockMvc.perform(get("/api/receipts/{id}", receiptId)
                .with(authentication(auth(collector1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
                    Map.of(CollectionPermissions.COLLECTION_VIEW, DataScope.ALL)))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.outstandingAfter").value(created.get("outstandingAfter").doubleValue()))
            .andExpect(jsonPath("$.instalmentDueAfter").value(created.get("instalmentDueAfter").doubleValue()))
            .andExpect(jsonPath("$.chargesDueAfter").value(created.get("chargesDueAfter").doubleValue()));

        mockMvc.perform(post("/api/loans/{id}/receipts", bizLoan1.getId())
                .with(authentication(auth(collector1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
                    Map.of(CollectionPermissions.COLLECTION_RECORD, DataScope.ALL))))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.replayed").value(true))
            .andExpect(jsonPath("$.outstandingAfter").value(created.get("outstandingAfter").doubleValue()))
            .andExpect(jsonPath("$.instalmentDueAfter").value(created.get("instalmentDueAfter").doubleValue()))
            .andExpect(jsonPath("$.chargesDueAfter").value(created.get("chargesDueAfter").doubleValue()));
    }

    @Test // I3, I4, I19
    void permissionScopeAndWorkspaceIsolation() throws Exception {
        String body = """
            {"requestId": "req-t08-scope-01", "amount": 100.00, "mode": "CASH"}
            """;

        // I3: without collection.record -> 403
        mockMvc.perform(post("/api/loans/{id}/receipts", bizLoan1.getId())
                .with(authentication(auth(collector1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
                    Map.of(CollectionPermissions.COLLECTION_VIEW, DataScope.ALL))))
            .contentType(MediaType.APPLICATION_JSON)
            .content(body))
            .andExpect(status().isForbidden());

        // I4: BRANCH scope on another branch's loan -> 404
        mockMvc.perform(post("/api/loans/{id}/receipts", bizLoan2.getId())
                .with(authentication(auth(collector1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
                    Map.of(CollectionPermissions.COLLECTION_RECORD, DataScope.BRANCH))))
            .contentType(MediaType.APPLICATION_JSON)
            .content(body))
            .andExpect(status().isNotFound());

        // I19: BUSINESS workspace token hitting a GROUP loan id -> 404
        mockMvc.perform(post("/api/loans/{id}/receipts", grpLoan1.getId())
                .with(authentication(auth(collector1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
                    Map.of(CollectionPermissions.COLLECTION_RECORD, DataScope.ALL))))
            .contentType(MediaType.APPLICATION_JSON)
            .content(body))
            .andExpect(status().isNotFound());
    }

    @Test // I5
    void backdatingChecksAndProductLimitUpdate() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(
            auth(collector1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
                Map.of("settings.product.edit", DataScope.ALL)));
        ProductResponse product = productService.create(new ProductRequest(
            "T08-BD", "T08 Backdate Product", null, new BigDecimal("1.5"), RateBasis.MONTHLY, InterestMethod.FLAT,
            Set.of(RepaymentFrequency.DAILY), new BigDecimal("1000"), new BigDecimal("200000"),
            new BigDecimal("5"), null, 0, 1, 90, 0, 1, false, false, true,
            LocalDate.of(2026, 1, 1), false, true, null,
            new PenaltyRuleDto(PenaltyRuleType.NONE, BigDecimal.ZERO, 0, null, null, false, List.of()),
            List.of(new RangeDto(new BigDecimal("1000"), new BigDecimal("200000"), List.of(12))),
            List.of()
        ));
        BusinessLoanAccount bdLoan = createSimpleBusinessLoan(8010L, "B001/25-26/00110", branch1.getId(), product.id());
        SecurityContextHolder.clearContext();

        String yesterdayBody = """
            {"requestId": "req-t08-bd-00001", "amount": 100.00, "mode": "CASH", "receiptDate": "2026-02-19", "reason": "Field network outage"}
            """;

        // Without collection.backdate -> 403
        mockMvc.perform(post("/api/loans/{id}/receipts", bdLoan.getId())
                .with(authentication(auth(collector1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
                    Map.of(CollectionPermissions.COLLECTION_RECORD, DataScope.ALL))))
            .contentType(MediaType.APPLICATION_JSON)
            .content(yesterdayBody))
            .andExpect(status().isForbidden());

        // With collection.backdate and limit 0 -> 400 RECEIPT_BACKDATED_TOO_FAR
        mockMvc.perform(post("/api/loans/{id}/receipts", bdLoan.getId())
                .with(authentication(auth(collector1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
                    Map.of(
                        CollectionPermissions.COLLECTION_RECORD, DataScope.ALL,
                        CollectionPermissions.COLLECTION_BACKDATE, DataScope.ALL))))
            .contentType(MediaType.APPLICATION_JSON)
            .content(yesterdayBody))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("RECEIPT_BACKDATED_TOO_FAR"));

        // Raise limit to 5 via ProductService
        SecurityContextHolder.getContext().setAuthentication(
            auth(collector1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
                Map.of("settings.product.edit", DataScope.ALL)));
        productService.update(product.id(), new ProductRequest(
            "T08-BD", "T08 Backdate Product", null, new BigDecimal("1.5"), RateBasis.MONTHLY, InterestMethod.FLAT,
            Set.of(RepaymentFrequency.DAILY), new BigDecimal("1000"), new BigDecimal("200000"),
            new BigDecimal("5"), null, 0, 1, 90, 5, 1, false, false, true,
            LocalDate.of(2026, 1, 1), false, true, product.version(),
            new PenaltyRuleDto(PenaltyRuleType.NONE, BigDecimal.ZERO, 0, null, null, false, List.of()),
            List.of(new RangeDto(new BigDecimal("1000"), new BigDecimal("200000"), List.of(12))),
            List.of()
        ));
        SecurityContextHolder.clearContext();

        MvcResult ok = mockMvc.perform(post("/api/loans/{id}/receipts", bdLoan.getId())
                .with(authentication(auth(collector1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
                    Map.of(
                        CollectionPermissions.COLLECTION_RECORD, DataScope.ALL,
                        CollectionPermissions.COLLECTION_BACKDATE, DataScope.ALL))))
            .contentType(MediaType.APPLICATION_JSON)
            .content(yesterdayBody))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.receiptNumber").value("B001/25-26/00001"))
            .andReturn();

        long receiptId = objectMapper.readTree(ok.getResponse().getContentAsString()).get("id").asLong();
        List<AuditLog> audits = auditLogRepository.findBySchemaNameAndTableNameAndRowIdOrderByAtAsc(
            "sn_business", "loan_receipt", receiptId);
        assertThat(audits).singleElement().satisfies(a ->
            assertThat(a.getReason()).isEqualTo("BACKDATED 1 days: Field network outage"));
    }

    @Test // I6, I7, I8
    void duplicateReferenceEmiOnlyAndCollectedByOther() throws Exception {
        // I6: duplicate UPI reference across two loans -> 409 REFERENCE_ALREADY_USED
        mockMvc.perform(post("/api/loans/{id}/receipts", bizLoan2.getId())
                .with(authentication(auth(collector1.getId(), LoanType.BUSINESS, Set.of(branch2.getId()),
                    Map.of(CollectionPermissions.COLLECTION_RECORD, DataScope.ALL))))
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                {"requestId": "req-t08-upi-0001", "amount": 100.00, "mode": "UPI", "reference": "UPI123"}
                """))
            .andExpect(status().isCreated());

        mockMvc.perform(post("/api/loans/{id}/receipts", bizLoan1.getId())
                .with(authentication(auth(collector1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
                    Map.of(CollectionPermissions.COLLECTION_RECORD, DataScope.ALL))))
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                {"requestId": "req-t08-upi-0002", "amount": 100.00, "mode": "UPI", "reference": "UPI123"}
                """))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("REFERENCE_ALREADY_USED"));

        // I7: emiOnly without permission -> 403; with permission -> skips penalty
        mockMvc.perform(post("/api/loans/{id}/receipts", bizLoan1.getId())
                .with(authentication(auth(collector1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
                    Map.of(CollectionPermissions.COLLECTION_RECORD, DataScope.ALL))))
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                {"requestId": "req-t08-emi-0001", "amount": 100.00, "mode": "CASH", "emiOnly": true}
                """))
            .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/loans/{id}/receipts", bizLoan1.getId())
                .with(authentication(auth(collector1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
                    Map.of(
                        CollectionPermissions.COLLECTION_RECORD, DataScope.ALL,
                        CollectionPermissions.COLLECTION_EMI_ONLY, DataScope.ALL))))
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                {"requestId": "req-t08-emi-0002", "amount": 100.00, "mode": "CASH", "emiOnly": true}
                """))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.penaltyApplied").value(0.00))
            .andExpect(jsonPath("$.chargesDueAfter").value(50.00));

        // I8: collectedBy = collector2 with collection.record_for_other
        MvcResult otherRes = mockMvc.perform(post("/api/loans/{id}/receipts", bizLoan1.getId())
                .with(authentication(auth(collector1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
                    Map.of(
                        CollectionPermissions.COLLECTION_RECORD, DataScope.ALL,
                        CollectionPermissions.COLLECTION_RECORD_FOR_OTHER, DataScope.ALL))))
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                {"requestId": "req-t08-oth-0001", "amount": 100.00, "mode": "CASH", "collectedBy": %d}
                """.formatted(collector2.getId())))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.collectedBy").value(collector2.getId()))
            .andExpect(jsonPath("$.recordedBy").value(collector1.getId()))
            .andReturn();

        long entryId = objectMapper.readTree(otherRes.getResponse().getContentAsString()).get("journalEntryId").asLong();
        List<BusinessJournalLine> lines = businessJournalLines.findByEntryIdOrderByLineNoAsc(entryId);
        Long cashAcctId = chartOfAccounts.idOf(AccountCode.CASH_IN_HAND);
        assertThat(lines.stream().filter(l -> l.getAccountId().equals(cashAcctId)).findFirst().orElseThrow()
            .getAgentUserId()).isEqualTo(collector2.getId());
    }

    @Test // I9, I10, I11
    void duesPreviewReceiptQueriesAndLoanLookup() throws Exception {
        // I9: GET /dues?amount=1000
        mockMvc.perform(get("/api/loans/{id}/dues", bizLoan1.getId())
                .param("amount", "1000")
                .with(authentication(auth(collector1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
                    Map.of(CollectionPermissions.COLLECTION_RECORD, DataScope.ALL)))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.instalmentDue").value(1839.74))
            .andExpect(jsonPath("$.chargesDue").value(50.00))
            .andExpect(jsonPath("$.plan.allocations.length()").value(8))
            .andExpect(jsonPath("$.plan.penaltyApplied").value(50.00))
            .andExpect(jsonPath("$.plan.interestApplied").value(147.96))
            .andExpect(jsonPath("$.plan.principalApplied").value(802.04));

        // Post one receipt on loan 1 and one on loan 2
        MvcResult r1 = mockMvc.perform(post("/api/loans/{id}/receipts", bizLoan1.getId())
                .with(authentication(auth(collector1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
                    Map.of(CollectionPermissions.COLLECTION_RECORD, DataScope.ALL))))
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                {"requestId": "req-t08-qry-0001", "amount": 500.00, "mode": "CASH"}
                """))
            .andExpect(status().isCreated())
            .andReturn();
        long receipt1Id = objectMapper.readTree(r1.getResponse().getContentAsString()).get("id").asLong();

        MvcResult r2 = mockMvc.perform(post("/api/loans/{id}/receipts", bizLoan2.getId())
                .with(authentication(auth(collector1.getId(), LoanType.BUSINESS, Set.of(branch2.getId()),
                    Map.of(CollectionPermissions.COLLECTION_RECORD, DataScope.ALL))))
            .contentType(MediaType.APPLICATION_JSON)
            .content("""
                {"requestId": "req-t08-qry-0002", "amount": 200.00, "mode": "CASH"}
                """))
            .andExpect(status().isCreated())
            .andReturn();
        long receipt2Id = objectMapper.readTree(r2.getResponse().getContentAsString()).get("id").asLong();

        // I10: collection.view BRANCH
        Authentication branch1Viewer = auth(collector1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
            Map.of(CollectionPermissions.COLLECTION_VIEW, DataScope.BRANCH));
        mockMvc.perform(get("/api/receipts/{id}", receipt1Id).with(authentication(branch1Viewer)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(receipt1Id));
        mockMvc.perform(get("/api/loans/{id}/receipts", bizLoan1.getId()).with(authentication(branch1Viewer)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content.length()").value(1));

        // Other branch -> 404 (must match unknown receipt 404 without leaking loanId)
        mockMvc.perform(get("/api/receipts/{id}", receipt2Id).with(authentication(branch1Viewer)))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.detail").value("Receipt not found: " + receipt2Id));
        // Missing permission -> 403
        mockMvc.perform(get("/api/receipts/{id}", receipt1Id)
                .with(authentication(auth(collector1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
                    Map.of("home.view", DataScope.ALL)))))
            .andExpect(status().isForbidden());

        // I10 (list): other branch's loan -> 404; missing collection.view -> 403
        mockMvc.perform(get("/api/loans/{id}/receipts", bizLoan2.getId()).with(authentication(branch1Viewer)))
            .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/loans/{id}/receipts", bizLoan1.getId())
                .with(authentication(auth(collector1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
                    Map.of("home.view", DataScope.ALL)))))
            .andExpect(status().isForbidden());

        // Dues preview: missing collection.record -> 403; BRANCH scope on another branch's loan -> 404
        mockMvc.perform(get("/api/loans/{id}/dues", bizLoan1.getId())
                .with(authentication(branch1Viewer)))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/loans/{id}/dues", bizLoan2.getId())
                .with(authentication(auth(collector1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
                    Map.of(CollectionPermissions.COLLECTION_RECORD, DataScope.BRANCH)))))
            .andExpect(status().isNotFound());

        // Loan lookup without collection.view -> 403
        mockMvc.perform(get("/api/loans/by-number")
                .param("loanNumber", bizLoan1.getLoanNumber())
                .with(authentication(auth(collector1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
                    Map.of("home.view", DataScope.ALL)))))
            .andExpect(status().isForbidden());

        // I11: GET /api/loans/by-number?loanNumber=
        mockMvc.perform(get("/api/loans/by-number")
                .param("loanNumber", bizLoan1.getLoanNumber())
                .with(authentication(branch1Viewer)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.loanId").value(bizLoan1.getId()))
            .andExpect(jsonPath("$.loanNumber").value(bizLoan1.getLoanNumber()))
            .andExpect(jsonPath("$.productName").value("Business loan (standard)"));

        // Out-of-scope loan by number -> 404 with loanNumber, matching unknown 404 (no internal id leak)
        mockMvc.perform(get("/api/loans/by-number")
                .param("loanNumber", bizLoan2.getLoanNumber())
                .with(authentication(branch1Viewer)))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.detail").value("Loan not found: " + bizLoan2.getLoanNumber()));

        mockMvc.perform(get("/api/loans/by-number")
                .param("loanNumber", "B001/25-26/99999")
                .with(authentication(branch1Viewer)))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.detail").value("Loan not found: B001/25-26/99999"));
    }

    @Test // I17
    void v12SeedsLedgerAccountsPermissionsAdminGrantsAndMenuItems() {
        assertThat(chartOfAccounts.all()).hasSize(12);
        assertThat(appJdbc.queryForObject("SELECT COUNT(*) FROM sn_core.ledger_account", Integer.class)).isEqualTo(12);

        Permission view = permissionRepository.findByCode(CollectionPermissions.COLLECTION_VIEW).orElseThrow();
        Permission record = permissionRepository.findByCode(CollectionPermissions.COLLECTION_RECORD).orElseThrow();
        Permission emiOnly = permissionRepository.findByCode(CollectionPermissions.COLLECTION_EMI_ONLY).orElseThrow();
        Permission backdate = permissionRepository.findByCode(CollectionPermissions.COLLECTION_BACKDATE).orElseThrow();
        Permission forOther = permissionRepository.findByCode(CollectionPermissions.COLLECTION_RECORD_FOR_OTHER).orElseThrow();
        Permission tb = permissionRepository.findByCode(LedgerPermissions.TRIAL_BALANCE_VIEW).orElseThrow();

        assertThat(view.getKind()).isEqualTo(PermissionKind.SCREEN);
        assertThat(view.isScopeApplies()).isTrue();
        assertThat(view.getParentId()).isNull();
        assertThat(record.getParentId()).isNull();
        assertThat(tb.getParentId()).isNull();
        assertThat(emiOnly.isScopeApplies()).isFalse();
        assertThat(backdate.isScopeApplies()).isFalse();
        assertThat(forOther.isScopeApplies()).isFalse();
        assertThat(record.getKind()).isEqualTo(PermissionKind.SCREEN);
        assertThat(record.isScopeApplies()).isTrue();
        assertThat(emiOnly.getKind()).isEqualTo(PermissionKind.BUTTON);
        assertThat(emiOnly.getParentId()).isEqualTo(record.getId());
        assertThat(backdate.getKind()).isEqualTo(PermissionKind.API);
        assertThat(backdate.getParentId()).isEqualTo(record.getId());
        assertThat(forOther.getKind()).isEqualTo(PermissionKind.API);
        assertThat(forOther.getParentId()).isEqualTo(record.getId());
        assertThat(tb.getKind()).isEqualTo(PermissionKind.SCREEN);
        assertThat(tb.isScopeApplies()).isFalse();

        Role admin = roleRepository.findByCode("ADMIN").orElseThrow();
        List<Long> adminPermIds = rolePermissionRepository.findByRoleId(admin.getId()).stream()
            .filter(rp -> rp.getScope() == DataScope.ALL)
            .map(RolePermission::getPermissionId)
            .toList();
        assertThat(adminPermIds).contains(
            view.getId(), record.getId(), emiOnly.getId(), backdate.getId(), forOther.getId(), tb.getId());

        List<MenuItemRow> menuRows = menuItemRepository.findAllWithPermissionCode();
        assertThat(menuRows).extracting(MenuItemRow::getKey).contains("record-receipt", "trial-balance");
        assertThat(appJdbc.queryForObject(
            "SELECT phone_bar_allowed FROM sn_core.menu_item WHERE item_key = 'record-receipt'", Integer.class))
            .isEqualTo(1);
        assertThat(appJdbc.queryForObject(
            "SELECT phone_bar_allowed FROM sn_core.menu_item WHERE item_key = 'trial-balance'", Integer.class))
            .isEqualTo(0);
    }

    @Test // I18
    void migrationReplaySkipsBackdateAndScopeChecksAndStampsSystemActor() {
        BusinessLoanAccount oldLoan = createSimpleBusinessLoan(8020L, "B001/25-26/00120", branch1.getId(), blStdId);
        oldLoan.setDisbursedOn(LocalDate.of(2025, 12, 1));
        businessAccounts.saveAndFlush(oldLoan);

        LocalDate fortyDaysBack = TODAY.minusDays(40);
        ReceiptResponse replayed = postingService.replay(
            LoanType.BUSINESS,
            new MigrationReceiptCommand(
                oldLoan.getId(),
                "MIG-998877",
                new BigDecimal("150.00"),
                "CASH",
                null,
                false,
                fortyDaysBack,
                collector1.getId(),
                null,
                null,
                "legacy-tx-998877"
            ));

        BusinessLoanReceipt saved = businessReceipts.findById(replayed.id()).orElseThrow();
        assertThat(saved.getRecordedBy()).isEqualTo(SystemUser.ID);
        assertThat(saved.getMigratedFrom()).isEqualTo("legacy-tx-998877");
        assertThat(saved.getReceiptDate()).isEqualTo(fortyDaysBack);
    }

    private Branch createBranch(Long regionId, String code, String name) {
        Branch b = new Branch();
        b.setRegionId(regionId);
        b.setCode(code);
        b.setName(name);
        b.setLoanType(RoleLoanType.BOTH);
        return branchRepository.saveAndFlush(b);
    }

    private User createStaff(String username, String first, String last, Long branchId) {
        UserLogin login = new UserLogin();
        login.setUsername(username);
        login.setPasswordHash("$2a$10$dummyhashfordevtestingonly00000000000000000000000000");
        login.setMustResetPassword(false);
        login.setActive(true);
        login = userLoginRepository.saveAndFlush(login);

        User user = new User();
        user.setLoginId(login.getId());
        user.setFirstName(first);
        user.setLastName(last);
        user.setActive(true);
        user = userRepository.saveAndFlush(user);

        UserBranch ub = new UserBranch();
        ub.setUserId(user.getId());
        ub.setBranchId(branchId);
        ub.setPrimaryBranch(true);
        userBranchRepository.saveAndFlush(ub);
        return user;
    }

    private BusinessLoanAccount createWorkedExampleBusinessLoan(
        Long appId, String loanNumber, Long branchId, Long productId
    ) {
        ScheduleRequest req = new ScheduleRequest(
            new BigDecimal("100000.00"),
            new BigDecimal("1.5"),
            com.shreenidhi.microfin.ledger.domain.RateBasis.MONTHLY,
            com.shreenidhi.microfin.ledger.domain.InterestMethod.FLAT,
            12,
            com.shreenidhi.microfin.ledger.domain.RepaymentFrequency.DAILY,
            DISBURSED_ON,
            null,
            false,
            false,
            d -> false
        );

        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        long borrowerId = TestCustomers.insert(migrateJdbc, branchId);
        BusinessLoanAccount account = new BusinessLoanAccount();
        account.setApplicationId(TestBusinessApplications.insert(migrateJdbc, borrowerId, branchId, productId));
        account.setLoanNumber(loanNumber);
        account.setBorrowerId(borrowerId);
        account.setBranchId(branchId);
        account.setProductId(productId);
        account.setPrincipal(new BigDecimal("100000.00"));
        account.setInterestRate(new BigDecimal("1.5000"));
        account.setRateBasis(com.shreenidhi.microfin.ledger.domain.RateBasis.MONTHLY);
        account.setTenureMonths(12);
        account.setRepaymentFrequency(com.shreenidhi.microfin.ledger.domain.RepaymentFrequency.DAILY);
        account.setTotalInterest(new BigDecimal("18000.00"));
        account.setTotalReceivable(new BigDecimal("118000.00"));
        account.setInstalmentAmount(new BigDecimal("323.29"));
        account.setInstalmentCount(365);
        account.setDisbursedOn(DISBURSED_ON);
        account.setStartDate(LocalDate.of(2026, 1, 16));
        account.setEndDate(LocalDate.of(2027, 1, 15));
        account.setStatus(LoanStatus.ACTIVE);
        account.setStatusChangedAt(LocalDateTime.of(2026, 1, 15, 10, 0));
        account = businessAccounts.saveAndFlush(account);

        ScheduleResult sched = scheduleService.write(LoanType.BUSINESS, account.getId(), req);
        assertThat(sched.instalmentCount()).isEqualTo(365);

        // Mark rows 1..30 PAID, row 31 PARTLY_PAID 100.00 (due 2026-02-15)
        List<BusinessLoanInstallment> rows = businessInstallments.findByLoanIdOrderBySeqNo(account.getId());
        for (BusinessLoanInstallment row : rows) {
            if (row.getSeqNo() <= 30) {
                row.setPaidAmount(row.getAmountDue());
                row.setStatus(InstallmentStatus.PAID);
                row.setPaidOn(row.getDueDate());
            } else if (row.getSeqNo() == 31) {
                row.setPaidAmount(new BigDecimal("100.00"));
                row.setStatus(InstallmentStatus.PARTLY_PAID);
            }
        }
        businessInstallments.saveAll(rows);

        BusinessLoanCharge penalty = new BusinessLoanCharge();
        penalty.setLoanId(account.getId());
        penalty.setChargeType(com.shreenidhi.microfin.ledger.domain.ChargeType.PENALTY);
        penalty.setAmount(new BigDecimal("50.00"));
        penalty.setChargedOn(LocalDate.of(2026, 2, 18));
        businessCharges.saveAndFlush(penalty);
        return account;
    }

    private BusinessLoanAccount createSimpleBusinessLoan(
        Long appId, String loanNumber, Long branchId, Long productId
    ) {
        ScheduleRequest req = new ScheduleRequest(
            new BigDecimal("10000.00"),
            new BigDecimal("1.5"),
            com.shreenidhi.microfin.ledger.domain.RateBasis.MONTHLY,
            com.shreenidhi.microfin.ledger.domain.InterestMethod.FLAT,
            12,
            com.shreenidhi.microfin.ledger.domain.RepaymentFrequency.DAILY,
            DISBURSED_ON,
            null,
            false,
            false,
            d -> false
        );
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        long borrowerId = TestCustomers.insert(migrateJdbc, branchId);
        BusinessLoanAccount account = new BusinessLoanAccount();
        account.setApplicationId(TestBusinessApplications.insert(migrateJdbc, borrowerId, branchId, productId));
        account.setLoanNumber(loanNumber);
        account.setBorrowerId(borrowerId);
        account.setBranchId(branchId);
        account.setProductId(productId);
        account.setPrincipal(new BigDecimal("10000.00"));
        account.setInterestRate(new BigDecimal("1.5000"));
        account.setRateBasis(com.shreenidhi.microfin.ledger.domain.RateBasis.MONTHLY);
        account.setTenureMonths(12);
        account.setRepaymentFrequency(com.shreenidhi.microfin.ledger.domain.RepaymentFrequency.DAILY);
        account.setTotalInterest(new BigDecimal("1800.00"));
        account.setTotalReceivable(new BigDecimal("11800.00"));
        account.setInstalmentAmount(new BigDecimal("32.33"));
        account.setInstalmentCount(365);
        account.setDisbursedOn(DISBURSED_ON);
        account.setStartDate(LocalDate.of(2026, 1, 16));
        account.setEndDate(LocalDate.of(2027, 1, 15));
        account.setStatus(LoanStatus.ACTIVE);
        account.setStatusChangedAt(LocalDateTime.of(2026, 1, 15, 10, 0));
        account = businessAccounts.saveAndFlush(account);
        scheduleService.write(LoanType.BUSINESS, account.getId(), req);
        return account;
    }

    private GroupLoanAccount createWeeklyGroupLoan(
        Long appId, String loanNumber, Long branchId, Long productId
    ) {
        ScheduleRequest req = new ScheduleRequest(
            new BigDecimal("25000.00"),
            new BigDecimal("1.5"),
            com.shreenidhi.microfin.ledger.domain.RateBasis.MONTHLY,
            com.shreenidhi.microfin.ledger.domain.InterestMethod.FLAT,
            12,
            com.shreenidhi.microfin.ledger.domain.RepaymentFrequency.WEEKLY,
            DISBURSED_ON,
            LocalDate.of(2026, 1, 22),
            false,
            false,
            d -> false
        );
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        long memberId = TestGroupApplications.insertMember(migrateJdbc, branchId);
        GroupLoanAccount account = new GroupLoanAccount();
        account.setApplicationId(TestGroupApplications.insert(migrateJdbc, memberId, branchId, productId));
        account.setLoanNumber(loanNumber);
        account.setBorrowerId(memberId);
        account.setBranchId(branchId);
        account.setProductId(productId);
        account.setPrincipal(new BigDecimal("25000.00"));
        account.setInterestRate(new BigDecimal("1.5000"));
        account.setRateBasis(com.shreenidhi.microfin.ledger.domain.RateBasis.MONTHLY);
        account.setTenureMonths(12);
        account.setRepaymentFrequency(com.shreenidhi.microfin.ledger.domain.RepaymentFrequency.WEEKLY);
        account.setTotalInterest(new BigDecimal("4500.00"));
        account.setTotalReceivable(new BigDecimal("29500.00"));
        account.setInstalmentAmount(new BigDecimal("567.31"));
        account.setInstalmentCount(52);
        account.setDisbursedOn(DISBURSED_ON);
        account.setStartDate(LocalDate.of(2026, 1, 22));
        account.setEndDate(LocalDate.of(2027, 1, 14));
        account.setStatus(LoanStatus.ACTIVE);
        account.setStatusChangedAt(LocalDateTime.of(2026, 1, 15, 10, 0));
        account = groupAccounts.saveAndFlush(account);
        scheduleService.write(LoanType.GROUP, account.getId(), req);
        return account;
    }

    private static Authentication auth(
        Long userId,
        LoanType loanType,
        Set<Long> branches,
        Map<String, DataScope> grants
    ) {
        return AccessAuthentications.from(
            new AccessClaims(userId, loanType, branches, grants),
            "t08user",
            "T08 User"
        );
    }
}
