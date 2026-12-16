package com.shreenidhi.microfin.business.agents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.business.agents.domain.AgentLoanAssignment;
import com.shreenidhi.microfin.business.agents.domain.AgentLoanAssignmentRepository;
import com.shreenidhi.microfin.business.agents.domain.AssignmentEndReason;
import com.shreenidhi.microfin.business.agents.domain.AssignmentKind;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.jobs.JobResult;
import com.shreenidhi.microfin.common.security.AccessAuthentications;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.accounts.ChartOfAccounts;
import com.shreenidhi.microfin.core.identity.CorePermissions;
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
import com.shreenidhi.microfin.core.identity.domain.UserRole;
import com.shreenidhi.microfin.core.identity.domain.UserRoleRepository;
import com.shreenidhi.microfin.core.masters.domain.Branch;
import com.shreenidhi.microfin.core.masters.domain.BranchRepository;
import com.shreenidhi.microfin.core.masters.domain.Region;
import com.shreenidhi.microfin.core.masters.domain.RegionRepository;
import com.shreenidhi.microfin.core.masters.domain.State;
import com.shreenidhi.microfin.core.masters.domain.StateRepository;
import com.shreenidhi.microfin.core.products.ProductService;
import com.shreenidhi.microfin.core.products.api.InterestMethod;
import com.shreenidhi.microfin.core.products.api.PenaltyRuleDto;
import com.shreenidhi.microfin.core.products.api.PenaltyRuleType;
import com.shreenidhi.microfin.core.products.api.ProductRequest;
import com.shreenidhi.microfin.core.products.api.RangeDto;
import com.shreenidhi.microfin.core.products.api.RateBasis;
import com.shreenidhi.microfin.core.products.api.RepaymentFrequency;
import com.shreenidhi.microfin.ledger.domain.InstallmentStatus;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallment;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.posting.CollectionPermissions;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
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

/** Integration tests I1–I19 for T-36 agent-to-loan assignment. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, AgentAssignmentIntegrationTest.FixedClockConfig.class})
@ActiveProfiles("test")
class AgentAssignmentIntegrationTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock fixedT36Clock() {
            return Clock.fixed(Instant.parse("2026-12-16T05:00:00Z"), AppTime.IST);
        }
    }

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 16);

    @Autowired MockMvc mockMvc;
    @Autowired MySQLContainer mysqlContainer;
    @Autowired JdbcTemplate appJdbc;
    @Autowired StateRepository stateRepository;
    @Autowired RegionRepository regionRepository;
    @Autowired BranchRepository branchRepository;
    @Autowired UserLoginRepository userLoginRepository;
    @Autowired UserRepository userRepository;
    @Autowired UserBranchRepository userBranchRepository;
    @Autowired RoleRepository roleRepository;
    @Autowired PermissionRepository permissionRepository;
    @Autowired RolePermissionRepository rolePermissionRepository;
    @Autowired UserRoleRepository userRoleRepository;
    @Autowired BusinessLoanAccountRepository loanRepository;
    @Autowired BusinessLoanInstallmentRepository installmentRepository;
    @Autowired AgentLoanAssignmentRepository assignmentRepository;
    @Autowired CoverEndJob coverEndJob;
    @Autowired ProductService productService;
    @Autowired ChartOfAccounts chartOfAccounts;

    private Branch branch1;
    private Branch branch2;
    private User manager;
    private User agentA;
    private User agentB;
    private User viewer;
    private Role agentRole;
    private Long productId;
    private BusinessLoanAccount loan1;
    private BusinessLoanAccount loan2;
    private BusinessLoanAccount loanB2;
    private BusinessLoanAccount loanClosed;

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

        branch1 = saveBranch(region.getId(), "B01", "Branch One", "B1");
        branch2 = saveBranch(region.getId(), "B02", "Branch Two", "B2");

        agentRole = createRole("T36_AGENT", "Field Agent", RoleLoanType.BUSINESS,
            List.of(AgentAssignmentPermissions.HOLD, AgentAssignmentPermissions.VIEW, CollectionPermissions.COLLECTION_RECORD),
            DataScope.OWN);
        Role managerRole = createRole("T36_MGR", "Branch Manager", RoleLoanType.BUSINESS,
            List.of(AgentAssignmentPermissions.VIEW, AgentAssignmentPermissions.MANAGE),
            DataScope.BRANCH);

        manager = createUser("9000000001", "MGR01", "Manager", "One", List.of(branch1.getId()), managerRole.getId());
        agentA = createUser("9000000002", "AGT01", "Agent", "Alpha", List.of(branch1.getId(), branch2.getId()), agentRole.getId());
        agentB = createUser("9000000003", "AGT02", "Agent", "Beta", List.of(branch1.getId()), agentRole.getId());
        viewer = createUser("9000000004", "VIW01", "Plain", "Viewer", List.of(branch1.getId()), managerRole.getId());

        chartOfAccounts.ensureAccounts();
        productId = productService.create(new ProductRequest(
            "T36-BL", "T36 Business Loan", LoanType.BUSINESS,
            new BigDecimal("18.00"), RateBasis.PER_ANNUM, InterestMethod.FLAT,
            RepaymentFrequency.MONTHLY, 12, 12,
            new BigDecimal("2.00"), BigDecimal.ZERO,
            List.of(new RangeDto(new BigDecimal("10000"), new BigDecimal("500000"), 6, 24)),
            List.of(new PenaltyRuleDto(1, PenaltyRuleType.PERCENT_OVERDUE, new BigDecimal("2.00"), null, 0)),
            List.of()
        )).id();

        loan1 = saveLoan("BL-001", branch1.getId(), LoanStatus.ACTIVE);
        loan2 = saveLoan("BL-002", branch1.getId(), LoanStatus.OVERDUE);
        loanB2 = saveLoan("BL-003", branch2.getId(), LoanStatus.ACTIVE);
        loanClosed = saveLoan("BL-004", branch1.getId(), LoanStatus.CLOSED);
        loanClosed.setClosedOn(TODAY.minusDays(2));
        loanClosed = loanRepository.saveAndFlush(loanClosed);
    }

    @AfterEach
    void tearDown() {
        JobActor.clear();
        cleanAll();
    }

    @Test // I1
    void flywayV16AppliesAndSnAppCanReadWriteAssignmentTable() {
        Integer v16Count = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.flyway_schema_history WHERE version = '16' AND success = 1",
            Integer.class);
        assertThat(v16Count).isEqualTo(1);

        Timestamp now = Timestamp.from(Instant.now());
        appJdbc.update(
            """
            INSERT INTO sn_business.agent_loan_assignment
              (loan_id, agent_user_id, kind, start_date, created_at, created_by)
            VALUES (?, ?, 'PERMANENT', ?, ?, ?)
            """,
            loan1.getId(), agentA.getId(), java.sql.Date.valueOf(TODAY), now, manager.getId());
        Integer rows = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_business.agent_loan_assignment WHERE loan_id = ?",
            Integer.class, loan1.getId());
        assertThat(rows).isEqualTo(1);

        appJdbc.update(
            """
            UPDATE sn_business.agent_loan_assignment
               SET end_date = ?, ended_at = ?, ended_by = ?, end_reason = 'REMOVED'
             WHERE loan_id = ? AND ended_at IS NULL
            """,
            java.sql.Date.valueOf(TODAY.minusDays(1)), now, manager.getId(), loan1.getId());
    }

    @Test // I2, I3
    void dbUniqueOpenKeyAndCheckConstraintsEnforced() {
        Timestamp now = Timestamp.from(Instant.now());
        appJdbc.update(
            """
            INSERT INTO sn_business.agent_loan_assignment
              (loan_id, agent_user_id, kind, start_date, created_at, created_by)
            VALUES (?, ?, 'PERMANENT', ?, ?, ?)
            """,
            loan1.getId(), agentA.getId(), java.sql.Date.valueOf(TODAY), now, manager.getId());

        // I2: duplicate open row
        assertThatThrownBy(() -> appJdbc.update(
            """
            INSERT INTO sn_business.agent_loan_assignment
              (loan_id, agent_user_id, kind, start_date, created_at, created_by)
            VALUES (?, ?, 'PERMANENT', ?, ?, ?)
            """,
            loan1.getId(), agentB.getId(), java.sql.Date.valueOf(TODAY), now, manager.getId()))
            .isInstanceOf(DataAccessException.class);

        // I3: PERMANENT with planned_end_date
        assertThatThrownBy(() -> appJdbc.update(
            """
            INSERT INTO sn_business.agent_loan_assignment
              (loan_id, agent_user_id, kind, start_date, planned_end_date, created_at, created_by)
            VALUES (?, ?, 'PERMANENT', ?, ?, ?, ?)
            """,
            loan2.getId(), agentA.getId(), java.sql.Date.valueOf(TODAY), java.sql.Date.valueOf(TODAY), now, manager.getId()))
            .isInstanceOf(DataAccessException.class);

        // I3: TEMPORARY without planned_end_date
        assertThatThrownBy(() -> appJdbc.update(
            """
            INSERT INTO sn_business.agent_loan_assignment
              (loan_id, agent_user_id, kind, start_date, created_at, created_by)
            VALUES (?, ?, 'TEMPORARY', ?, ?, ?)
            """,
            loan2.getId(), agentA.getId(), java.sql.Date.valueOf(TODAY), now, manager.getId()))
            .isInstanceOf(DataAccessException.class);

        // I3: ended_at without end_reason
        assertThatThrownBy(() -> appJdbc.update(
            """
            INSERT INTO sn_business.agent_loan_assignment
              (loan_id, agent_user_id, kind, start_date, ended_at, created_at, created_by)
            VALUES (?, ?, 'PERMANENT', ?, ?, ?, ?)
            """,
            loan2.getId(), agentA.getId(), java.sql.Date.valueOf(TODAY), now, now, manager.getId()))
            .isInstanceOf(DataAccessException.class);

        // I3: end_date < start_date - 1
        assertThatThrownBy(() -> appJdbc.update(
            """
            INSERT INTO sn_business.agent_loan_assignment
              (loan_id, agent_user_id, kind, start_date, end_date, ended_at, ended_by, end_reason, created_at, created_by)
            VALUES (?, ?, 'PERMANENT', ?, ?, ?, ?, 'REMOVED', ?, ?)
            """,
            loan2.getId(), agentA.getId(), java.sql.Date.valueOf(TODAY), java.sql.Date.valueOf(TODAY.minusDays(2)),
            now, manager.getId(), now, manager.getId()))
            .isInstanceOf(DataAccessException.class);
    }

    @Test // I4, I5, I6, I10, I19
    void assignValidationAtomicityScopeAndActingUser() throws Exception {
        Authentication mgrAuth = mgrAuth(manager, DataScope.BRANCH, Set.of(branch1.getId()));

        // I4: assign 2 pool loans
        mockMvc.perform(post("/api/business/agent-assignments/assign")
                .with(authentication(mgrAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"loanIds":[%d,%d],"agentUserId":%d,"kind":"PERMANENT","reason":"New batch","createdBy":99999}
                    """.formatted(loan1.getId(), loan2.getId(), agentA.getId())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.processed").value(2));

        // I19: created_by came from token user, not payload
        AgentLoanAssignment saved = assignmentRepository.findOpenByLoanId(loan1.getId()).orElseThrow();
        assertThat(saved.getCreatedBy()).isEqualTo(manager.getId());

        // I5: batch containing already assigned + unassigned loan -> 409 and nothing written
        BusinessLoanAccount loan3 = saveLoan("BL-005", branch1.getId(), LoanStatus.ACTIVE);
        mockMvc.perform(post("/api/business/agent-assignments/assign")
                .with(authentication(mgrAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"loanIds":[%d,%d],"agentUserId":%d,"kind":"PERMANENT"}
                    """.formatted(loan1.getId(), loan3.getId(), agentB.getId())))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("ALREADY_ASSIGNED"));
        assertThat(assignmentRepository.findOpenByLoanId(loan3.getId())).isEmpty();

        // I6: loan in another branch -> 403
        mockMvc.perform(post("/api/business/agent-assignments/assign")
                .with(authentication(mgrAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"loanIds":[%d],"agentUserId":%d,"kind":"PERMANENT"}
                    """.formatted(loanB2.getId(), agentA.getId())))
            .andExpect(status().isForbidden());

        // I10: closed loan -> 400 LOAN_NOT_ACTIVE
        mockMvc.perform(post("/api/business/agent-assignments/assign")
                .with(authentication(mgrAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"loanIds":[%d],"agentUserId":%d,"kind":"PERMANENT"}
                    """.formatted(loanClosed.getId(), agentA.getId())))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("LOAN_NOT_ACTIVE"));
    }

    @Test // I7, I8, I9, I13
    void moveAllScopedEndCoverRemoveAndHistory() throws Exception {
        Authentication allMgr = mgrAuth(manager, DataScope.ALL, Set.of(branch1.getId(), branch2.getId()));
        Authentication b1Mgr = mgrAuth(manager, DataScope.BRANCH, Set.of(branch1.getId()));

        // Assign loan1 (branch1) and loanB2 (branch2) to agentA
        mockMvc.perform(post("/api/business/agent-assignments/assign")
                .with(authentication(allMgr))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"loanIds":[%d,%d],"agentUserId":%d,"kind":"PERMANENT"}
                    """.formatted(loan1.getId(), loanB2.getId(), agentA.getId())))
            .andExpect(status().isOk());

        // I7: manager scoped to branch1 moves all of agentA's loans -> only loan1 moved to agentB (temporarily)
        mockMvc.perform(post("/api/business/agent-assignments/move")
                .with(authentication(b1Mgr))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"fromAgentUserId":%d,"toAgentUserId":%d,"kind":"TEMPORARY","plannedEndDate":"%s","reason":"Leave"}
                    """.formatted(agentA.getId(), agentB.getId(), TODAY.plusDays(3))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.processed").value(1));

        assertThat(assignmentRepository.findOpenByLoanId(loan1.getId()).orElseThrow().getAgentUserId())
            .isEqualTo(agentB.getId());
        assertThat(assignmentRepository.findOpenByLoanId(loanB2.getId()).orElseThrow().getAgentUserId())
            .isEqualTo(agentA.getId());

        // I8: end cover early -> reverts to agentA
        mockMvc.perform(post("/api/business/agent-assignments/loans/{id}/end-cover", loan1.getId())
                .with(authentication(b1Mgr))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"reason":"Returned early"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.agentUserId").value(agentA.getId()))
            .andExpect(jsonPath("$.kind").value("PERMANENT"));

        // I13: history newest first; out-of-branch -> 403
        mockMvc.perform(get("/api/business/agent-assignments/loans/{id}/history", loan1.getId())
                .with(authentication(b1Mgr)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(3))
            .andExpect(jsonPath("$[0].agentUserId").value(agentA.getId()))
            .andExpect(jsonPath("$[1].endReason").value("COVER_ENDED"))
            .andExpect(jsonPath("$[2].endReason").value("MOVED"));

        mockMvc.perform(get("/api/business/agent-assignments/loans/{id}/history", loanB2.getId())
                .with(authentication(b1Mgr)))
            .andExpect(status().isForbidden());

        // I9: remove mix of assigned (loan1) and unassigned (loan2)
        mockMvc.perform(post("/api/business/agent-assignments/remove")
                .with(authentication(b1Mgr))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"loanIds":[%d,%d],"reason":"Pool"}
                    """.formatted(loan1.getId(), loan2.getId())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.processed").value(1))
            .andExpect(jsonPath("$.notAssignedLoanIds[0]").value(loan2.getId()));
    }

    @Test // I11, I12
    void listLoansUnassignedAndOwnScope() throws Exception {
        Authentication b1Mgr = mgrAuth(manager, DataScope.BRANCH, Set.of(branch1.getId()));
        mockMvc.perform(post("/api/business/agent-assignments/assign")
                .with(authentication(b1Mgr))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"loanIds":[%d],"agentUserId":%d,"kind":"PERMANENT"}
                    """.formatted(loan1.getId(), agentA.getId())))
            .andExpect(status().isOk());

        // I11: UNASSIGNED in branch1 returns loan2 only (not loan1, not loanB2, not loanClosed)
        mockMvc.perform(get("/api/business/agent-assignments/loans")
                .param("filter", "UNASSIGNED")
                .with(authentication(b1Mgr)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content.length()").value(1))
            .andExpect(jsonPath("$.content[0].loanId").value(loan2.getId()));

        // I12: OWN scope agentA sees only loan1 in branch1
        Authentication agentAuth = AccessAuthentications.fromClaims(new AccessClaims(
            agentA.getId(), agentA.getLoginId(), LoanType.BUSINESS, Set.of(branch1.getId()),
            Set.of(AgentAssignmentPermissions.VIEW),
            Map.of(AgentAssignmentPermissions.VIEW, DataScope.OWN),
            "jti-own"
        ));
        mockMvc.perform(get("/api/business/agent-assignments/loans")
                .with(authentication(agentAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content.length()").value(1))
            .andExpect(jsonPath("$.content[0].loanId").value(loan1.getId()));
    }

    @Test // I14
    void coverEndJobRevertsDueCoversClosesClosedLoansAndSkipsSecondRun() {
        // Due cover on loan1 (plannedEndDate = yesterday)
        saveAssignment(loan1.getId(), agentA.getId(), AssignmentKind.PERMANENT, TODAY.minusDays(10), TODAY.minusDays(5), null, null,
            AppTime.now(Clock.system(AppTime.IST)), manager.getId(), AssignmentEndReason.MOVED);
        saveAssignment(loan1.getId(), agentB.getId(), AssignmentKind.TEMPORARY, TODAY.minusDays(4), null, TODAY.minusDays(1), agentA.getId(),
            null, null, null);

        // Open row on closed loanClosed
        saveAssignment(loanClosed.getId(), agentA.getId(), AssignmentKind.PERMANENT, TODAY.minusDays(10), null, null, null,
            null, null, null);

        JobResult first = coverEndJob.run();
        assertThat(first.status()).isEqualTo(com.shreenidhi.microfin.common.jobs.JobStatus.SUCCESS);
        assertThat(first.processed()).isEqualTo(2);

        AgentLoanAssignment loan1Open = assignmentRepository.findOpenByLoanId(loan1.getId()).orElseThrow();
        assertThat(loan1Open.getAgentUserId()).isEqualTo(agentA.getId());
        assertThat(loan1Open.getKind()).isEqualTo(AssignmentKind.PERMANENT);
        assertThat(loan1Open.getStartDate()).isEqualTo(TODAY);

        assertThat(assignmentRepository.findOpenByLoanId(loanClosed.getId())).isEmpty();

        JobResult second = coverEndJob.run();
        assertThat(second.status()).isEqualTo(com.shreenidhi.microfin.common.jobs.JobStatus.SKIPPED);
    }

    @Test // I15
    void collectionReceiptRespectsOwnScopeAssignment() throws Exception {
        // Seed 1 installment on loan1 and loan2
        seedInstallment(loan1);
        seedInstallment(loan2);

        Authentication b1Mgr = mgrAuth(manager, DataScope.BRANCH, Set.of(branch1.getId()));
        mockMvc.perform(post("/api/business/agent-assignments/assign")
                .with(authentication(b1Mgr))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"loanIds":[%d],"agentUserId":%d,"kind":"PERMANENT"}
                    """.formatted(loan1.getId(), agentA.getId())))
            .andExpect(status().isOk());

        Authentication collectorAuth = AccessAuthentications.fromClaims(new AccessClaims(
            agentA.getId(), agentA.getLoginId(), LoanType.BUSINESS, Set.of(branch1.getId()),
            Set.of(CollectionPermissions.COLLECTION_RECORD),
            Map.of(CollectionPermissions.COLLECTION_RECORD, DataScope.OWN),
            "jti-col"
        ));

        // Assigned loan -> 201
        mockMvc.perform(post("/api/collection/receipts")
                .with(authentication(collectorAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "loanType":"BUSINESS",
                      "loanId":%d,
                      "amount":1000.00,
                      "modeCode":"CASH",
                      "requestId":"%s",
                      "collectedDate":"%s"
                    }
                    """.formatted(loan1.getId(), UUID.randomUUID(), TODAY)))
            .andExpect(status().isCreated());

        // Unassigned loan -> 404 (per T-08 OWN scope)
        mockMvc.perform(post("/api/collection/receipts")
                .with(authentication(collectorAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "loanType":"BUSINESS",
                      "loanId":%d,
                      "amount":1000.00,
                      "modeCode":"CASH",
                      "requestId":"%s",
                      "collectedDate":"%s"
                    }
                    """.formatted(loan2.getId(), UUID.randomUUID(), TODAY)))
            .andExpect(status().isNotFound());
    }

    @Test // I16
    void t24UserGuardBlocksBranchRemovalAndDeactivationWhileHoldingLoans() throws Exception {
        Authentication b1Mgr = mgrAuth(manager, DataScope.BRANCH, Set.of(branch1.getId()));
        mockMvc.perform(post("/api/business/agent-assignments/assign")
                .with(authentication(b1Mgr))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"loanIds":[%d],"agentUserId":%d,"kind":"PERMANENT"}
                    """.formatted(loan1.getId(), agentA.getId())))
            .andExpect(status().isOk());

        Authentication adminAuth = AccessAuthentications.fromClaims(new AccessClaims(
            manager.getId(), manager.getLoginId(), LoanType.BUSINESS, Set.of(branch1.getId(), branch2.getId()),
            Set.of(CorePermissions.USER_VIEW, CorePermissions.USER_EDIT, CorePermissions.USER_DEACTIVATE),
            Map.of(CorePermissions.USER_VIEW, DataScope.ALL, CorePermissions.USER_EDIT, DataScope.ALL,
                CorePermissions.USER_DEACTIVATE, DataScope.ALL),
            "jti-adm"
        ));

        // Deactivate fails with AGENT_HOLDS_LOANS
        mockMvc.perform(post("/api/users/{id}/deactivate", agentA.getId())
                .with(authentication(adminAuth)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("AGENT_HOLDS_LOANS"));

        // Drop branch1 fails with AGENT_HOLDS_LOANS
        mockMvc.perform(put("/api/users/{id}", agentA.getId())
                .with(authentication(adminAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "firstName":"Agent",
                      "lastName":"Alpha",
                      "employeeCode":"AGT01",
                      "roleIds":[%d],
                      "branchIds":[%d],
                      "primaryBranchId":%d
                    }
                    """.formatted(agentRole.getId(), branch2.getId(), branch2.getId())))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("AGENT_HOLDS_LOANS"));

        // Move loan1 to agentB, then deactivate succeeds
        mockMvc.perform(post("/api/business/agent-assignments/move")
                .with(authentication(b1Mgr))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"loanIds":[%d],"toAgentUserId":%d,"kind":"PERMANENT"}
                    """.formatted(loan1.getId(), agentB.getId())))
            .andExpect(status().isOk());

        mockMvc.perform(post("/api/users/{id}/deactivate", agentA.getId())
                .with(authentication(adminAuth)))
            .andExpect(status().isOk());
    }

    @Test // I17
    void forbiddenWithoutRequiredActionOnAllEightEndpoints() throws Exception {
        Authentication noPerms = AccessAuthentications.fromClaims(new AccessClaims(
            viewer.getId(), viewer.getLoginId(), LoanType.BUSINESS, Set.of(branch1.getId()),
            Set.of(), Map.of(), "jti-none"
        ));

        mockMvc.perform(get("/api/business/agent-assignments/agents").with(authentication(noPerms)))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/business/agent-assignments/loans").with(authentication(noPerms)))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/business/agent-assignments/loans/{id}/history", loan1.getId()).with(authentication(noPerms)))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/business/agent-assignments/eligible-agents").param("branchId", branch1.getId().toString())
                .with(authentication(noPerms)))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/business/agent-assignments/assign").with(authentication(noPerms))
                .contentType(MediaType.APPLICATION_JSON).content("{\"loanIds\":[1],\"agentUserId\":1,\"kind\":\"PERMANENT\"}"))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/business/agent-assignments/move").with(authentication(noPerms))
                .contentType(MediaType.APPLICATION_JSON).content("{\"loanIds\":[1],\"toAgentUserId\":1,\"kind\":\"PERMANENT\"}"))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/business/agent-assignments/remove").with(authentication(noPerms))
                .contentType(MediaType.APPLICATION_JSON).content("{\"loanIds\":[1]}"))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/business/agent-assignments/loans/{id}/end-cover", loan1.getId()).with(authentication(noPerms)))
            .andExpect(status().isForbidden());
    }

    @Test // I18
    void concurrentMoveSerializesCleanlyWithOneOpenRow() throws Exception {
        Authentication b1Mgr = mgrAuth(manager, DataScope.BRANCH, Set.of(branch1.getId()));
        mockMvc.perform(post("/api/business/agent-assignments/assign")
                .with(authentication(b1Mgr))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"loanIds":[%d],"agentUserId":%d,"kind":"PERMANENT"}
                    """.formatted(loan1.getId(), agentA.getId())))
            .andExpect(status().isOk());

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        Callable<Integer> task = () -> {
            ready.countDown();
            go.await();
            MvcResult res = mockMvc.perform(post("/api/business/agent-assignments/move")
                    .with(authentication(b1Mgr))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                        {"loanIds":[%d],"toAgentUserId":%d,"kind":"PERMANENT"}
                        """.formatted(loan1.getId(), agentB.getId())))
                .andReturn();
            return res.getResponse().getStatus();
        };

        Future<Integer> f1 = pool.submit(task);
        Future<Integer> f2 = pool.submit(task);
        ready.await();
        go.countDown();

        List<Integer> statuses = List.of(f1.get(), f2.get());
        pool.shutdown();

        assertThat(statuses).contains(200);
        assertThat(statuses.stream().filter(s -> s == 200).count()).isEqualTo(1);
        assertThat(statuses.stream().filter(s -> s == 400 || s == 409).count()).isEqualTo(1);
        assertThat(assignmentRepository.findOpenByLoanId(loan1.getId())).isPresent();
    }

    private void cleanAll() {
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        migrateJdbc.update("DELETE FROM sn_business.agent_loan_assignment");
        migrateJdbc.update("DELETE FROM sn_business.journal_line");
        migrateJdbc.update("DELETE FROM sn_business.journal_entry");
        migrateJdbc.update("DELETE FROM sn_business.loan_allocation");
        migrateJdbc.update("DELETE FROM sn_business.loan_receipt");
        migrateJdbc.update("DELETE FROM sn_business.cash_handover");
        migrateJdbc.update("DELETE FROM sn_business.loan_charge");
        migrateJdbc.update("DELETE FROM sn_business.loan_installment");
        migrateJdbc.update("DELETE FROM sn_business.loan_status_history");
        migrateJdbc.update("DELETE FROM sn_business.loan_account");
        migrateJdbc.update("DELETE FROM sn_core.product_document");
        migrateJdbc.update("DELETE FROM sn_core.penalty_slab");
        migrateJdbc.update("DELETE FROM sn_core.penalty_rule");
        migrateJdbc.update("DELETE FROM sn_core.loan_product_range");
        migrateJdbc.update("DELETE FROM sn_core.loan_product");
        migrateJdbc.update("DELETE FROM sn_core.audit_log");
        migrateJdbc.update("DELETE FROM sn_core.job_run_log");
        migrateJdbc.update("DELETE FROM sn_core.user_branch");
        migrateJdbc.update("DELETE FROM sn_core.user_role");
        migrateJdbc.update("DELETE FROM sn_core.role_permission WHERE role_id IN (SELECT id FROM sn_core.roles WHERE code LIKE 'T36_%')");
        migrateJdbc.update("DELETE FROM sn_core.roles WHERE code LIKE 'T36_%'");
        migrateJdbc.update("DELETE FROM sn_core.users WHERE id > 1");
        migrateJdbc.update("DELETE FROM sn_core.user_login WHERE id > 1");
        migrateJdbc.update("DELETE FROM sn_core.branch");
        migrateJdbc.update("DELETE FROM sn_core.region");
        migrateJdbc.update("DELETE FROM sn_core.state");
    }

    private Branch saveBranch(Long regionId, String code, String name, String prefix) {
        Branch b = new Branch();
        b.setRegionId(regionId);
        b.setCode(code);
        b.setName(name);
        b.setLoanType(RoleLoanType.BUSINESS);
        b.setReceiptPrefix(prefix);
        b.setActive(true);
        return branchRepository.saveAndFlush(b);
    }

    private Role createRole(String code, String name, RoleLoanType loanType, List<String> permCodes, DataScope scope) {
        Role r = new Role();
        r.setCode(code);
        r.setName(name);
        r.setLoanType(loanType);
        r.setActive(true);
        r = roleRepository.saveAndFlush(r);
        for (String permCode : permCodes) {
            Permission p = permissionRepository.findByCode(permCode).orElseThrow();
            RolePermission rp = new RolePermission();
            rp.setRoleId(r.getId());
            rp.setPermissionId(p.getId());
            rp.setScope(p.isScopeApplies() ? scope : DataScope.ALL);
            rolePermissionRepository.saveAndFlush(rp);
        }
        return r;
    }

    private User createUser(String phone, String empCode, String first, String last, List<Long> branchIds, Long roleId) {
        UserLogin login = new UserLogin();
        login.setPhone(phone);
        login.setPasswordHash("hash");
        login.setActive(true);
        login = userLoginRepository.saveAndFlush(login);

        User u = new User();
        u.setLoginId(login.getId());
        u.setEmployeeCode(empCode);
        u.setFirstName(first);
        u.setLastName(last);
        u.setActive(true);
        u = userRepository.saveAndFlush(u);

        boolean firstBranch = true;
        for (Long bId : branchIds) {
            UserBranch ub = new UserBranch();
            ub.setUserId(u.getId());
            ub.setBranchId(bId);
            ub.setPrimaryBranch(firstBranch);
            userBranchRepository.saveAndFlush(ub);
            firstBranch = false;
        }
        UserRole ur = new UserRole();
        ur.setUserId(u.getId());
        ur.setRoleId(roleId);
        userRoleRepository.saveAndFlush(ur);
        return u;
    }

    private BusinessLoanAccount saveLoan(String number, Long branchId, LoanStatus status) {
        BusinessLoanAccount l = new BusinessLoanAccount();
        l.setApplicationId(Math.abs(UUID.randomUUID().getMostSignificantBits()));
        l.setLoanNumber(number);
        l.setBorrowerId(100L);
        l.setBranchId(branchId);
        l.setProductId(productId);
        l.setPrincipal(new BigDecimal("10000.00"));
        l.setInterestRate(new BigDecimal("18.0000"));
        l.setRateBasis(RateBasis.PER_ANNUM);
        l.setInterestMethod(InterestMethod.FLAT);
        l.setTenureMonths(12);
        l.setRepaymentFrequency(RepaymentFrequency.MONTHLY);
        l.setTotalInterest(new BigDecimal("1800.00"));
        l.setTotalReceivable(new BigDecimal("11800.00"));
        l.setInstalmentAmount(new BigDecimal("1000.00"));
        l.setInstalmentCount(12);
        l.setDisbursedOn(TODAY.minusDays(30));
        l.setStartDate(TODAY.minusDays(29));
        l.setEndDate(TODAY.plusDays(330));
        l.setStatus(status);
        l.setStatusChangedAt(LocalDateTime.of(TODAY, java.time.LocalTime.NOON));
        l.setCachedOutstanding(new BigDecimal("11800.00"));
        return loanRepository.saveAndFlush(l);
    }

    private void seedInstallment(BusinessLoanAccount loan) {
        BusinessLoanInstallment inst = new BusinessLoanInstallment();
        inst.setLoanId(loan.getId());
        inst.setInstalmentNo(1);
        inst.setDueDate(TODAY.minusDays(1));
        inst.setPrincipalDue(new BigDecimal("850.00"));
        inst.setInterestDue(new BigDecimal("150.00"));
        inst.setTotalDue(new BigDecimal("1000.00"));
        inst.setStatus(InstallmentStatus.PENDING);
        installmentRepository.saveAndFlush(inst);
    }

    private void saveAssignment(
        Long loanId, Long agentId, AssignmentKind kind, LocalDate start, LocalDate end,
        LocalDate plannedEnd, Long revertTo, LocalDateTime endedAt, Long endedBy, AssignmentEndReason endReason
    ) {
        AgentLoanAssignment a = new AgentLoanAssignment();
        a.setLoanId(loanId);
        a.setAgentUserId(agentId);
        a.setKind(kind);
        a.setStartDate(start);
        a.setEndDate(end);
        a.setPlannedEndDate(plannedEnd);
        a.setRevertToAgentUserId(revertTo);
        a.setEndedAt(endedAt);
        a.setEndedBy(endedBy);
        a.setEndReason(endReason);
        assignmentRepository.saveAndFlush(a);
    }

    private static Authentication mgrAuth(User mgr, DataScope scope, Set<Long> branches) {
        return AccessAuthentications.fromClaims(new AccessClaims(
            mgr.getId(), mgr.getLoginId(), LoanType.BUSINESS, branches,
            Set.of(AgentAssignmentPermissions.VIEW, AgentAssignmentPermissions.MANAGE),
            Map.of(AgentAssignmentPermissions.VIEW, scope, AgentAssignmentPermissions.MANAGE, scope),
            "jti-mgr-" + mgr.getId()
        ));
    }
}
