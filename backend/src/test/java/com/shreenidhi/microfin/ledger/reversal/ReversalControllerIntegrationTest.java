package com.shreenidhi.microfin.ledger.reversal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
import com.shreenidhi.microfin.core.settings.AppSettings;
import com.shreenidhi.microfin.core.settings.api.UpdateAppSettingRequest;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.InstallmentStatus;
import com.shreenidhi.microfin.ledger.domain.InterestMethod;
import com.shreenidhi.microfin.ledger.domain.JournalEntryType;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import com.shreenidhi.microfin.ledger.domain.RepaymentFrequency;
import com.shreenidhi.microfin.ledger.domain.ReversalStatus;
import com.shreenidhi.microfin.ledger.domain.business.BusinessJournalEntry;
import com.shreenidhi.microfin.ledger.domain.business.BusinessJournalEntryRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAllocationRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanCharge;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanChargeRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallment;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanReceipt;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanReceiptRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanStatusHistoryRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessReversalRequestRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccount;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanReceiptRepository;
import com.shreenidhi.microfin.ledger.journal.JournalService;
import com.shreenidhi.microfin.ledger.journal.api.TrialBalance;
import com.shreenidhi.microfin.ledger.journal.api.TrialBalanceRow;
import com.shreenidhi.microfin.ledger.posting.CollectionPermissions;
import com.shreenidhi.microfin.ledger.posting.PostingService;
import com.shreenidhi.microfin.ledger.posting.ReceiptCommand;
import com.shreenidhi.microfin.ledger.posting.api.ReceiptResponse;
import com.shreenidhi.microfin.ledger.schedule.ScheduleRequest;
import com.shreenidhi.microfin.ledger.schedule.ScheduleResult;
import com.shreenidhi.microfin.ledger.schedule.ScheduleService;
import com.shreenidhi.microfin.ledger.status.LoanStatusPermissions;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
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

/** Integration tests I1–I12 and I14–I19 for T-38 receipt reversal and cheque bounce. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, ReversalControllerIntegrationTest.MutableClockConfig.class})
@ActiveProfiles("test")
class ReversalControllerIntegrationTest {

    static class MutableClock extends Clock {
        private final AtomicReference<Instant> current =
            new AtomicReference<>(Instant.parse("2026-02-20T05:00:00Z"));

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
        MutableClock testReversalClock() {
            return new MutableClock();
        }
    }

    private static final LocalDate DISBURSED_ON = LocalDate.of(2026, 1, 15);

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired MySQLContainer mysqlContainer;
    @Autowired JdbcTemplate appJdbc;
    @Autowired MutableClock clock;

    @Autowired StateRepository stateRepository;
    @Autowired RegionRepository regionRepository;
    @Autowired BranchRepository branchRepository;
    @Autowired UserLoginRepository userLoginRepository;
    @Autowired UserRepository userRepository;
    @Autowired UserBranchRepository userBranchRepository;
    @Autowired LoanProductRepository loanProductRepository;
    @Autowired ScheduleService scheduleService;
    @Autowired PostingService postingService;
    @Autowired JournalService journalService;
    @Autowired AppSettings appSettings;
    @Autowired AuditLogRepository auditLogRepository;
    @Autowired TransactionTemplate transactionTemplate;

    @Autowired BusinessLoanAccountRepository bizAccountRepo;
    @Autowired BusinessLoanInstallmentRepository bizInstRepo;
    @Autowired BusinessLoanChargeRepository bizChargeRepo;
    @Autowired BusinessLoanReceiptRepository bizReceiptRepo;
    @Autowired BusinessLoanAllocationRepository bizAllocRepo;
    @Autowired BusinessJournalEntryRepository bizEntryRepo;
    @Autowired BusinessLoanStatusHistoryRepository bizHistoryRepo;
    @Autowired BusinessReversalRequestRepository bizReqRepo;

    @Autowired GroupLoanAccountRepository grpAccountRepo;
    @Autowired GroupLoanReceiptRepository grpReceiptRepo;

    private Long branchId;
    private Long otherBranchId;
    private Long makerId;
    private Long checkerId;
    private Long agentId;
    private Long otherAgentId;
    private Long businessLoanId;
    private Long otherBranchLoanId;
    private Long groupLoanId;
    private Long blStdId;
    private Long glStdId;

    @BeforeEach
    void setUp() {
        clock.setDate(LocalDate.of(2026, 2, 20));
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
        migrateJdbc.update("DELETE FROM sn_group.member_loan_application");
        migrateJdbc.update("DELETE FROM sn_group.centre");
        migrateJdbc.update("DELETE FROM sn_group.member");
        migrateJdbc.update("DELETE FROM sn_core.audit_log");
        migrateJdbc.update("DELETE FROM sn_core.number_sequence");
        migrateJdbc.update("DELETE FROM sn_core.user_branch");
        migrateJdbc.update("DELETE FROM sn_core.users WHERE id > 1");
        migrateJdbc.update("DELETE FROM sn_core.user_login WHERE id > 1");
        migrateJdbc.update("DELETE FROM sn_core.branch");
        migrateJdbc.update("DELETE FROM sn_core.region");
        migrateJdbc.update("DELETE FROM sn_core.state");

        updateSetting(ReversalSettings.REVERSAL_WINDOW_DAYS, "0");
        updateSetting(ReversalSettings.BOUNCE_WINDOW_DAYS, "0");
        updateSetting(ReversalSettings.BOUNCE_CHARGE, "0.00");

        State state = new State();
        state.setCode("KA");
        state.setName("Karnataka");
        state.setActive(true);
        state = stateRepository.save(state);

        Region region = new Region();
        region.setStateId(state.getId());
        region.setCode("BLR");
        region.setName("Bengaluru");
        region.setActive(true);
        region = regionRepository.save(region);

        Branch b1 = new Branch();
        b1.setRegionId(region.getId());
        b1.setCode("B001");
        b1.setName("Main Branch");
        b1.setLoanType(RoleLoanType.BOTH);
        b1.setActive(true);
        branchId = branchRepository.save(b1).getId();

        Branch b2 = new Branch();
        b2.setRegionId(region.getId());
        b2.setCode("B002");
        b2.setName("Other Branch");
        b2.setLoanType(RoleLoanType.BOTH);
        b2.setActive(true);
        otherBranchId = branchRepository.save(b2).getId();

        makerId = createUser("Maker", "User", "maker@example.test", branchId);
        checkerId = createUser("Checker", "User", "checker@example.test", branchId);
        agentId = createUser("Agent", "User", "agent@example.test", branchId);
        otherAgentId = createUser("OtherAgent", "User", "otheragent@example.test", otherBranchId);

        blStdId = loanProductRepository.findByLoanTypeAndActiveTrueOrderByNameAsc(LoanType.BUSINESS).stream()
            .filter(p -> "BL-STD".equals(p.getCode()))
            .findFirst().orElseThrow().getId();
        glStdId = loanProductRepository.findByLoanTypeAndActiveTrueOrderByNameAsc(LoanType.GROUP).stream()
            .filter(p -> "GL-STD".equals(p.getCode()))
            .findFirst().orElseThrow().getId();

        businessLoanId = createDisbursedBusinessLoan(9001L, "B001/25-26/00101", branchId);
        otherBranchLoanId = createDisbursedBusinessLoan(9002L, "B002/25-26/00102", otherBranchId);
        groupLoanId = createDisbursedGroupLoan(9003L, "G001/25-26/00101", branchId);
    }

    @AfterEach
    void clearContext() {
        JobActor.clear();
        SecurityContextHolder.clearContext();
    }

    @Test // I1, I2, I3, I15, I18
    void requestApproveTrialBalanceByNumberAndLatestDate() throws Exception {
        BusinessLoanCharge penalty = new BusinessLoanCharge();
        penalty.setLoanId(businessLoanId);
        penalty.setChargeType(ChargeType.PENALTY);
        penalty.setAmount(new BigDecimal("50.00"));
        penalty.setChargedOn(LocalDate.of(2026, 2, 16));
        penalty.setPeriodKey("2026-02-16");
        penalty.setReason("Overdue penalty");
        penalty.setApprovedBy(SystemUser.ID);
        bizChargeRepo.save(penalty);

        TrialBalance beforeReceiptTb = journalService.trialBalance(LoanType.BUSINESS, LocalDate.of(2026, 2, 22));

        ReceiptResponse posted = postReceipt(businessLoanId, "1000.00", "CASH", null, agentId);
        Long origReceiptId = posted.id();
        String origReceiptNo = posted.receiptNumber();

        mockMvc.perform(get("/api/receipts/by-number")
                .param("receiptNumber", origReceiptNo)
                .with(authentication(auth(makerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
                    CollectionPermissions.COLLECTION_VIEW, DataScope.ALL)))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.id").value(origReceiptId))
            .andExpect(jsonPath("$.receiptNumber").value(origReceiptNo));

        mockMvc.perform(get("/api/receipts/by-number")
                .param("receiptNumber", "B001/25-26/99999")
                .with(authentication(auth(makerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
                    CollectionPermissions.COLLECTION_VIEW, DataScope.ALL)))))
            .andExpect(status().isNotFound());

        long allocCountBefore = bizAllocRepo.count();
        long entryCountBefore = bizEntryRepo.count();
        long chargeCountBefore = bizChargeRepo.count();

        clock.setDate(LocalDate.of(2026, 2, 21));
        MvcResult reqRes = mockMvc.perform(post("/api/receipts/" + origReceiptId + "/reversal-requests")
                .with(authentication(auth(makerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
                    ReversalPermissions.COLLECTION_REVERSAL_REQUEST, DataScope.BRANCH))))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\":\"CORRECTION\",\"reason\":\"Posted to the wrong loan account\"}"))
            .andExpect(status().isCreated())
            .andExpect(header().exists("Location"))
            .andExpect(jsonPath("$.status").value("PENDING"))
            .andReturn();
        Long requestId = objectMapper.readTree(reqRes.getResponse().getContentAsString()).get("id").asLong();

        assertThat(bizReceiptRepo.findByLoanIdOrderByReceiptDateAscIdAsc(businessLoanId)).hasSize(1);
        assertThat(bizAllocRepo.count()).isEqualTo(allocCountBefore);
        assertThat(bizEntryRepo.count()).isEqualTo(entryCountBefore);
        assertThat(bizChargeRepo.count()).isEqualTo(chargeCountBefore);
        List<AuditLog> insertAudits = auditLogRepository.findAll().stream()
            .filter(a -> "receipt_reversal_request".equals(a.getTableName()) && a.getAction() == AuditAction.INSERT)
            .toList();
        assertThat(insertAudits).hasSize(1);

        clock.setDate(LocalDate.of(2026, 2, 22));
        MvcResult appRes = mockMvc.perform(post("/api/receipt-reversals/" + requestId + "/approve")
                .with(authentication(auth(checkerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
                    ReversalPermissions.COLLECTION_REVERSAL_APPROVE, DataScope.BRANCH))))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"note\":\"Verified with teller\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("APPROVED"))
            .andExpect(jsonPath("$.reversalReceiptId").isNumber())
            .andExpect(jsonPath("$.reversalReceiptNumber").isString())
            .andReturn();
        JsonNode appJson = objectMapper.readTree(appRes.getResponse().getContentAsString());
        Long revReceiptId = appJson.get("reversalReceiptId").asLong();
        String revReceiptNo = appJson.get("reversalReceiptNumber").asText();

        BusinessLoanReceipt revReceipt = bizReceiptRepo.findById(revReceiptId).orElseThrow();
        assertThat(revReceipt.getAmount()).isEqualByComparingTo("-1000.00");
        assertThat(revReceipt.getReversesReceiptId()).isEqualTo(origReceiptId);
        BusinessJournalEntry origEntry = bizEntryRepo
            .findBySourceTableAndSourceIdAndEntryType("loan_receipt", origReceiptId, JournalEntryType.RECEIPT)
            .orElseThrow();
        BusinessJournalEntry revEntry = bizEntryRepo
            .findBySourceTableAndSourceIdAndEntryType("loan_receipt", revReceiptId, JournalEntryType.REVERSAL)
            .orElseThrow();
        assertThat(revEntry.getReversalOfEntryId()).isEqualTo(origEntry.getId());

        var origAllocs = bizAllocRepo.findByReceiptId(origReceiptId);
        var mirrorAllocs = bizAllocRepo.findByReceiptId(revReceiptId);
        assertThat(mirrorAllocs).hasSameSizeAs(origAllocs);
        for (int i = 0; i < origAllocs.size(); i++) {
            assertThat(mirrorAllocs.get(i).getKind()).isEqualTo(origAllocs.get(i).getKind());
            assertThat(mirrorAllocs.get(i).getInstallmentId()).isEqualTo(origAllocs.get(i).getInstallmentId());
            assertThat(mirrorAllocs.get(i).getChargeId()).isEqualTo(origAllocs.get(i).getChargeId());
            assertThat(mirrorAllocs.get(i).getAmount()).isEqualByComparingTo(origAllocs.get(i).getAmount().negate());
        }

        List<AuditLog> reverseAudits = auditLogRepository.findAll().stream()
            .filter(a -> "loan_receipt".equals(a.getTableName()) && a.getAction() == AuditAction.REVERSE)
            .toList();
        assertThat(reverseAudits).hasSize(1);
        assertThat(reverseAudits.get(0).getRowId()).isEqualTo(origReceiptId);

        mockMvc.perform(get("/api/receipts/" + origReceiptId)
                .with(authentication(auth(makerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
                    CollectionPermissions.COLLECTION_VIEW, DataScope.ALL)))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("REVERSED"))
            .andExpect(jsonPath("$.reversedByReceiptNumber").value(revReceiptNo))
            .andExpect(jsonPath("$.reversedByReceiptDate").value("2026-02-22"))
            .andExpect(jsonPath("$.reversedByReason").value("CORRECTION: Posted to the wrong loan account"))
            .andExpect(jsonPath("$.reversedByUserName").isString());

        mockMvc.perform(get("/api/receipts/" + revReceiptId)
                .with(authentication(auth(makerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
                    CollectionPermissions.COLLECTION_VIEW, DataScope.ALL)))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.journalEntryId").value(revEntry.getId()));

        TrialBalance afterReversalTb = journalService.trialBalance(LoanType.BUSINESS, LocalDate.of(2026, 2, 22));
        for (int i = 0; i < beforeReceiptTb.rows().size(); i++) {
            TrialBalanceRow b = beforeReceiptTb.rows().get(i);
            TrialBalanceRow a = afterReversalTb.rows().get(i);
            assertThat(a.balance()).isEqualByComparingTo(b.balance());
            if (b.accountCode().equals(AccountCode.CASH_IN_HAND.code())) {
                assertThat(a.balance()).isEqualByComparingTo("0.00");
            }
        }

        assertThat(bizReceiptRepo.findLatestPostedReceiptDate(businessLoanId)).isEmpty();

        BusinessLoanAccount restoredLoan = bizAccountRepo.findById(businessLoanId).orElseThrow();
        assertThat(restoredLoan.getCachedOutstanding()).isEqualByComparingTo("11850.00");
        List<BusinessLoanInstallment> instsAfter = bizInstRepo.findByLoanIdOrderBySeqNo(businessLoanId);
        LocalDate revDate = LocalDate.of(2026, 2, 22);
        Set<Long> touchedInstIds = origAllocs.stream()
            .map(a -> a.getInstallmentId())
            .filter(java.util.Objects::nonNull)
            .collect(java.util.stream.Collectors.toSet());
        assertThat(touchedInstIds).isNotEmpty();
        assertThat(instsAfter).allSatisfy(inst -> {
            assertThat(inst.getPaidAmount()).isEqualByComparingTo("0.00");
            assertThat(inst.getPaidOn()).isNull();
            if (touchedInstIds.contains(inst.getId()) && inst.getDueDate().isBefore(revDate)) {
                assertThat(inst.getStatus()).isEqualTo(com.shreenidhi.microfin.ledger.domain.InstallmentStatus.OVERDUE);
            } else {
                assertThat(inst.getStatus()).isEqualTo(com.shreenidhi.microfin.ledger.domain.InstallmentStatus.PENDING);
            }
        });
    }

    @Test // I4, I5, I6, I7, I8, I12, I14
    void permissionsScopeWindowConflictRejectCancelAndList() throws Exception {
        ReceiptResponse posted = postReceipt(businessLoanId, "200.00", "CASH", null, agentId);
        Long rcptId = posted.id();

        mockMvc.perform(post("/api/receipts/" + rcptId + "/reversal-requests")
                .with(authentication(auth(makerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
                    CollectionPermissions.COLLECTION_VIEW, DataScope.ALL))))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\":\"CORRECTION\",\"reason\":\"Missing request action\"}"))
            .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/receipt-reversals")
                .with(authentication(auth(makerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
                    CollectionPermissions.COLLECTION_VIEW, DataScope.ALL)))))
            .andExpect(status().isForbidden());

        ReceiptResponse otherRcpt = postReceipt(otherBranchLoanId, "200.00", "CASH", null, otherAgentId);
        mockMvc.perform(post("/api/receipts/" + otherRcpt.id() + "/reversal-requests")
                .with(authentication(auth(makerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
                    ReversalPermissions.COLLECTION_REVERSAL_REQUEST, DataScope.BRANCH))))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\":\"CORRECTION\",\"reason\":\"Other branch loan test\"}"))
            .andExpect(status().isNotFound());

        clock.setDate(LocalDate.of(2026, 2, 20).plusDays(400));
        MvcResult r1 = mockMvc.perform(post("/api/receipts/" + rcptId + "/reversal-requests")
                .with(authentication(auth(makerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
                    ReversalPermissions.COLLECTION_REVERSAL_REQUEST, DataScope.BRANCH))))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\":\"CORRECTION\",\"reason\":\"Old receipt window zero\"}"))
            .andExpect(status().isCreated())
            .andReturn();
        Long req1Id = objectMapper.readTree(r1.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(post("/api/receipts/" + rcptId + "/reversal-requests")
                .with(authentication(auth(checkerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
                    ReversalPermissions.COLLECTION_REVERSAL_REQUEST, DataScope.BRANCH))))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\":\"CORRECTION\",\"reason\":\"Duplicate pending request\"}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("REVERSAL_ALREADY_PENDING"));

        // I14: OWN & BRANCH scope filtering
        MvcResult otherReqRes = mockMvc.perform(post("/api/receipts/" + otherRcpt.id() + "/reversal-requests")
                .with(authentication(auth(checkerId, LoanType.BUSINESS, Set.of(otherBranchId), Map.of(
                    ReversalPermissions.COLLECTION_REVERSAL_REQUEST, DataScope.BRANCH))))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\":\"CORRECTION\",\"reason\":\"Other branch pending request\"}"))
            .andExpect(status().isCreated())
            .andReturn();
        Long otherReqId = objectMapper.readTree(otherReqRes.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(get("/api/receipt-reversals?status=PENDING")
                .with(authentication(auth(makerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
                    ReversalPermissions.COLLECTION_REVERSAL_VIEW, DataScope.OWN,
                    ReversalPermissions.COLLECTION_REVERSAL_APPROVE, DataScope.BRANCH)))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.content[0].id").value(req1Id))
            .andExpect(jsonPath("$.content[0].canDecide").value(false));

        mockMvc.perform(get("/api/receipt-reversals?status=PENDING")
                .with(authentication(auth(checkerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
                    ReversalPermissions.COLLECTION_REVERSAL_VIEW, DataScope.BRANCH)))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.content[0].id").value(req1Id));
        assertThat(otherReqId).isNotEqualTo(req1Id);

        // I5: missing approve permission -> 403 on approve and reject
        mockMvc.perform(post("/api/receipt-reversals/" + req1Id + "/approve")
                .with(authentication(auth(checkerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
                    ReversalPermissions.COLLECTION_REVERSAL_VIEW, DataScope.ALL)))))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/receipt-reversals/" + req1Id + "/reject")
                .with(authentication(auth(checkerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
                    ReversalPermissions.COLLECTION_REVERSAL_VIEW, DataScope.ALL))))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"note\":\"No approve permission\"}"))
            .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/receipt-reversals/" + req1Id + "/approve")
                .with(authentication(auth(makerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
                    ReversalPermissions.COLLECTION_REVERSAL_REQUEST, DataScope.ALL,
                    ReversalPermissions.COLLECTION_REVERSAL_APPROVE, DataScope.BRANCH))))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"note\":\"Self approve\"}"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("REVERSAL_SELF_APPROVAL"));

        mockMvc.perform(post("/api/receipt-reversals/" + req1Id + "/reject")
                .with(authentication(auth(checkerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
                    ReversalPermissions.COLLECTION_REVERSAL_APPROVE, DataScope.BRANCH))))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"note\":\"Customer confirmed payment\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("REJECTED"));
        assertThat(bizReceiptRepo.findByLoanIdOrderByReceiptDateAscIdAsc(businessLoanId)).hasSize(1);
        assertThat(auditLogRepository.findAll().stream()
            .filter(a -> "receipt_reversal_request".equals(a.getTableName())
                && a.getAction() == AuditAction.UPDATE
                && req1Id.equals(a.getRowId())))
            .hasSize(1);

        updateSetting(ReversalSettings.REVERSAL_WINDOW_DAYS, "7");
        clock.setDate(LocalDate.of(2026, 2, 20).plusDays(8));
        mockMvc.perform(post("/api/receipts/" + rcptId + "/reversal-requests")
                .with(authentication(auth(makerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
                    ReversalPermissions.COLLECTION_REVERSAL_REQUEST, DataScope.BRANCH))))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\":\"CORRECTION\",\"reason\":\"Window passed check\"}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("REVERSAL_WINDOW_PASSED"));

        updateSetting(ReversalSettings.REVERSAL_WINDOW_DAYS, "0");
        MvcResult r2 = mockMvc.perform(post("/api/receipts/" + rcptId + "/reversal-requests")
                .with(authentication(auth(makerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
                    ReversalPermissions.COLLECTION_REVERSAL_REQUEST, DataScope.ALL))))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\":\"CORRECTION\",\"reason\":\"Cancel test request\"}"))
            .andExpect(status().isCreated())
            .andReturn();
        Long req2Id = objectMapper.readTree(r2.getResponse().getContentAsString()).get("id").asLong();

        long cancelAllocsBefore = bizAllocRepo.count();
        long cancelEntriesBefore = bizEntryRepo.count();
        long cancelChargesBefore = bizChargeRepo.count();
        mockMvc.perform(post("/api/receipt-reversals/" + req2Id + "/cancel")
                .with(authentication(auth(makerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
                    ReversalPermissions.COLLECTION_REVERSAL_REQUEST, DataScope.ALL)))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("CANCELLED"));
        // §11 I12: cancel, like reject, writes no money rows and one UPDATE audit row.
        assertThat(bizReceiptRepo.findByLoanIdOrderByReceiptDateAscIdAsc(businessLoanId)).hasSize(1);
        assertThat(bizAllocRepo.count()).isEqualTo(cancelAllocsBefore);
        assertThat(bizEntryRepo.count()).isEqualTo(cancelEntriesBefore);
        assertThat(bizChargeRepo.count()).isEqualTo(cancelChargesBefore);
        assertThat(auditLogRepository.findAll().stream()
            .filter(a -> "receipt_reversal_request".equals(a.getTableName())
                && a.getAction() == AuditAction.UPDATE
                && req2Id.equals(a.getRowId())))
            .hasSize(1);

        MvcResult r3 = mockMvc.perform(post("/api/receipts/" + rcptId + "/reversal-requests")
                .with(authentication(auth(makerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
                    ReversalPermissions.COLLECTION_REVERSAL_REQUEST, DataScope.ALL))))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\":\"CORRECTION\",\"reason\":\"Admin self approval test\"}"))
            .andExpect(status().isCreated())
            .andReturn();
        Long req3Id = objectMapper.readTree(r3.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(post("/api/receipt-reversals/" + req3Id + "/approve")
                .with(authentication(auth(makerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
                    ReversalPermissions.COLLECTION_REVERSAL_REQUEST, DataScope.ALL,
                    ReversalPermissions.COLLECTION_REVERSAL_APPROVE, DataScope.ALL))))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"note\":\"Admin override\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("APPROVED"))
            .andExpect(jsonPath("$.selfApproved").value(true));
    }

    @Test // I9, I19
    void chequeBounceChargeAndReferenceReuse() throws Exception {
        BusinessLoanCharge penalty = new BusinessLoanCharge();
        penalty.setLoanId(businessLoanId);
        penalty.setChargeType(ChargeType.PENALTY);
        penalty.setAmount(new BigDecimal("50.00"));
        penalty.setChargedOn(LocalDate.of(2026, 2, 16));
        penalty.setPeriodKey("2026-02-16");
        penalty.setReason("Prior penalty");
        penalty.setApprovedBy(SystemUser.ID);
        bizChargeRepo.save(penalty);

        updateSetting(ReversalSettings.BOUNCE_CHARGE, "250.00");
        ReceiptResponse chq = postReceipt(businessLoanId, "500.00", "CHEQUE", "123456", agentId);

        MvcResult reqRes = mockMvc.perform(post("/api/receipts/" + chq.id() + "/reversal-requests")
                .with(authentication(auth(makerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
                    ReversalPermissions.COLLECTION_REVERSAL_REQUEST, DataScope.ALL))))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\":\"CHEQUE_BOUNCE\",\"reason\":\"Cheque returned unpaid\"}"))
            .andExpect(status().isCreated())
            .andReturn();
        Long reqId = objectMapper.readTree(reqRes.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(post("/api/receipt-reversals/" + reqId + "/approve")
                .with(authentication(auth(checkerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
                    ReversalPermissions.COLLECTION_REVERSAL_APPROVE, DataScope.ALL))))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.bounceCharge").value(250.00));

        mockMvc.perform(get("/api/loans/" + businessLoanId + "/dues")
                .with(authentication(auth(makerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
                    CollectionPermissions.COLLECTION_RECORD, DataScope.ALL)))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.chargesDue").value(300.00));

        ReceiptResponse next = postReceipt(businessLoanId, "300.00", "CASH", null, agentId);
        assertThat(next.penaltyApplied()).isEqualByComparingTo("300.00");

        String replayReqId = UUID.randomUUID().toString();
        mockMvc.perform(post("/api/loans/" + businessLoanId + "/receipts")
                .with(authentication(auth(makerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
                    CollectionPermissions.COLLECTION_RECORD, DataScope.ALL))))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestId\":\"" + replayReqId + "\",\"amount\":200.00,\"mode\":\"CHEQUE\",\"reference\":\"123456\"}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.reference").value("123456/2"));

        mockMvc.perform(post("/api/loans/" + businessLoanId + "/receipts")
                .with(authentication(auth(makerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
                    CollectionPermissions.COLLECTION_RECORD, DataScope.ALL))))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestId\":\"" + replayReqId + "\",\"amount\":200.00,\"mode\":\"CHEQUE\",\"reference\":\"123456\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.replayed").value(true))
            .andExpect(jsonPath("$.reference").value("123456/2"));

        mockMvc.perform(post("/api/loans/" + businessLoanId + "/receipts")
                .with(authentication(auth(makerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
                    CollectionPermissions.COLLECTION_RECORD, DataScope.ALL))))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestId\":\"" + UUID.randomUUID() + "\",\"amount\":200.00,\"mode\":\"CHEQUE\",\"reference\":\"123456\"}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("REFERENCE_ALREADY_USED"));
    }

    @Test // I10, I11
    void reopenClosedLoanAndRefuseWrittenOffOnApprove() throws Exception {
        List<BusinessLoanInstallment> insts = bizInstRepo.findByLoanIdOrderBySeqNo(businessLoanId);
        BigDecimal total = insts.stream()
            .map(BusinessLoanInstallment::getAmountDue)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        ReceiptResponse closing = postReceipt(businessLoanId, total.toPlainString(), "CASH", null, agentId);
        BusinessLoanAccount closedLoan = bizAccountRepo.findById(businessLoanId).orElseThrow();
        assertThat(closedLoan.getStatus()).isEqualTo(LoanStatus.CLOSED);
        assertThat(closedLoan.getClosedOn()).isNotNull();

        MvcResult reqRes = mockMvc.perform(post("/api/receipts/" + closing.id() + "/reversal-requests")
                .with(authentication(auth(makerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
                    ReversalPermissions.COLLECTION_REVERSAL_REQUEST, DataScope.ALL))))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\":\"CORRECTION\",\"reason\":\"Reopen closed loan test\"}"))
            .andExpect(status().isCreated())
            .andReturn();
        Long reqId = objectMapper.readTree(reqRes.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(post("/api/receipt-reversals/" + reqId + "/approve")
                .with(authentication(auth(checkerId, LoanType.BUSINESS, Set.of(branchId), Map.of(
                    ReversalPermissions.COLLECTION_REVERSAL_APPROVE, DataScope.ALL))))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isOk());

        BusinessLoanAccount reopened = bizAccountRepo.findById(businessLoanId).orElseThrow();
        assertThat(reopened.getStatus()).isIn(LoanStatus.ACTIVE, LoanStatus.OVERDUE);
        assertThat(reopened.getClosedOn()).isNull();
        assertThat(bizHistoryRepo.findByLoanIdOrderByChangedAtDescIdDesc(businessLoanId))
            .anyMatch(h -> h.getReason() != null && h.getReason().startsWith("Reopened:"));

        ReceiptResponse r2 = postReceipt(otherBranchLoanId, "100.00", "CASH", null, otherAgentId);
        MvcResult req2Res = mockMvc.perform(post("/api/receipts/" + r2.id() + "/reversal-requests")
                .with(authentication(auth(makerId, LoanType.BUSINESS, Set.of(otherBranchId), Map.of(
                    ReversalPermissions.COLLECTION_REVERSAL_REQUEST, DataScope.ALL))))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\":\"CORRECTION\",\"reason\":\"Before write off request\"}"))
            .andExpect(status().isCreated())
            .andReturn();
        Long req2Id = objectMapper.readTree(req2Res.getResponse().getContentAsString()).get("id").asLong();

        MvcResult previewRes = mockMvc.perform(get("/api/loans/" + otherBranchLoanId + "/write-off/preview")
                .with(authentication(auth(checkerId, LoanType.BUSINESS, Set.of(otherBranchId), Map.of(
                    LoanStatusPermissions.LOAN_WRITE_OFF, DataScope.ALL)))))
            .andExpect(status().isOk())
            .andReturn();
        BigDecimal maxCol = objectMapper.readTree(previewRes.getResponse().getContentAsString()).get("total").decimalValue();

        mockMvc.perform(post("/api/loans/" + otherBranchLoanId + "/write-off")
                .with(authentication(auth(checkerId, LoanType.BUSINESS, Set.of(otherBranchId), Map.of(
                    LoanStatusPermissions.LOAN_WRITE_OFF, DataScope.ALL))))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedTotal\":" + maxCol + ",\"comment\":\"Defaulted borrower\"}"))
            .andExpect(status().isCreated());

        mockMvc.perform(post("/api/receipt-reversals/" + req2Id + "/approve")
                .with(authentication(auth(checkerId, LoanType.BUSINESS, Set.of(otherBranchId), Map.of(
                    ReversalPermissions.COLLECTION_REVERSAL_APPROVE, DataScope.ALL))))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("LOAN_NOT_REVERSIBLE"));

        assertThat(bizReqRepo.findById(req2Id).orElseThrow().getStatus()).isEqualTo(ReversalStatus.PENDING);
    }

    @Test // I16, I17
    void groupLoanBounceAndV20SeedsAndGrants() throws Exception {
        ReceiptResponse grpChq = postGroupReceipt(groupLoanId, "200.00", "CHEQUE", "G-998877", agentId);
        MvcResult reqRes = mockMvc.perform(post("/api/receipts/" + grpChq.id() + "/reversal-requests")
                .with(authentication(auth(makerId, LoanType.GROUP, Set.of(branchId), Map.of(
                    ReversalPermissions.COLLECTION_REVERSAL_REQUEST, DataScope.ALL))))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"kind\":\"CHEQUE_BOUNCE\",\"reason\":\"Group cheque bounced\"}"))
            .andExpect(status().isCreated())
            .andReturn();
        Long reqId = objectMapper.readTree(reqRes.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(post("/api/receipt-reversals/" + reqId + "/approve")
                .with(authentication(auth(checkerId, LoanType.GROUP, Set.of(branchId), Map.of(
                    ReversalPermissions.COLLECTION_REVERSAL_APPROVE, DataScope.ALL))))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("APPROVED"));

        assertThat(grpReceiptRepo.findByLoanIdOrderByReceiptDateAscIdAsc(groupLoanId)).hasSize(2);
        assertThat(bizReceiptRepo.findAll()).isEmpty();

        Integer permCount = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.permission WHERE code IN "
                + "('collection.reversal.view','collection.reversal.request','collection.reversal.approve')",
            Integer.class);
        assertThat(permCount).isEqualTo(3);

        // §11 I17: seed values (kind, parent, scope_applies), not only the count.
        List<Map<String, Object>> perms = appJdbc.queryForList(
            "SELECT p.code, p.kind, parent.code AS parent_code, p.scope_applies "
                + "FROM sn_core.permission p LEFT JOIN sn_core.permission parent ON parent.id = p.parent_id "
                + "WHERE p.code IN ('collection.reversal.view','collection.reversal.request','collection.reversal.approve') "
                + "ORDER BY p.code");
        assertThat(perms).extracting(m -> m.get("code"), m -> m.get("kind"), m -> m.get("parent_code"),
                m -> m.get("scope_applies"))
            .containsExactly(
                tuple("collection.reversal.approve", "BUTTON", "collection.reversal.view", true),
                tuple("collection.reversal.request", "BUTTON", "collection.reversal.view", true),
                tuple("collection.reversal.view", "SCREEN", null, true));

        Integer adminGrants = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.role_permission rp "
                + "JOIN sn_core.roles r ON r.id = rp.role_id "
                + "JOIN sn_core.permission p ON p.id = rp.permission_id "
                + "WHERE r.code = 'ADMIN' AND rp.scope = 'ALL' "
                + "AND p.code IN ('collection.reversal.view','collection.reversal.request','collection.reversal.approve')",
            Integer.class);
        assertThat(adminGrants).isEqualTo(3);

        Integer menuCount = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.menu_item WHERE item_key = 'receipt-reversals' AND path = '/app/collection/reversals'",
            Integer.class);
        assertThat(menuCount).isEqualTo(1);

        Integer settingCount = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.app_setting WHERE setting_key IN "
                + "('receipt.reversal_window_days','receipt.bounce_window_days','receipt.bounce_charge')",
            Integer.class);
        assertThat(settingCount).isEqualTo(3);

        appJdbc.update("UPDATE sn_business.receipt_reversal_request SET reason = 'noop' WHERE id = -1");
        assertThatThrownBy(() ->
            appJdbc.update("UPDATE sn_business.loan_receipt SET amount = 0 WHERE id = -1"))
            .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() ->
            appJdbc.update("DELETE FROM sn_business.loan_receipt WHERE id = -1"))
            .isInstanceOf(DataAccessException.class);
    }

    private ReceiptResponse postReceipt(Long loanId, String amt, String mode, String ref, Long collectedBy) {
        CurrentUser user = new CurrentUser(
            makerId, "maker", "Maker", LoanType.BUSINESS, Set.of(branchId),
            Map.of(
                CollectionPermissions.COLLECTION_RECORD, DataScope.ALL,
                CollectionPermissions.COLLECTION_RECORD_FOR_OTHER, DataScope.ALL));
        return postingService.postReceipt(
            new ReceiptCommand(
                loanId, UUID.randomUUID().toString(), new BigDecimal(amt), mode, ref, false,
                null, null, collectedBy, null, null),
            user);
    }

    private ReceiptResponse postGroupReceipt(Long loanId, String amt, String mode, String ref, Long collectedBy) {
        CurrentUser user = new CurrentUser(
            makerId, "maker", "Maker", LoanType.GROUP, Set.of(branchId),
            Map.of(
                CollectionPermissions.COLLECTION_RECORD, DataScope.ALL,
                CollectionPermissions.COLLECTION_RECORD_FOR_OTHER, DataScope.ALL));
        return postingService.postReceipt(
            new ReceiptCommand(
                loanId, UUID.randomUUID().toString(), new BigDecimal(amt), mode, ref, false,
                null, null, collectedBy, null, null),
            user);
    }

    private void updateSetting(String key, String value) {
        long ver = appSettings.listAll().stream()
            .filter(s -> s.key().equals(key))
            .findFirst().orElseThrow().version();
        appSettings.update(key, new UpdateAppSettingRequest(value, ver));
    }

    private Long createUser(String first, String last, String email, Long bId) {
        UserLogin login = new UserLogin();
        login.setUsername(email);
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
        ub.setBranchId(bId);
        ub.setPrimaryBranch(true);
        userBranchRepository.saveAndFlush(ub);
        return user.getId();
    }

    private Long createDisbursedBusinessLoan(Long appId, String loanNumber, Long bId) {
        ScheduleRequest req = new ScheduleRequest(
            new BigDecimal("10000.00"), new BigDecimal("1.5"), RateBasis.MONTHLY,
            InterestMethod.FLAT, 12, RepaymentFrequency.DAILY,
            DISBURSED_ON, null, false, false, d -> false);

        long borrowerId = TestCustomers.insert(appJdbc, bId);
        BusinessLoanAccount loan = new BusinessLoanAccount();
        loan.setApplicationId(TestBusinessApplications.insert(appJdbc, borrowerId, bId, blStdId));
        loan.setLoanNumber(loanNumber);
        loan.setBorrowerId(borrowerId);
        loan.setBranchId(bId);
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

        scheduleService.write(LoanType.BUSINESS, loan.getId(), req);
        Long bizLoanId = loan.getId();
        transactionTemplate.executeWithoutResult(status ->
            journalService.postDisbursement(
                LoanType.BUSINESS, bizLoanId, new BigDecimal("10000.00"),
                new BigDecimal("1800.00"), PaymentMode.BANK_TRANSFER, DISBURSED_ON, "DISB-" + loanNumber));
        return bizLoanId;
    }

    private Long createDisbursedGroupLoan(Long appId, String loanNumber, Long bId) {
        ScheduleRequest req = new ScheduleRequest(
            new BigDecimal("25000.00"), new BigDecimal("1.5"), RateBasis.MONTHLY,
            InterestMethod.FLAT, 12, RepaymentFrequency.WEEKLY,
            DISBURSED_ON, LocalDate.of(2026, 1, 22), false, false, d -> false);

        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        long memberId = TestGroupApplications.insertMember(migrateJdbc, bId);
        GroupLoanAccount loan = new GroupLoanAccount();
        loan.setApplicationId(TestGroupApplications.insert(migrateJdbc, memberId, bId, glStdId));
        loan.setLoanNumber(loanNumber);
        loan.setBorrowerId(memberId);
        loan.setBranchId(bId);
        loan.setProductId(glStdId);
        loan.setPrincipal(new BigDecimal("25000.00"));
        loan.setInterestRate(new BigDecimal("1.5000"));
        loan.setRateBasis(RateBasis.MONTHLY);
        loan.setTenureMonths(12);
        loan.setRepaymentFrequency(RepaymentFrequency.WEEKLY);
        loan.setTotalInterest(new BigDecimal("4500.00"));
        loan.setTotalReceivable(new BigDecimal("29500.00"));
        loan.setInstalmentAmount(new BigDecimal("567.31"));
        loan.setInstalmentCount(52);
        loan.setDisbursedOn(DISBURSED_ON);
        loan.setStartDate(LocalDate.of(2026, 1, 22));
        loan.setEndDate(LocalDate.of(2027, 1, 14));
        loan.setStatus(LoanStatus.ACTIVE);
        loan.setStatusChangedAt(LocalDateTime.of(2026, 1, 15, 10, 0));
        loan.setCachedOutstanding(new BigDecimal("29500.00"));
        loan = grpAccountRepo.saveAndFlush(loan);

        scheduleService.write(LoanType.GROUP, loan.getId(), req);
        Long grpLoanId = loan.getId();
        transactionTemplate.executeWithoutResult(status ->
            journalService.postDisbursement(
                LoanType.GROUP, grpLoanId, new BigDecimal("25000.00"),
                new BigDecimal("4500.00"), PaymentMode.BANK_TRANSFER, DISBURSED_ON, "DISB-" + loanNumber));
        return grpLoanId;
    }

    private static Authentication auth(
        Long userId,
        LoanType loanType,
        Set<Long> branchIds,
        Map<String, DataScope> actions
    ) {
        return AccessAuthentications.from(
            new AccessClaims(userId, loanType, branchIds, actions), "user" + userId, "User " + userId);
    }
}
