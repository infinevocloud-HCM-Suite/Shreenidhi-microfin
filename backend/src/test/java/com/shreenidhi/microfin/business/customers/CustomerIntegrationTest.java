package com.shreenidhi.microfin.business.customers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.business.applications.TestBusinessApplications;
import com.shreenidhi.microfin.business.agents.domain.AgentLoanAssignment;
import com.shreenidhi.microfin.business.agents.domain.AgentLoanAssignmentRepository;
import com.shreenidhi.microfin.business.agents.domain.AssignmentKind;
import com.shreenidhi.microfin.business.customers.domain.Customer;
import com.shreenidhi.microfin.business.customers.domain.CustomerRepository;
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
import com.shreenidhi.microfin.core.products.domain.LoanProductRepository;
import com.shreenidhi.microfin.ledger.domain.InterestMethod;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import com.shreenidhi.microfin.ledger.domain.RepaymentFrequency;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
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
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Integration tests I1–I14, I17, I19 for T-33 business customer master and profile. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, CustomerIntegrationTest.FixedClockConfig.class})
@ActiveProfiles("test")
class CustomerIntegrationTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock fixedT33Clock() {
            return Clock.fixed(Instant.parse("2026-12-17T06:00:00Z"), AppTime.IST);
        }
    }

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 17);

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
    @Autowired CustomerRepository customerRepository;
    @Autowired CustomerReadService customerReadService;
    @Autowired AuditLogRepository auditLogRepository;
    @Autowired LoanProductRepository loanProductRepository;
    @Autowired BusinessLoanAccountRepository loanRepository;
    @Autowired AgentLoanAssignmentRepository assignmentRepository;
    @Autowired ScheduleService scheduleService;

    private State state;
    private Branch branch1;
    private Branch branch2;
    private User staff1;
    private User agent1;
    private Long productId;

    @BeforeEach
    void setUp() {
        cleanAll();
        JobActor.set(SystemUser.ID);

        state = new State();
        state.setCode("KA");
        state.setName("Karnataka");
        state.setActive(true);
        state = stateRepository.saveAndFlush(state);

        Region region = new Region();
        region.setStateId(state.getId());
        region.setCode("BLR");
        region.setName("Bengaluru");
        region.setActive(true);
        region = regionRepository.saveAndFlush(region);

        branch1 = saveBranch(region.getId(), "B01", "Branch One", "B01");
        branch2 = saveBranch(region.getId(), "B02", "Branch Two", "B02");

        staff1 = createUser("9100000001", "STF01", "Staff One", List.of(branch1.getId()));
        agent1 = createUser("9100000002", "AGT01", "Agent One", List.of(branch1.getId()));

        productId = loanProductRepository.findByLoanTypeAndActiveTrueOrderByNameAsc(LoanType.BUSINESS).stream()
            .filter(p -> "BL-STD".equals(p.getCode()))
            .findFirst().orElseThrow().getId();
    }

    @AfterEach
    void tearDown() {
        JobActor.clear();
        cleanAll();
    }

    @Test // I1, I2
    void migrationV19AppliesGrantsAndEnforcesIdentityCheck() {
        Integer v19Count = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.flyway_schema_history WHERE version = '19' AND success = 1",
            Integer.class);
        assertThat(v19Count).isEqualTo(1);

        List<String> tables = appJdbc.queryForList(
            "SELECT table_name FROM information_schema.tables WHERE table_schema = 'sn_business' "
                + "AND table_name IN ('customer', 'customer_file')",
            String.class);
        assertThat(tables).containsExactlyInAnyOrder("customer", "customer_file");

        List<String> uniqueKeys = appJdbc.queryForList(
            "SELECT constraint_name FROM information_schema.table_constraints "
                + "WHERE table_schema = 'sn_business' AND table_name IN ('customer', 'customer_file') "
                + "AND constraint_type = 'UNIQUE'",
            String.class);
        assertThat(uniqueKeys).contains(
            "uk_customer_number", "uk_customer_aadhaar", "uk_customer_phone_key",
            "uk_customer_pan", "uk_customer_file_storage_key");

        List<String> checks = appJdbc.queryForList(
            "SELECT constraint_name FROM information_schema.table_constraints "
                + "WHERE table_schema = 'sn_business' AND table_name IN ('customer', 'customer_file') "
                + "AND constraint_type = 'CHECK'",
            String.class);
        assertThat(checks).contains("ck_customer_status", "ck_customer_identity", "ck_customer_file_removed");

        Integer fkCount = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM information_schema.table_constraints "
                + "WHERE table_schema = 'sn_business' AND table_name = 'loan_account' "
                + "AND constraint_name = 'fk_loan_account_borrower' AND constraint_type = 'FOREIGN KEY'",
            Integer.class);
        assertThat(fkCount).isEqualTo(1);

        // sn_app has SELECT/INSERT/UPDATE/DELETE on customer and customer_file
        long custId = TestCustomers.insert(appJdbc, branch1.getId());
        assertThat(appJdbc.queryForObject("SELECT COUNT(*) FROM sn_business.customer WHERE id = ?", Integer.class, custId))
            .isEqualTo(1);
        appJdbc.update("UPDATE sn_business.customer SET district = 'Mysuru' WHERE id = ?", custId);
        appJdbc.update(
            "INSERT INTO sn_business.customer_file (customer_id, file_type, storage_key, file_name, content_type, "
                + "size_bytes, original_size_bytes, sha256, uploaded_at, active, created_at, created_by) "
                + "VALUES (?, 'PHOTO', 'test/i1-key.jpg', 'i1.jpg', 'image/jpeg', 100, 100, REPEAT('a', 64), NOW(3), 1, NOW(3), 1)",
            custId);
        appJdbc.update("UPDATE sn_business.customer_file SET file_name = 'i1-upd.jpg' WHERE customer_id = ?", custId);
        appJdbc.update("DELETE FROM sn_business.customer_file WHERE customer_id = ?", custId);
        appJdbc.update("DELETE FROM sn_business.customer WHERE id = ?", custId);

        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        assertThatThrownBy(() -> migrateJdbc.update(
            "INSERT INTO sn_business.customer (customer_number, name, branch_id, status, needs_review, created_at, created_by) "
                + "VALUES ('B01/26-27/99999', 'Bad Row', ?, 'ACTIVE', 0, NOW(3), 1)",
            branch1.getId()))
            .isInstanceOf(DataAccessException.class)
            .hasMessageContaining("ck_customer_identity");
    }

    @Test // I3, I4, I5, I5b
    void createValidatesBranchScopeDuplicatesAndOptionalEmail() throws Exception {
        Authentication branchCreator = auth(staff1.getId(), List.of(branch1.getId()), Map.of(
            CustomerPermissions.CREATE, DataScope.BRANCH,
            CustomerPermissions.VIEW, DataScope.BRANCH
        ));

        // I3: valid create on own branch
        String payload = createPayload(branch1.getId(), "Ramesh Kumar", "2345 6789 0124",
            "+91 98765-43210", "abcde1234f", "ramesh@example.com");
        MvcResult createdRes = mockMvc.perform(post("/api/business/customers")
                .with(authentication(branchCreator))
                .contentType(MediaType.APPLICATION_JSON)
                .content(payload))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.customerNumber").value("B01/26-27/00001"))
            .andExpect(jsonPath("$.aadhaarNumber").value("•••• •••• 0124"))
            .andExpect(jsonPath("$.panNumber").value("••••••234F"))
            .andReturn();
        Long customerId = objectMapper.readTree(createdRes.getResponse().getContentAsString()).get("id").asLong();

        List<AuditLog> audits = auditLogRepository.findAll().stream()
            .filter(a -> "customer".equals(a.getTableName()) && a.getRowId().equals(customerId))
            .toList();
        assertThat(audits).hasSize(1);
        assertThat(audits.getFirst().getAction()).isEqualTo(AuditAction.INSERT);
        assertThat(audits.getFirst().getAfterJson()).doesNotContain("234567890124");

        // I4: branch outside scope -> 403
        mockMvc.perform(post("/api/business/customers")
                .with(authentication(branchCreator))
                .contentType(MediaType.APPLICATION_JSON)
                .content(createPayload(branch2.getId(), "Other Branch", "234567890130",
                    "9876543211", "ABCDE1235F", null)))
            .andExpect(status().isForbidden());

        // I5: duplicate Aadhaar / phone / PAN -> 409
        mockMvc.perform(post("/api/business/customers")
                .with(authentication(branchCreator))
                .contentType(MediaType.APPLICATION_JSON)
                .content(createPayload(branch1.getId(), "Dup Aadhaar", "234567890124",
                    "9876543212", "ABCDE1236F", null)))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("AADHAAR_EXISTS"))
            .andExpect(jsonPath("$.customerNumber").value("B01/26-27/00001"))
            .andExpect(jsonPath("$.branchName").value("Branch One"));

        mockMvc.perform(post("/api/business/customers")
                .with(authentication(branchCreator))
                .contentType(MediaType.APPLICATION_JSON)
                .content(createPayload(branch1.getId(), "Dup Phone", "234567890130",
                    "9876543210", "ABCDE1237F", null)))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("PHONE_IN_USE"));

        mockMvc.perform(post("/api/business/customers")
                .with(authentication(branchCreator))
                .contentType(MediaType.APPLICATION_JSON)
                .content(createPayload(branch1.getId(), "Dup PAN", "234567890130",
                    "9876543213", "ABCDE1234F", null)))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("PAN_EXISTS"));

        // I5b: valid create without email
        mockMvc.perform(post("/api/business/customers")
                .with(authentication(branchCreator))
                .contentType(MediaType.APPLICATION_JSON)
                .content(createPayload(branch1.getId(), "No Email", "234567890130",
                    "9876543214", "ABCDE1238F", null)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.email").isEmpty());
    }

    @Test // I6
    void parallelCreatesWithSameAadhaarYieldOne201AndOne409() throws Exception {
        Authentication creator = auth(staff1.getId(), List.of(branch1.getId()), Map.of(
            CustomerPermissions.CREATE, DataScope.ALL,
            CustomerPermissions.VIEW, DataScope.ALL
        ));

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<MvcResult> task1 = () -> {
                ready.countDown();
                go.await();
                return mockMvc.perform(post("/api/business/customers")
                        .with(authentication(creator))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createPayload(branch1.getId(), "Race One", "234567890124",
                            "9876543221", "ABCDE2234F", null)))
                    .andReturn();
            };
            Callable<MvcResult> task2 = () -> {
                ready.countDown();
                go.await();
                return mockMvc.perform(post("/api/business/customers")
                        .with(authentication(creator))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(createPayload(branch1.getId(), "Race Two", "234567890124",
                            "9876543222", "ABCDE2235F", null)))
                    .andReturn();
            };

            Future<MvcResult> f1 = pool.submit(task1);
            Future<MvcResult> f2 = pool.submit(task2);
            ready.await();
            go.countDown();

            List<MvcResult> results = List.of(f1.get(), f2.get());
            assertThat(results).extracting(r -> r.getResponse().getStatus())
                .containsExactlyInAnyOrder(201, 409);

            MvcResult winner = results.stream().filter(r -> r.getResponse().getStatus() == 201).findFirst().orElseThrow();
            MvcResult loser = results.stream().filter(r -> r.getResponse().getStatus() == 409).findFirst().orElseThrow();
            String winnerNumber = objectMapper.readTree(winner.getResponse().getContentAsString())
                .get("customerNumber").asString();
            JsonNode loserBody = objectMapper.readTree(loser.getResponse().getContentAsString());
            assertThat(loserBody.get("code").asString()).isEqualTo("AADHAAR_EXISTS");
            assertThat(loserBody.get("customerNumber").asString()).isEqualTo(winnerNumber);
            assertThat(loserBody.get("branchName").asString()).isEqualTo("Branch One");
        } finally {
            pool.shutdownNow();
        }
    }

    @Test // I7, I8, I9, I10
    void editIdentityAndStatusEnforceOptimisticLockAuditAndReadService() throws Exception {
        Authentication adminAuth = auth(staff1.getId(), List.of(branch1.getId()), Map.of(
            CustomerPermissions.CREATE, DataScope.ALL,
            CustomerPermissions.VIEW, DataScope.ALL,
            CustomerPermissions.EDIT, DataScope.ALL,
            CustomerPermissions.EDIT_IDENTITY, DataScope.ALL,
            CustomerPermissions.STATUS, DataScope.ALL
        ));

        MvcResult created = mockMvc.perform(post("/api/business/customers")
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(createPayload(branch1.getId(), "Initial Name", "234567890124",
                    "9876543210", "ABCDE1234F", null)))
            .andExpect(status().isCreated())
            .andReturn();
        Long id = objectMapper.readTree(created.getResponse().getContentAsString()).get("id").asLong();

        // I7: stale version -> 409 CONFLICT
        mockMvc.perform(put("/api/business/customers/" + id)
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "version": 99,
                      "gender": "MALE",
                      "maritalStatus": "MARRIED",
                      "address": "New Addr",
                      "district": "Bengaluru",
                      "stateId": %d,
                      "pincode": "560001"
                    }
                    """.formatted(state.getId())))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("CONFLICT"));

        // I8: PUT edit with extra name field leaves name unchanged
        mockMvc.perform(put("/api/business/customers/" + id)
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "version": 0,
                      "name": "Hacked Name",
                      "gender": "MALE",
                      "maritalStatus": "MARRIED",
                      "address": "Updated Addr",
                      "district": "Bengaluru",
                      "stateId": %d,
                      "pincode": "560001"
                    }
                    """.formatted(state.getId())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.name").value("Initial Name"))
            .andExpect(jsonPath("$.version").value(1));

        // I9: PUT identity phone change with reason
        mockMvc.perform(put("/api/business/customers/" + id + "/identity")
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "version": 1,
                      "phone": "9876500001",
                      "reason": "Customer changed SIM card"
                    }
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.phone").value("9876500001"))
            .andExpect(jsonPath("$.version").value(2));

        List<AuditLog> identityAudits = auditLogRepository.findAll().stream()
            .filter(a -> "customer".equals(a.getTableName())
                && a.getRowId().equals(id)
                && a.getAction() == AuditAction.UPDATE
                && a.getReason() != null)
            .toList();
        assertThat(identityAudits).hasSize(1);
        assertThat(identityAudits.getFirst().getAfterJson()).doesNotContain("9876500001");

        // I10: PUT status BLACKLISTED
        mockMvc.perform(put("/api/business/customers/" + id + "/status")
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "version": 2,
                      "status": "BLACKLISTED",
                      "reason": "Fraudulent documents detected"
                    }
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("BLACKLISTED"));

        assertThat(customerReadService.canApply(id)).isFalse();
        assertThat(customerReadService.isBlacklistedAadhaar("234567890124")).isTrue();

        List<AuditLog> statusAudits = auditLogRepository.findAll().stream()
            .filter(a -> "customer".equals(a.getTableName())
                && a.getRowId().equals(id)
                && a.getAction() == AuditAction.STATUS)
            .toList();
        assertThat(statusAudits).hasSize(1);
        assertThat(statusAudits.getFirst().getReason()).isEqualTo("Fraudulent documents detected");
        assertThat(statusAudits.getFirst().getAfterJson()).contains("BLACKLISTED");
    }

    @Test // I11, I12, I13, I14, I19
    void listOwnScopeLookupProfileAndAgentBorrowerNames() throws Exception {
        Customer c1 = insertCustomer(branch1.getId(), "B01/26-27/00001", "Alpha Trader",
            "234567890124", "9876543210", "ABCDE1234F", staff1.getId());
        Customer c2 = insertCustomer(branch1.getId(), "B01/26-27/00002", "Beta Trader",
            "234567890130", "9876543211", "ABCDE1235F", agent1.getId());
        Customer c3 = insertCustomer(branch2.getId(), "B02/26-27/00001", "Gamma Trader",
            "234567890148", "9876543212", "ABCDE1236F", staff1.getId());
        Customer c4SameBranchOtherCreator = insertCustomer(branch1.getId(), "B01/26-27/00003", "Delta Trader",
            "234567890153", "9876543213", "ABCDE1237F", staff1.getId());

        BusinessLoanAccount loan1 = saveLoan(c1.getId(), branch1.getId(), "B01/26-27/00001",
            LocalDate.of(2026, 1, 15));
        BusinessLoanAccount loan2 = saveLoan(c1.getId(), branch1.getId(), "B01/26-27/00002",
            LocalDate.of(2026, 3, 15));

        // Open T-36 assignment on loan1 for agent1
        AgentLoanAssignment assign = new AgentLoanAssignment();
        assign.setLoanId(loan1.getId());
        assign.setAgentUserId(agent1.getId());
        assign.setKind(AssignmentKind.PERMANENT);
        assign.setStartDate(LocalDate.of(2026, 1, 15));
        assignmentRepository.saveAndFlush(assign);

        // I11: BRANCH scope on branch1
        Authentication branchViewer = auth(staff1.getId(), List.of(branch1.getId()), Map.of(
            CustomerPermissions.VIEW, DataScope.BRANCH,
            CustomerPermissions.LOOKUP, DataScope.ALL
        ));
        mockMvc.perform(get("/api/business/customers").with(authentication(branchViewer)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(3));

        for (String query : List.of("Alpha", "9876543210", "234567890124", "B01/26-27/00001")) {
            mockMvc.perform(get("/api/business/customers").param("q", query).with(authentication(branchViewer)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].id").value(c1.getId()));
        }

        // I13: lookup outside scope (c3 in branch2)
        mockMvc.perform(get("/api/business/customers/lookup")
                .param("aadhaar", "234567890148")
                .with(authentication(branchViewer)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.found").value(true))
            .andExpect(jsonPath("$.inScope").value(false))
            .andExpect(jsonPath("$.customerNumber").value("B02/26-27/00001"))
            .andExpect(jsonPath("$.branchName").value("Branch Two"))
            .andExpect(jsonPath("$.customer").isEmpty());

        // I12: OWN scope for agent1 -> sees c1 (assigned loan) and c2 (createdBy), not c3 (other branch) or c4 (same branch, no loan, other creator)
        Authentication agentAuth = auth(agent1.getId(), List.of(branch1.getId()), Map.of(
            CustomerPermissions.VIEW, DataScope.OWN
        ));
        MvcResult ownListRes = mockMvc.perform(get("/api/business/customers").with(authentication(agentAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(2))
            .andReturn();
        List<Long> ownIds = new java.util.ArrayList<>();
        for (JsonNode item : objectMapper.readTree(ownListRes.getResponse().getContentAsString()).get("content")) {
            ownIds.add(item.get("id").asLong());
        }
        assertThat(ownIds).containsExactlyInAnyOrder(c1.getId(), c2.getId());
        mockMvc.perform(get("/api/business/customers/" + c3.getId()).with(authentication(agentAuth)))
            .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/business/customers/" + c4SameBranchOtherCreator.getId()).with(authentication(agentAuth)))
            .andExpect(status().isNotFound());

        // I14: profile of c1 -> 2 loans newest first (loan2 then loan1)
        Authentication allViewer = auth(staff1.getId(), List.of(branch1.getId()), Map.of(
            CustomerPermissions.VIEW, DataScope.ALL
        ));
        MvcResult duesRes = mockMvc.perform(get("/api/loans/" + loan2.getId() + "/dues")
                .with(authentication(auth(staff1.getId(), List.of(branch1.getId()), Map.of(
                    "collection.record", DataScope.ALL
                )))))
            .andExpect(status().isOk())
            .andReturn();
        BigDecimal expectedTotalDue = objectMapper.readTree(duesRes.getResponse().getContentAsString())
            .get("totalDue").decimalValue();

        MvcResult profileRes = mockMvc.perform(get("/api/business/customers/" + c1.getId() + "/profile")
                .with(authentication(allViewer)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.loans.length()").value(2))
            .andExpect(jsonPath("$.loans[0].loanId").value(loan2.getId()))
            .andExpect(jsonPath("$.loans[1].loanId").value(loan1.getId()))
            .andExpect(jsonPath("$.loans[1].agentName").value("Agent One User"))
            .andReturn();
        JsonNode profileJson = objectMapper.readTree(profileRes.getResponse().getContentAsString());
        assertThat(profileJson.get("loans").get(0).get("totalDue").decimalValue())
            .isEqualByComparingTo(expectedTotalDue);

        // I19: agent allocation list shows customer names
        Authentication assignmentViewer = auth(staff1.getId(), List.of(branch1.getId()), Map.of(
            "agent_assignment.view", DataScope.ALL
        ));
        mockMvc.perform(get("/api/business/agent-assignments/loans")
                .with(authentication(assignmentViewer)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content[0].borrowerName").value("Alpha Trader"));

        // I12 (rule 24): an assignment that does not cover today does not make the customer OWN,
        // as T-36's BusinessOwnLoans (clock is 2026-12-17; this assignment starts 2027-01-01).
        Customer c5FutureAssignment = insertCustomer(branch1.getId(), "B01/26-27/00004", "Epsilon Trader",
            "234567890169", "9876543214", "ABCDE1238F", staff1.getId());
        BusinessLoanAccount loan3 = saveLoan(c5FutureAssignment.getId(), branch1.getId(), "B01/26-27/00003",
            LocalDate.of(2026, 2, 15));
        AgentLoanAssignment future = new AgentLoanAssignment();
        future.setLoanId(loan3.getId());
        future.setAgentUserId(agent1.getId());
        future.setKind(AssignmentKind.PERMANENT);
        future.setStartDate(LocalDate.of(2027, 1, 1));
        assignmentRepository.saveAndFlush(future);

        mockMvc.perform(get("/api/business/customers/" + c5FutureAssignment.getId()).with(authentication(agentAuth)))
            .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/business/customers").with(authentication(agentAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(2));

        // Spec §7: an unknown status filter is INVALID_FILTER
        mockMvc.perform(get("/api/business/customers").param("status", "DELETED").with(authentication(branchViewer)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_FILTER"));
    }

    @Test // I17
    void allEndpointsReturn403WithoutPermission() throws Exception {
        Authentication noPerms = auth(staff1.getId(), List.of(branch1.getId()), Map.of());

        mockMvc.perform(get("/api/business/customers").with(authentication(noPerms)))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/business/customers/1").with(authentication(noPerms)))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/business/customers").with(authentication(noPerms))
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/business/customers/1").with(authentication(noPerms))
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/business/customers/1/identity").with(authentication(noPerms))
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isForbidden());
        mockMvc.perform(put("/api/business/customers/1/status").with(authentication(noPerms))
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/business/customers/lookup").param("phone", "9876543210")
                .with(authentication(noPerms)))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/business/customers/1/profile").with(authentication(noPerms)))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/business/customers/1/files").with(authentication(noPerms)))
            .andExpect(status().isForbidden());
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart("/api/business/customers/1/files")
                .file(new org.springframework.mock.web.MockMultipartFile("file", "a.jpg", "image/jpeg", new byte[] {1}))
                .param("fileType", "PHOTO")
                .with(authentication(noPerms)))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/business/customers/1/files/1/link").with(authentication(noPerms)))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/business/customers/1/files/1/remove").with(authentication(noPerms))
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"test reason\"}"))
            .andExpect(status().isForbidden());
    }

    private Customer insertCustomer(
        Long branchId, String number, String name, String aadhaar, String phone, String pan, Long createdBy
    ) {
        JobActor.set(createdBy);
        try {
            Customer c = new Customer();
            c.setCustomerNumber(number);
            c.setName(name);
            c.setAadhaarNumber(aadhaar);
            c.setPhone(phone);
            c.setPanNumber(pan);
            c.setDateOfBirth(LocalDate.of(1990, 1, 1));
            c.setStateId(state.getId());
            c.setBranchId(branchId);
            c.setPincode("560001");
            return customerRepository.saveAndFlush(c);
        } finally {
            JobActor.set(SystemUser.ID);
        }
    }

    private BusinessLoanAccount saveLoan(Long borrowerId, Long branchId, String number, LocalDate disbursedOn) {
        ScheduleRequest req = new ScheduleRequest(
            new BigDecimal("10000.00"), new BigDecimal("1.5"), RateBasis.MONTHLY, InterestMethod.FLAT,
            12, RepaymentFrequency.DAILY, disbursedOn, null, false, false, d -> false);
        ScheduleResult sched = ScheduleGeneratorAccessor.generate(req);

        BusinessLoanAccount l = new BusinessLoanAccount();
        l.setApplicationId(TestBusinessApplications.insert(appJdbc, borrowerId, branchId, productId));
        l.setLoanNumber(number);
        l.setBorrowerId(borrowerId);
        l.setBranchId(branchId);
        l.setProductId(productId);
        l.setPrincipal(new BigDecimal("10000.00"));
        l.setInterestRate(new BigDecimal("1.5000"));
        l.setRateBasis(RateBasis.MONTHLY);
        l.setInterestMethod(InterestMethod.FLAT);
        l.setTenureMonths(12);
        l.setRepaymentFrequency(RepaymentFrequency.DAILY);
        l.setTotalInterest(sched.interest().totalInterest());
        l.setTotalReceivable(sched.interest().totalReceivable());
        l.setInstalmentAmount(sched.instalmentAmount());
        l.setInstalmentCount(sched.rows().size());
        l.setDisbursedOn(disbursedOn);
        l.setStartDate(sched.startDate());
        l.setEndDate(sched.endDate());
        l.setStatus(LoanStatus.ACTIVE);
        l.setStatusChangedAt(LocalDateTime.of(2026, 1, 15, 10, 0));
        l = loanRepository.saveAndFlush(l);
        scheduleService.write(LoanType.BUSINESS, l.getId(), req);
        return l;
    }

    private static final class ScheduleGeneratorAccessor {
        static ScheduleResult generate(ScheduleRequest req) {
            return com.shreenidhi.microfin.ledger.schedule.ScheduleGenerator.generate(req);
        }
    }

    private String createPayload(
        Long branchId, String name, String aadhaar, String phone, String pan, String email
    ) {
        String emailJson = email == null ? "null" : "\"" + email + "\"";
        return """
            {
              "branchId": %d,
              "name": "%s",
              "gender": "MALE",
              "maritalStatus": "MARRIED",
              "dateOfBirth": "1990-05-10",
              "phone": "%s",
              "email": %s,
              "address": "12 MG Road",
              "district": "Bengaluru",
              "stateId": %d,
              "pincode": "560001",
              "aadhaarNumber": "%s",
              "panNumber": "%s",
              "businessName": "Test Shop",
              "businessType": "RETAIL"
            }
            """.formatted(branchId, name, phone, emailJson, state.getId(), aadhaar, pan);
    }

    private Branch saveBranch(Long regionId, String code, String name, String prefix) {
        Branch b = new Branch();
        b.setRegionId(regionId);
        b.setCode(code);
        b.setName(name);
        b.setLoanType(RoleLoanType.BUSINESS);
        b.setActive(true);
        return branchRepository.saveAndFlush(b);
    }

    private User createUser(String phone, String code, String name, List<Long> branchIds) {
        UserLogin ul = new UserLogin();
        ul.setUsername(code.toLowerCase(java.util.Locale.ROOT));
        ul.setPhone(phone);
        ul.setPasswordHash("x");
        ul.setActive(true);
        ul = userLoginRepository.saveAndFlush(ul);

        User u = new User();
        u.setLoginId(ul.getId());
        u.setEmployeeCode(code);
        u.setFirstName(name);
        u.setLastName("User");
        u.setActive(true);
        u = userRepository.saveAndFlush(u);

        boolean first = true;
        for (Long bId : branchIds) {
            UserBranch ub = new UserBranch();
            ub.setUserId(u.getId());
            ub.setBranchId(bId);
            ub.setPrimaryBranch(first);
            userBranchRepository.saveAndFlush(ub);
            first = false;
        }
        return u;
    }

    private static Authentication auth(Long userId, List<Long> branchIds, Map<String, DataScope> scopes) {
        return AccessAuthentications.from(
            new AccessClaims(userId, LoanType.BUSINESS, Set.copyOf(branchIds), scopes),
            "user" + userId,
            "User " + userId
        );
    }

    private void cleanAll() {
        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        jdbc.update("DELETE FROM sn_business.agent_loan_assignment");
        jdbc.update("DELETE FROM sn_business.journal_line");
        jdbc.update("DELETE FROM sn_business.journal_entry");
        jdbc.update("DELETE FROM sn_business.loan_allocation");
        jdbc.update("DELETE FROM sn_business.loan_receipt");
        jdbc.update("DELETE FROM sn_business.cash_handover");
        jdbc.update("DELETE FROM sn_business.loan_charge");
        jdbc.update("DELETE FROM sn_business.loan_installment");
        jdbc.update("DELETE FROM sn_business.loan_status_history");
        jdbc.update("DELETE FROM sn_business.loan_account");
        jdbc.update("DELETE FROM sn_business.application_file");
        jdbc.update("DELETE FROM sn_business.guarantor");
        jdbc.update("DELETE FROM sn_business.guarantor_lock");
        jdbc.update("DELETE FROM sn_business.loan_application");
        jdbc.update("DELETE FROM sn_business.customer_file");
        jdbc.update("DELETE FROM sn_business.customer");
        jdbc.update("DELETE FROM sn_core.audit_log");
        jdbc.update("DELETE FROM sn_core.number_sequence");
        jdbc.update("DELETE FROM sn_core.user_branch");
        jdbc.update("DELETE FROM sn_core.user_role WHERE user_id > 1");
        jdbc.update("DELETE FROM sn_core.users WHERE id > 1");
        jdbc.update("DELETE FROM sn_core.user_login WHERE id > 1");
        jdbc.update("DELETE FROM sn_core.branch");
        jdbc.update("DELETE FROM sn_core.region");
        jdbc.update("DELETE FROM sn_core.state");
    }
}
