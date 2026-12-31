package com.shreenidhi.microfin.ledger.posting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.business.applications.TestBusinessApplications;
import com.shreenidhi.microfin.business.customers.TestCustomers;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.AccessAuthentications;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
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
import com.shreenidhi.microfin.core.notify.OutboxDispatchJob;
import com.shreenidhi.microfin.core.notify.domain.Channel;
import com.shreenidhi.microfin.core.notify.domain.NotificationOutbox;
import com.shreenidhi.microfin.core.notify.domain.NotificationOutboxRepository;
import com.shreenidhi.microfin.core.notify.domain.OutboxStatus;
import com.shreenidhi.microfin.core.products.domain.LoanProductRepository;
import com.shreenidhi.microfin.group.applications.TestGroupApplications;
import com.shreenidhi.microfin.ledger.domain.InstallmentStatus;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import com.shreenidhi.microfin.ledger.domain.ReceiptStatus;
import com.shreenidhi.microfin.ledger.domain.RepaymentFrequency;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallment;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanReceipt;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanReceiptRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccount;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanReceipt;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanReceiptRepository;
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

/** Integration tests I1–I10 for T-48 receipt SMS/WhatsApp messaging via outbox. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, ReceiptMessageIntegrationTest.FixedClockConfig.class})
@ActiveProfiles("test")
class ReceiptMessageIntegrationTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock fixedT48Clock() {
            return Clock.fixed(Instant.parse("2026-02-20T05:00:00Z"), AppTime.IST);
        }
    }

    private static final LocalDate TODAY = LocalDate.of(2026, 2, 20);

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired MySQLContainer mysqlContainer;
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
    @Autowired GroupLoanAccountRepository groupAccounts;
    @Autowired GroupLoanReceiptRepository groupReceipts;
    @Autowired NotificationOutboxRepository outboxRepository;
    @Autowired AuditLogRepository auditLogRepository;
    @Autowired OutboxDispatchJob outboxDispatchJob;

    private JdbcTemplate migrateJdbc;
    private Branch branch1;
    private Branch branch2;
    private User staff1;
    private BusinessLoanAccount bizLoan1;
    private BusinessLoanAccount bizLoan2;
    private GroupLoanAccount grpLoan1;
    private BusinessLoanReceipt bizReceipt;
    private BusinessLoanReceipt reversedReceipt;
    private BusinessLoanReceipt otherBranchReceipt;
    private GroupLoanReceipt grpReceipt;
    private long customer1Id;

    @BeforeEach
    void setUp() {
        migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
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
        staff1 = createStaff("t48.staff1", branch1.getId());

        Long blStdId = loanProductRepository.findByLoanTypeAndActiveTrueOrderByNameAsc(LoanType.BUSINESS).stream()
            .filter(p -> "BL-STD".equals(p.getCode()))
            .findFirst().orElseThrow().getId();
        Long glStdId = loanProductRepository.findByLoanTypeAndActiveTrueOrderByNameAsc(LoanType.GROUP).stream()
            .filter(p -> "GL-STD".equals(p.getCode()))
            .findFirst().orElseThrow().getId();

        customer1Id = TestCustomers.insert(migrateJdbc, branch1.getId());
        long customer2Id = TestCustomers.insert(migrateJdbc, branch2.getId());
        bizLoan1 = createBusinessLoan(customer1Id, "B001/25-26/00001", branch1.getId(), blStdId);
        bizLoan2 = createBusinessLoan(customer2Id, "B002/25-26/00001", branch2.getId(), blStdId);
        grpLoan1 = createGroupLoan("G001/25-26/00001", branch1.getId(), glStdId);

        bizReceipt = saveBusinessReceipt(bizLoan1.getId(), "B001/25-26/R0001", ReceiptStatus.POSTED);
        reversedReceipt = saveBusinessReceipt(bizLoan1.getId(), "B001/25-26/R0002", ReceiptStatus.REVERSED);
        otherBranchReceipt = saveBusinessReceipt(bizLoan2.getId(), "B002/25-26/R0001", ReceiptStatus.POSTED);
        grpReceipt = saveGroupReceipt(grpLoan1.getId(), "G001/25-26/R0001");

        migrateJdbc.update(
            "UPDATE sn_core.app_setting SET setting_value = 'NONE' WHERE setting_key = 'notify.receipt.auto_channel'");
    }

    @AfterEach
    void tearDown() {
        JobActor.clear();
        SecurityContextHolder.clearContext();
        cleanAll();
    }

    @Test // I1, I2, I3
    void authorizationAndScopeChecks() throws Exception {
        mockMvc.perform(post("/api/receipts/{id}/messages", bizReceipt.getId())
                .with(authentication(auth(staff1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
                    Map.of(CollectionPermissions.COLLECTION_VIEW, DataScope.ALL))))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"channel":"SMS","language":"en"}
                    """))
            .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/receipts/{id}/messages", bizReceipt.getId())
                .with(authentication(auth(staff1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
                    Map.of(CollectionPermissions.COLLECTION_RECEIPT_SEND, DataScope.ALL)))))
            .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/receipts/{id}/messages", otherBranchReceipt.getId())
                .with(authentication(auth(staff1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
                    Map.of(CollectionPermissions.COLLECTION_RECEIPT_SEND, DataScope.BRANCH))))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"channel":"SMS","language":"en"}
                    """))
            .andExpect(status().isNotFound());
    }

    @Test // I4, I5
    void manualSendEnqueuesAuditsAndEnforcesCooldown() throws Exception {
        Authentication admin = auth(staff1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
            Map.of(
                CollectionPermissions.COLLECTION_VIEW, DataScope.ALL,
                CollectionPermissions.COLLECTION_RECEIPT_SEND, DataScope.ALL));

        MvcResult res = mockMvc.perform(post("/api/receipts/{id}/messages", bizReceipt.getId())
                .with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"channel":"SMS","language":"kn"}
                    """))
            .andExpect(status().isAccepted())
            .andExpect(jsonPath("$.channel").value("SMS"))
            .andExpect(jsonPath("$.status").value("PENDING"))
            .andExpect(jsonPath("$.language").value("kn"))
            .andExpect(jsonPath("$.maskedRecipient").value(org.hamcrest.Matchers.startsWith("******")))
            .andReturn();

        String responseBody = res.getResponse().getContentAsString();
        JsonNode json = objectMapper.readTree(responseBody);
        long outboxId = json.get("id").asLong();
        String rawPhone = migrateJdbc.queryForObject(
            "SELECT phone FROM sn_business.customer WHERE id = ?", String.class, customer1Id);
        assertThat(json.get("maskedRecipient").asText()).isEqualTo("******" + rawPhone.substring(6));
        assertThat(responseBody).doesNotContain(rawPhone);

        NotificationOutbox row = outboxRepository.findById(outboxId).orElseThrow();
        assertThat(row.getChannel()).isEqualTo(Channel.SMS);
        assertThat(row.getStatus()).isEqualTo(OutboxStatus.PENDING);
        assertThat(row.getToAddress()).isEqualTo("+91" + rawPhone);
        assertThat(row.getPayloadJson()).contains("BUSINESS:" + bizReceipt.getId());

        List<AuditLog> audits = auditLogRepository.findAll();
        assertThat(audits).anySatisfy(a -> {
            assertThat(a.getAction()).isEqualTo(AuditAction.INSERT);
            assertThat(a.getSchemaName()).isEqualTo("sn_core");
            assertThat(a.getTableName()).isEqualTo("notification_outbox");
            assertThat(a.getRowId()).isEqualTo(outboxId);
            assertThat(a.getReason()).isEqualTo("Manual SMS receipt send for " + bizReceipt.getReceiptNumber());
        });

        // I5: duplicate within 60 seconds -> 409 MESSAGE_COOLDOWN_ACTIVE
        mockMvc.perform(post("/api/receipts/{id}/messages", bizReceipt.getId())
                .with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"channel":"SMS","language":"kn"}
                    """))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("MESSAGE_COOLDOWN_ACTIVE"));

        // I5b: a FAILED row does not block immediate resend on the same channel
        migrateJdbc.update("UPDATE sn_core.notification_outbox SET status = 'FAILED' WHERE id = ?", outboxId);
        mockMvc.perform(post("/api/receipts/{id}/messages", bizReceipt.getId())
                .with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"channel":"SMS","language":"en"}
                    """))
            .andExpect(status().isAccepted())
            .andExpect(jsonPath("$.status").value("PENDING"));

        // I4b: omitting language defaults to the caller's saved preferred_language
        migrateJdbc.update("UPDATE sn_core.users SET preferred_language = 'kn' WHERE id = ?", staff1.getId());
        mockMvc.perform(post("/api/receipts/{id}/messages", bizReceipt.getId())
                .with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"channel":"WHATSAPP"}
                    """))
            .andExpect(status().isAccepted())
            .andExpect(jsonPath("$.language").value("kn"));
    }

    @Test // I6, I7
    void rejectsReversedReceiptAndInvalidPhone() throws Exception {
        Authentication admin = auth(staff1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
            Map.of(CollectionPermissions.COLLECTION_RECEIPT_SEND, DataScope.ALL));

        mockMvc.perform(post("/api/receipts/{id}/messages", reversedReceipt.getId())
                .with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"channel":"SMS"}
                    """))
            .andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value("RECEIPT_REVERSED"));

        migrateJdbc.update("UPDATE sn_business.customer SET phone = '12345' WHERE id = ?", customer1Id);
        mockMvc.perform(post("/api/receipts/{id}/messages", bizReceipt.getId())
                .with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"channel":"WHATSAPP"}
                    """))
            .andExpect(status().isUnprocessableEntity())
            .andExpect(jsonPath("$.code").value("BORROWER_PHONE_INVALID"));

        // Invalid channel (EMAIL) and unsupported language -> 400 Bad Request
        mockMvc.perform(post("/api/receipts/{id}/messages", bizReceipt.getId())
                .with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"channel":"EMAIL","language":"en"}
                    """))
            .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/receipts/{id}/messages", bizReceipt.getId())
                .with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"channel":"SMS","language":"fr"}
                    """))
            .andExpect(status().isBadRequest());
    }

    @Test // I8, I9
    void autoEnqueueDispatchesBothAndSkipsMissingPhoneWithoutRollingBack() throws Exception {
        Authentication actor = auth(staff1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
            Map.of(
                CollectionPermissions.COLLECTION_RECORD, DataScope.ALL,
                CollectionPermissions.COLLECTION_VIEW, DataScope.ALL));

        migrateJdbc.update(
            "UPDATE sn_core.app_setting SET setting_value = 'BOTH' WHERE setting_key = 'notify.receipt.auto_channel'");

        MvcResult postRes = mockMvc.perform(post("/api/loans/{id}/receipts", bizLoan1.getId())
                .with(authentication(actor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId":"t48-auto-both-0001","amount":"500.00","mode":"CASH"}
                    """))
            .andExpect(status().isCreated())
            .andReturn();
        long newReceiptId = objectMapper.readTree(postRes.getResponse().getContentAsString()).get("id").asLong();

        assertThat(outboxRepository.findByReceiptKey("BUSINESS:" + newReceiptId)).hasSize(2);
        int dispatched = outboxDispatchJob.dispatchBatch();
        assertThat(dispatched).isEqualTo(2);

        String rawPhone = migrateJdbc.queryForObject(
            "SELECT phone FROM sn_business.customer WHERE id = ?", String.class, customer1Id);
        MvcResult listRes = mockMvc.perform(get("/api/receipts/{id}/messages", newReceiptId)
                .with(authentication(actor)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].status").value("SENT"))
            .andExpect(jsonPath("$[1].status").value("SENT"))
            .andExpect(jsonPath("$[0].maskedRecipient").value(org.hamcrest.Matchers.startsWith("******")))
            .andExpect(jsonPath("$[1].maskedRecipient").value(org.hamcrest.Matchers.startsWith("******")))
            .andReturn();
        assertThat(listRes.getResponse().getContentAsString()).doesNotContain(rawPhone);

        // I9: missing/invalid phone does not roll back receipt posting
        migrateJdbc.update(
            "UPDATE sn_core.app_setting SET setting_value = 'SMS' WHERE setting_key = 'notify.receipt.auto_channel'");
        migrateJdbc.update("UPDATE sn_business.customer SET phone = '555' WHERE id = ?", customer1Id);

        MvcResult postInvalidRes = mockMvc.perform(post("/api/loans/{id}/receipts", bizLoan1.getId())
                .with(authentication(actor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"requestId":"t48-auto-nophone-0001","amount":"500.00","mode":"CASH"}
                    """))
            .andExpect(status().isCreated())
            .andReturn();
        long secondReceiptId = objectMapper.readTree(postInvalidRes.getResponse().getContentAsString())
            .get("id").asLong();
        assertThat(outboxRepository.findByReceiptKey("BUSINESS:" + secondReceiptId)).isEmpty();
    }

    @Test // I10
    void isolatesMessagesByWorkspaceReceiptKey() throws Exception {
        assertThat(bizReceipt.getId()).isEqualTo(grpReceipt.getId());
        Authentication bizAdmin = auth(staff1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
            Map.of(
                CollectionPermissions.COLLECTION_VIEW, DataScope.ALL,
                CollectionPermissions.COLLECTION_RECEIPT_SEND, DataScope.ALL));
        Authentication grpAdmin = auth(staff1.getId(), LoanType.GROUP, Set.of(branch1.getId()),
            Map.of(CollectionPermissions.COLLECTION_VIEW, DataScope.ALL));

        mockMvc.perform(post("/api/receipts/{id}/messages", bizReceipt.getId())
                .with(authentication(bizAdmin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"channel":"SMS","language":"en"}
                    """))
            .andExpect(status().isAccepted());

        mockMvc.perform(get("/api/receipts/{id}/messages", bizReceipt.getId())
                .with(authentication(bizAdmin)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1));

        mockMvc.perform(get("/api/receipts/{id}/messages", grpReceipt.getId())
                .with(authentication(grpAdmin)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(0));
    }

    private void cleanAll() {
        migrateJdbc.update("DELETE FROM sn_core.notification_outbox");
        migrateJdbc.update("DELETE FROM sn_core.audit_log");
        for (String schema : List.of("sn_business", "sn_group")) {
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
        migrateJdbc.execute("ALTER TABLE sn_business.loan_receipt AUTO_INCREMENT = 1");
        migrateJdbc.execute("ALTER TABLE sn_group.loan_receipt AUTO_INCREMENT = 1");
        migrateJdbc.update("DELETE FROM sn_business.application_file");
        migrateJdbc.update("DELETE FROM sn_business.guarantor");
        migrateJdbc.update("DELETE FROM sn_business.guarantor_lock");
        migrateJdbc.update("DELETE FROM sn_business.loan_application");
        migrateJdbc.update("DELETE FROM sn_business.customer_file");
        migrateJdbc.update("DELETE FROM sn_business.customer");
        migrateJdbc.update("DELETE FROM sn_group.member_loan_application");
        migrateJdbc.update("DELETE FROM sn_group.centre");
        migrateJdbc.update("DELETE FROM sn_group.member");
        migrateJdbc.update("DELETE FROM sn_core.number_sequence");
        migrateJdbc.update("DELETE FROM sn_core.user_branch");
        migrateJdbc.update("DELETE FROM sn_core.user_role WHERE user_id > 1");
        migrateJdbc.update("DELETE FROM sn_core.users WHERE id > 1");
        migrateJdbc.update("DELETE FROM sn_core.user_login WHERE id > 1");
        migrateJdbc.update("DELETE FROM sn_core.branch");
        migrateJdbc.update("DELETE FROM sn_core.region");
        migrateJdbc.update("DELETE FROM sn_core.state");
    }

    private Branch createBranch(Long regionId, String code, String name) {
        Branch branch = new Branch();
        branch.setRegionId(regionId);
        branch.setCode(code);
        branch.setName(name);
        branch.setLoanType(RoleLoanType.BOTH);
        branch.setActive(true);
        return branchRepository.saveAndFlush(branch);
    }

    private User createStaff(String username, Long branchId) {
        UserLogin login = new UserLogin();
        login.setUsername(username);
        login.setEmail(username + "@shreenidhi.local");
        login.setPasswordHash("$2a$10$dummyhashdummyhashdummyhashdummyhashdummyhashdummyhash");
        login = userLoginRepository.saveAndFlush(login);

        User user = new User();
        user.setLoginId(login.getId());
        user.setFirstName("Staff");
        user.setLastName("One");
        user.setActive(true);
        user = userRepository.saveAndFlush(user);

        UserBranch ub = new UserBranch();
        ub.setUserId(user.getId());
        ub.setBranchId(branchId);
        userBranchRepository.saveAndFlush(ub);
        return user;
    }

    private BusinessLoanAccount createBusinessLoan(Long customerId, String loanNumber, Long branchId, Long productId) {
        long appId = TestBusinessApplications.insert(migrateJdbc, customerId, branchId, productId);
        BusinessLoanAccount acc = new BusinessLoanAccount();
        acc.setApplicationId(appId);
        acc.setLoanNumber(loanNumber);
        acc.setBranchId(branchId);
        acc.setProductId(productId);
        acc.setBorrowerId(customerId);
        acc.setPrincipal(new BigDecimal("10000.00"));
        acc.setInterestRate(new BigDecimal("1.5000"));
        acc.setRateBasis(RateBasis.MONTHLY);
        acc.setTenureMonths(10);
        acc.setRepaymentFrequency(RepaymentFrequency.MONTHLY);
        acc.setTotalInterest(new BigDecimal("1500.00"));
        acc.setTotalReceivable(new BigDecimal("11500.00"));
        acc.setInstalmentAmount(new BigDecimal("1150.00"));
        acc.setInstalmentCount(1);
        acc.setDisbursedOn(LocalDate.of(2026, 1, 15));
        acc.setStartDate(LocalDate.of(2026, 2, 15));
        acc.setEndDate(LocalDate.of(2026, 11, 15));
        acc.setStatus(LoanStatus.ACTIVE);
        acc.setStatusChangedAt(LocalDateTime.of(2026, 1, 15, 10, 0));
        acc.setCachedOutstanding(new BigDecimal("11500.00"));
        acc = businessAccounts.saveAndFlush(acc);

        BusinessLoanInstallment inst = new BusinessLoanInstallment();
        inst.setLoanId(acc.getId());
        inst.setSeqNo(1);
        inst.setDueDate(TODAY);
        inst.setPrincipalDue(new BigDecimal("1000.00"));
        inst.setInterestDue(new BigDecimal("150.00"));
        inst.setAmountDue(new BigDecimal("1150.00"));
        inst.setPaidAmount(BigDecimal.ZERO);
        inst.setStatus(InstallmentStatus.PENDING);
        businessInstallments.saveAndFlush(inst);
        return acc;
    }

    private GroupLoanAccount createGroupLoan(String loanNumber, Long branchId, Long productId) {
        long memberId = TestGroupApplications.insertMember(migrateJdbc, branchId);
        long appId = TestGroupApplications.insert(migrateJdbc, memberId, branchId, productId);
        GroupLoanAccount acc = new GroupLoanAccount();
        acc.setApplicationId(appId);
        acc.setLoanNumber(loanNumber);
        acc.setBranchId(branchId);
        acc.setProductId(productId);
        acc.setBorrowerId(memberId);
        acc.setPrincipal(new BigDecimal("5000.00"));
        acc.setInterestRate(new BigDecimal("18.0000"));
        acc.setRateBasis(RateBasis.ANNUAL);
        acc.setTenureMonths(10);
        acc.setRepaymentFrequency(RepaymentFrequency.WEEKLY);
        acc.setTotalInterest(new BigDecimal("750.00"));
        acc.setTotalReceivable(new BigDecimal("5750.00"));
        acc.setInstalmentAmount(new BigDecimal("150.00"));
        acc.setInstalmentCount(10);
        acc.setDisbursedOn(LocalDate.of(2026, 1, 15));
        acc.setStartDate(LocalDate.of(2026, 1, 22));
        acc.setEndDate(LocalDate.of(2026, 11, 15));
        acc.setStatus(LoanStatus.ACTIVE);
        acc.setStatusChangedAt(LocalDateTime.of(2026, 1, 15, 10, 0));
        acc.setCachedOutstanding(new BigDecimal("5750.00"));
        return groupAccounts.saveAndFlush(acc);
    }

    private BusinessLoanReceipt saveBusinessReceipt(Long loanId, String receiptNo, ReceiptStatus status) {
        BusinessLoanReceipt r = new BusinessLoanReceipt();
        r.setLoanId(loanId);
        r.setReceiptNumber(receiptNo);
        r.setRequestId("req-" + UUID.randomUUID());
        r.setReceiptDate(TODAY);
        r.setAmount(new BigDecimal("500.00"));
        r.setMode(PaymentMode.CASH);
        r.setCollectedBy(staff1.getId());
        r.setRecordedBy(staff1.getId());
        r.setRecordedAt(LocalDateTime.of(2026, 2, 20, 10, 0));
        r.setStatus(status);
        r.setOutstandingAfter(new BigDecimal("11000.00"));
        r.setInstalmentDueAfter(new BigDecimal("650.00"));
        r.setChargesDueAfter(BigDecimal.ZERO);
        return businessReceipts.saveAndFlush(r);
    }

    private GroupLoanReceipt saveGroupReceipt(Long loanId, String receiptNo) {
        GroupLoanReceipt r = new GroupLoanReceipt();
        r.setLoanId(loanId);
        r.setReceiptNumber(receiptNo);
        r.setRequestId("req-" + UUID.randomUUID());
        r.setReceiptDate(TODAY);
        r.setAmount(new BigDecimal("150.00"));
        r.setMode(PaymentMode.CASH);
        r.setCollectedBy(staff1.getId());
        r.setRecordedBy(staff1.getId());
        r.setRecordedAt(LocalDateTime.of(2026, 2, 20, 10, 0));
        r.setStatus(ReceiptStatus.POSTED);
        r.setOutstandingAfter(new BigDecimal("5600.00"));
        r.setInstalmentDueAfter(BigDecimal.ZERO);
        r.setChargesDueAfter(BigDecimal.ZERO);
        return groupReceipts.saveAndFlush(r);
    }

    private static Authentication auth(
        Long userId,
        LoanType loanType,
        Set<Long> branchIds,
        Map<String, DataScope> grants
    ) {
        return AccessAuthentications.from(
            new AccessClaims(userId, loanType, branchIds, grants),
            "t48.user",
            "Test User");
    }
}
