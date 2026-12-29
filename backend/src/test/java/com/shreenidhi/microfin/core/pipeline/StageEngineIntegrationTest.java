package com.shreenidhi.microfin.core.pipeline;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.business.applications.BusinessStageSubjectPort;
import com.shreenidhi.microfin.business.customers.TestCustomers;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.security.AccessAuthentications;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.core.identity.domain.Permission;
import com.shreenidhi.microfin.core.identity.domain.PermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.Role;
import com.shreenidhi.microfin.core.identity.domain.RolePermission;
import com.shreenidhi.microfin.core.identity.domain.RolePermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.RoleRepository;
import com.shreenidhi.microfin.core.pipeline.api.StageView;
import com.shreenidhi.microfin.core.pipeline.domain.Stage;
import com.shreenidhi.microfin.core.pipeline.domain.StageEvent;
import com.shreenidhi.microfin.core.pipeline.domain.StageEventRepository;
import com.shreenidhi.microfin.core.pipeline.domain.StageRepository;
import java.util.ArrayList;
import java.util.LinkedHashMap;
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
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.mysql.MySQLContainer;

/**
 * Integration tests for Flyway V4, {@link StageEngine}, {@code StageAuditListener}, and
 * {@code PipelineController} (spec §11 I1–I14, I17).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, StageEngineIntegrationTest.TestPortsConfig.class})
@ActiveProfiles("test")
class StageEngineIntegrationTest {

    private static final Set<String> ALL_STAGE_ACT_CODES = Set.of(
        PipelinePermissions.PIPELINE_APPLY_ACT,
        PipelinePermissions.PIPELINE_DOCUMENTS_ACT,
        PipelinePermissions.PIPELINE_TELE_VERIFICATION_ACT,
        PipelinePermissions.PIPELINE_FEE_ACT,
        PipelinePermissions.PIPELINE_SHOP_VERIFICATION_ACT,
        PipelinePermissions.PIPELINE_DISBURSEMENT_ACT);

    @TestConfiguration
    static class TestPortsConfig {
        @Bean
        InMemoryStageSubjectPort groupStagePort() {
            return new InMemoryStageSubjectPort(LoanType.GROUP, "sn_group", "member_loan_application");
        }
    }

    @Autowired MockMvc mockMvc;
    @Autowired MySQLContainer mysqlContainer;
    @Autowired JdbcTemplate appJdbc;
    @Autowired TransactionTemplate transactionTemplate;
    @Autowired StageRepository stageRepository;
    @Autowired StageEventRepository stageEventRepository;
    @Autowired PermissionRepository permissionRepository;
    @Autowired RoleRepository roleRepository;
    @Autowired RolePermissionRepository rolePermissionRepository;
    @Autowired StageEngine stageEngine;
    @Autowired BusinessStageSubjectPort businessStagePort;
    @Autowired InMemoryStageSubjectPort groupStagePort;

    private Long actorUserId;
    private Long otherUserId;

    @BeforeEach
    void setup() {
        groupStagePort.clear();
        cleanDb();

        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        migrateJdbc.update(
            "INSERT INTO sn_core.user_login (username, password_hash, must_reset_password, active, created_at, created_by) "
                + "VALUES ('asha.k', '!', 0, 1, NOW(3), ?)",
            SystemUser.ID);
        Long loginId = migrateJdbc.queryForObject(
            "SELECT id FROM sn_core.user_login WHERE username = 'asha.k'", Long.class);
        migrateJdbc.update(
            "INSERT INTO sn_core.users (login_id, first_name, last_name, active, created_at, created_by) "
                + "VALUES (?, 'Asha', 'Kulkarni', 1, NOW(3), ?)",
            loginId, SystemUser.ID);
        actorUserId = migrateJdbc.queryForObject(
            "SELECT id FROM sn_core.users WHERE login_id = ?", Long.class, loginId);
        otherUserId = createUser(migrateJdbc, "ravi.p", "Ravi", "Patil");
    }

    private static Long createUser(JdbcTemplate migrateJdbc, String username, String first, String last) {
        migrateJdbc.update(
            "INSERT INTO sn_core.user_login (username, password_hash, must_reset_password, active, created_at, created_by) "
                + "VALUES (?, '!', 0, 1, NOW(3), ?)",
            username, SystemUser.ID);
        Long loginId = migrateJdbc.queryForObject(
            "SELECT id FROM sn_core.user_login WHERE username = ?", Long.class, username);
        migrateJdbc.update(
            "INSERT INTO sn_core.users (login_id, first_name, last_name, active, created_at, created_by) "
                + "VALUES (?, ?, ?, 1, NOW(3), ?)",
            loginId, first, last, SystemUser.ID);
        return migrateJdbc.queryForObject("SELECT id FROM sn_core.users WHERE login_id = ?", Long.class, loginId);
    }

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
        groupStagePort.clear();
        cleanDb();
    }

    private void seedBusinessApp(
        long id,
        String currentStage,
        StageStatus stageStatus,
        ApplicationStatus status,
        long branchId,
        long createdBy
    ) {
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        long customerId = TestCustomers.insert(migrateJdbc, branchId);
        StageStatus effStageStatus = stageStatus != null ? stageStatus : StageStatus.PENDING;
        ApplicationStatus effStatus = status != null ? status : ApplicationStatus.IN_PROGRESS;
        migrateJdbc.update(
            "INSERT INTO sn_business.loan_application "
                + "(id, application_number, customer_id, branch_id, product_id, requested_amount, sanctioned_amount, "
                + "interest_rate, rate_basis, interest_method, repayment_frequency, tenure_months, "
                + "terms_accepted, current_stage, stage_status, status, applied_on, created_at, created_by) "
                + "VALUES (?, ?, ?, ?, 1, 50000.00, 50000.00, 1.5000, 'MONTHLY', 'FLAT', 'DAILY', 12, "
                + "1, ?, ?, ?, '2026-01-10', NOW(3), ?)",
            id, "B01/26-27/S" + id, customerId, branchId, currentStage, effStageStatus.name(), effStatus.name(),
            createdBy);
    }

    private void cleanDb() {
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        migrateJdbc.update("DELETE FROM sn_business.application_file");
        migrateJdbc.update("DELETE FROM sn_business.guarantor");
        migrateJdbc.update("DELETE FROM sn_business.guarantor_lock");
        migrateJdbc.update("DELETE FROM sn_business.loan_application");
        migrateJdbc.update("DELETE FROM sn_business.customer_file");
        migrateJdbc.update("DELETE FROM sn_business.customer");
        migrateJdbc.update("DELETE FROM sn_core.stage_event");
        migrateJdbc.update("DELETE FROM sn_core.audit_log");
        migrateJdbc.update("DELETE FROM sn_core.user_branch");
        migrateJdbc.update("DELETE FROM sn_core.user_role");
        migrateJdbc.update("DELETE FROM sn_core.refresh_token");
        migrateJdbc.update("DELETE FROM sn_core.login_audit");
        migrateJdbc.update("DELETE FROM sn_core.users WHERE id <> ?", SystemUser.ID);
        migrateJdbc.update("DELETE FROM sn_core.user_login WHERE id <> ?", SystemUser.ID);
    }

    @Test // I1
    void flywayV4PopulatesStagesBarriersPermissionsAndAdminGrants() {
        List<Stage> stages = stageRepository.findAll();
        assertThat(stages).hasSize(11);
        for (Stage s : stages) {
            assertThat(s.getPermissionCode()).isEqualTo("pipeline." + s.getCode().toLowerCase() + ".act");
            boolean expectedBarrier = "FEE".equals(s.getCode()) || "DISBURSEMENT".equals(s.getCode());
            assertThat(s.isSendBackBarrier()).isEqualTo(expectedBarrier);
        }

        List<Permission> pipelinePerms = permissionRepository.findAll().stream()
            .filter(p -> p.getCode().startsWith("pipeline."))
            .toList();
        assertThat(pipelinePerms).hasSize(10);

        Role admin = roleRepository.findByCode("ADMIN").orElseThrow();
        Map<Long, DataScope> adminScopes = rolePermissionRepository.findByRoleId(admin.getId()).stream()
            .collect(java.util.stream.Collectors.toMap(RolePermission::getPermissionId, RolePermission::getScope));
        for (Permission p : pipelinePerms) {
            assertThat(adminScopes.get(p.getId())).isEqualTo(DataScope.ALL);
        }

        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        assertThatThrownBy(() -> migrateJdbc.update(
            "INSERT INTO sn_core.stage (loan_type, code, name, sort_order, permission_code, created_at, created_by) "
                + "VALUES ('BOTH', 'BAD', 'Bad', 99, 'pipeline.apply.act', NOW(3), 1)"))
            .isInstanceOf(DataAccessException.class)
            .hasMessageContaining("ck_stage_loan_type");
    }

    @Test // I2
    void businessHappyPathWritesSixStageEventsAndAuditLogs() {
        setAuth(actorUserId, LoanType.BUSINESS, Set.of(10L), ALL_STAGE_ACT_CODES, DataScope.BRANCH);
        seedBusinessApp(101L, null, null, null, 10L, actorUserId);

        StageRef ref = new StageRef(LoanType.BUSINESS, 101L);
        StageView started = stageEngine.start(ref);
        assertThat(started).isEqualTo(new StageView(101L, "DOCUMENTS", StageStatus.PENDING, ApplicationStatus.IN_PROGRESS));

        assertThat(stageEngine.complete(ref, "DOCUMENTS", "Docs ok").currentStage()).isEqualTo("TELE_VERIFICATION");
        assertThat(stageEngine.complete(ref, "TELE_VERIFICATION", "Tele ok").currentStage()).isEqualTo("FEE");
        StageView afterFee = stageEngine.complete(ref, "FEE", "Fee paid");
        assertThat(afterFee.currentStage()).isEqualTo("SHOP_VERIFICATION");
        assertThat(afterFee.status()).isEqualTo(ApplicationStatus.IN_PROGRESS);

        StageView approved = stageEngine.complete(ref, "SHOP_VERIFICATION", "Shop ok");
        assertThat(approved).isEqualTo(new StageView(101L, "DISBURSEMENT", StageStatus.PENDING, ApplicationStatus.APPROVED));

        StageView disbursed = stageEngine.complete(ref, "DISBURSEMENT", "Disbursed");
        assertThat(disbursed).isEqualTo(new StageView(101L, "DISBURSEMENT", StageStatus.DONE, ApplicationStatus.DISBURSED));

        List<StageEvent> events = stageEventRepository.findByLoanTypeAndApplicationIdOrderBySeqAsc(LoanType.BUSINESS, 101L);
        assertThat(events).hasSize(6);
        assertThat(events).extracting(StageEvent::getSeq).containsExactly(1, 2, 3, 4, 5, 6);
        assertThat(events.getFirst().getKind()).isEqualTo(StageEventKind.START);
        assertThat(events.getLast().getApplicationStatus()).isEqualTo(ApplicationStatus.DISBURSED);

        Integer auditCount = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.audit_log WHERE action = 'STAGE' AND schema_name = 'sn_business' "
                + "AND table_name = 'loan_application' AND row_id = 101",
            Integer.class);
        assertThat(auditCount).isEqualTo(6);

        StageState finalState = businessStagePort.find(101L).orElseThrow();
        assertThat(finalState.currentStage()).isEqualTo("DISBURSEMENT");
        assertThat(finalState.stageStatus()).isEqualTo(StageStatus.DONE);
        assertThat(finalState.status()).isEqualTo(ApplicationStatus.DISBURSED);
    }

    @Test // I3
    void groupHappyPathSkipsShopVerificationAndWritesFiveEvents() {
        setAuth(actorUserId, LoanType.GROUP, Set.of(20L), ALL_STAGE_ACT_CODES, DataScope.BRANCH);
        groupStagePort.seed(202L, null, null, null, 20L, actorUserId);

        StageRef ref = new StageRef(LoanType.GROUP, 202L);
        assertThat(stageEngine.start(ref).currentStage()).isEqualTo("DOCUMENTS");
        assertThat(stageEngine.complete(ref, "DOCUMENTS", null).currentStage()).isEqualTo("TELE_VERIFICATION");
        assertThat(stageEngine.complete(ref, "TELE_VERIFICATION", null).currentStage()).isEqualTo("FEE");
        StageView approved = stageEngine.complete(ref, "FEE", null);
        assertThat(approved.currentStage()).isEqualTo("DISBURSEMENT");
        assertThat(approved.status()).isEqualTo(ApplicationStatus.APPROVED);
        StageView disbursed = stageEngine.complete(ref, "DISBURSEMENT", null);
        assertThat(disbursed.status()).isEqualTo(ApplicationStatus.DISBURSED);

        List<StageEvent> events = stageEventRepository.findByLoanTypeAndApplicationIdOrderBySeqAsc(LoanType.GROUP, 202L);
        assertThat(events).hasSize(5);
        assertThat(events).extracting(StageEvent::getSeq).containsExactly(1, 2, 3, 4, 5);
    }

    @Test // I4, I5, I6
    void completeEnforcesActionPermissionBranchScopeAndOwnScope() {
        seedBusinessApp(301L, "DOCUMENTS", StageStatus.PENDING, ApplicationStatus.IN_PROGRESS, 10L, actorUserId);
        StageRef ref = new StageRef(LoanType.BUSINESS, 301L);

        // I4: lacks pipeline.documents.act
        setAuth(actorUserId, LoanType.BUSINESS, Set.of(10L), Set.of(PipelinePermissions.PIPELINE_FEE_ACT), DataScope.ALL);
        assertThatThrownBy(() -> stageEngine.complete(ref, "DOCUMENTS", null))
            .isInstanceOf(ForbiddenException.class);
        assertThat(stageEventRepository.findByLoanTypeAndApplicationIdOrderBySeqAsc(LoanType.BUSINESS, 301L)).isEmpty();

        // I5: BRANCH scope on another branch
        setAuth(actorUserId, LoanType.BUSINESS, Set.of(99L), Set.of(PipelinePermissions.PIPELINE_DOCUMENTS_ACT), DataScope.BRANCH);
        assertThatThrownBy(() -> stageEngine.complete(ref, "DOCUMENTS", null))
            .isInstanceOf(ForbiddenException.class);

        // I6: OWN scope, different assigned user -> 403; same assigned user -> ok
        setAuth(actorUserId + 1, LoanType.BUSINESS, Set.of(10L), Set.of(PipelinePermissions.PIPELINE_DOCUMENTS_ACT), DataScope.OWN);
        assertThatThrownBy(() -> stageEngine.complete(ref, "DOCUMENTS", null))
            .isInstanceOf(ForbiddenException.class);

        setAuth(actorUserId, LoanType.BUSINESS, Set.of(10L), Set.of(PipelinePermissions.PIPELINE_DOCUMENTS_ACT), DataScope.OWN);
        StageView moved = stageEngine.complete(ref, "DOCUMENTS", "Own user ok");
        assertThat(moved.currentStage()).isEqualTo("TELE_VERIFICATION");
    }

    @Test // I7, I8, I9, I10, I11
    void sendBackAndRejectEndpointsEnforceRulesAndValidation() throws Exception {
        Authentication feeAuth = authFor(
            actorUserId, LoanType.BUSINESS, Set.of(10L),
            Set.of(PipelinePermissions.PIPELINE_FEE_ACT, PipelinePermissions.PIPELINE_TELE_VERIFICATION_ACT),
            DataScope.BRANCH);

        // I7: sendBack FEE -> TELE_VERIFICATION, then complete(TELE_VERIFICATION) -> FEE
        seedBusinessApp(401L, "FEE", StageStatus.PENDING, ApplicationStatus.IN_PROGRESS, 10L, actorUserId);
        mockMvc.perform(post("/api/pipeline/applications/401/send-back")
                .with(authentication(feeAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"FEE","toStage":"TELE_VERIFICATION","reason":"Re-check phone"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currentStage").value("TELE_VERIFICATION"))
            .andExpect(jsonPath("$.stageStatus").value("SENT_BACK"))
            .andExpect(jsonPath("$.status").value("IN_PROGRESS"));

        setAuth(actorUserId, LoanType.BUSINESS, Set.of(10L),
            Set.of(PipelinePermissions.PIPELINE_TELE_VERIFICATION_ACT), DataScope.BRANCH);
        StageView reVerified = stageEngine.complete(
            new StageRef(LoanType.BUSINESS, 401L), "TELE_VERIFICATION", "Call verified");
        assertThat(reVerified.currentStage()).isEqualTo("FEE");
        assertThat(reVerified.stageStatus()).isEqualTo(StageStatus.PENDING);

        // I8: stale expectedStage -> 409 CONFLICT, no event added
        int beforeCount = stageEventRepository.findByLoanTypeAndApplicationIdOrderBySeqAsc(LoanType.BUSINESS, 401L).size();
        mockMvc.perform(post("/api/pipeline/applications/401/send-back")
                .with(authentication(feeAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"TELE_VERIFICATION","toStage":"APPLY","reason":"Stale"}
                    """))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("CONFLICT"));
        assertThat(stageEventRepository.findByLoanTypeAndApplicationIdOrderBySeqAsc(LoanType.BUSINESS, 401L))
            .hasSize(beforeCount);

        // I10: holding only pipeline.documents.act while app is at FEE -> 403
        seedBusinessApp(402L, "FEE", StageStatus.PENDING, ApplicationStatus.IN_PROGRESS, 10L, actorUserId);
        Authentication docsOnly = authFor(actorUserId, LoanType.BUSINESS, Set.of(10L),
            Set.of(PipelinePermissions.PIPELINE_DOCUMENTS_ACT), DataScope.ALL);
        mockMvc.perform(post("/api/pipeline/applications/402/reject")
                .with(authentication(docsOnly))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"FEE","reason":"Wrong stage perm"}
                    """))
            .andExpect(status().isForbidden());

        // T-35 rule 10: generic reject at FEE -> 400 USE_STAGE_ENDPOINT (dedicated fee endpoint instead)
        mockMvc.perform(post("/api/pipeline/applications/402/reject")
                .with(authentication(feeAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"FEE","reason":"Fee unpaid"}
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("USE_STAGE_ENDPOINT"));

        // I9: reject (at APPLY, where generic reject is allowed) -> FAILED/REJECTED, rejectionReason stored,
        // subsequent commands -> 400 APPLICATION_CLOSED
        appJdbc.update("UPDATE sn_business.loan_application SET current_stage = 'APPLY' WHERE id = 402");
        Authentication applyAuth = authFor(actorUserId, LoanType.BUSINESS, Set.of(10L),
            Set.of(PipelinePermissions.PIPELINE_APPLY_ACT), DataScope.ALL);
        mockMvc.perform(post("/api/pipeline/applications/402/reject")
                .with(authentication(applyAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"APPLY","reason":"Fee unpaid"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.stageStatus").value("FAILED"))
            .andExpect(jsonPath("$.status").value("REJECTED"));
        assertThat(appJdbc.queryForObject(
            "SELECT rejection_reason FROM sn_business.loan_application WHERE id = 402", String.class))
            .isEqualTo("Fee unpaid");

        mockMvc.perform(post("/api/pipeline/applications/402/send-back")
                .with(authentication(feeAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"FEE","toStage":"APPLY","reason":"Reopen"}
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("APPLICATION_CLOSED"));

        setAuth(actorUserId, LoanType.BUSINESS, Set.of(10L), ALL_STAGE_ACT_CODES, DataScope.ALL);
        assertThatThrownBy(() -> stageEngine.complete(new StageRef(LoanType.BUSINESS, 402L), "DOCUMENTS", null))
            .extracting("code").isEqualTo("APPLICATION_CLOSED");

        // I11: no pipeline.*.act -> 403 on both; anonymous -> 401 on both; blank or 501-char reason -> 400 VALIDATION_FAILED
        Authentication viewOnly = authFor(actorUserId, LoanType.BUSINESS, Set.of(10L),
            Set.of(PipelinePermissions.PIPELINE_STAGE_VIEW), DataScope.ALL);
        mockMvc.perform(post("/api/pipeline/applications/401/send-back")
                .with(authentication(viewOnly))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"TELE_VERIFICATION","toStage":"DOCUMENTS","reason":"No perm"}
                    """))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/pipeline/applications/401/reject")
                .with(authentication(viewOnly))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"TELE_VERIFICATION","reason":"No perm"}
                    """))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/pipeline/applications/401/send-back")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"TELE_VERIFICATION","toStage":"DOCUMENTS","reason":"Anon"}
                    """))
            .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/pipeline/applications/401/reject")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"TELE_VERIFICATION","reason":"Anon"}
                    """))
            .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/pipeline/applications/401/send-back")
                .with(authentication(feeAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"FEE","toStage":"TELE_VERIFICATION","reason":"   "}
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        String longReason = "x".repeat(501);
        mockMvc.perform(post("/api/pipeline/applications/401/reject")
                .with(authentication(feeAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedStage\":\"FEE\",\"reason\":\"" + longReason + "\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    @Test // I12, I13
    void stagesAndHistoryEndpointsEnforcePermissionsScopeAndReturnExpectedData() throws Exception {
        Authentication bizView = authFor(actorUserId, LoanType.BUSINESS, Set.of(10L),
            Set.of(PipelinePermissions.PIPELINE_STAGE_VIEW, PipelinePermissions.PIPELINE_HISTORY_VIEW), DataScope.BRANCH);
        Authentication grpView = authFor(actorUserId, LoanType.GROUP, Set.of(10L),
            Set.of(PipelinePermissions.PIPELINE_STAGE_VIEW), DataScope.ALL);
        Authentication noPipelinePerm = authFor(actorUserId, LoanType.BUSINESS, Set.of(10L),
            Set.of(PipelinePermissions.PIPELINE_DOCUMENTS_ACT), DataScope.ALL);

        // I12
        mockMvc.perform(get("/api/pipeline/stages").with(authentication(bizView)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(6))
            .andExpect(jsonPath("$[*].code").value(org.hamcrest.Matchers.contains(
                "APPLY", "DOCUMENTS", "TELE_VERIFICATION", "FEE", "SHOP_VERIFICATION", "DISBURSEMENT")));

        mockMvc.perform(get("/api/pipeline/stages").with(authentication(grpView)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(5))
            .andExpect(jsonPath("$[*].code").value(org.hamcrest.Matchers.contains(
                "APPLY", "DOCUMENTS", "TELE_VERIFICATION", "FEE", "DISBURSEMENT")));

        mockMvc.perform(get("/api/pipeline/stages").with(authentication(noPipelinePerm)))
            .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/pipeline/stages")).andExpect(status().isUnauthorized());

        // I13: create 2 events for app 501 on branch 10
        setAuth(actorUserId, LoanType.BUSINESS, Set.of(10L), ALL_STAGE_ACT_CODES, DataScope.BRANCH);
        seedBusinessApp(501L, null, null, null, 10L, actorUserId);
        stageEngine.start(new StageRef(LoanType.BUSINESS, 501L));
        stageEngine.complete(new StageRef(LoanType.BUSINESS, 501L), "DOCUMENTS", "Verified");

        mockMvc.perform(get("/api/pipeline/applications/501/history").with(authentication(bizView)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(2))
            .andExpect(jsonPath("$[0].seq").value(1))
            .andExpect(jsonPath("$[0].byUserName").value("Asha Kulkarni"))
            .andExpect(jsonPath("$[1].seq").value(2))
            .andExpect(jsonPath("$[1].remarks").value("Verified"));

        mockMvc.perform(get("/api/pipeline/applications/501/history").with(authentication(noPipelinePerm)))
            .andExpect(status().isForbidden());

        Authentication otherBranch = authFor(actorUserId, LoanType.BUSINESS, Set.of(99L),
            Set.of(PipelinePermissions.PIPELINE_HISTORY_VIEW), DataScope.BRANCH);
        mockMvc.perform(get("/api/pipeline/applications/501/history").with(authentication(otherBranch)))
            .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/pipeline/applications/9999/history").with(authentication(bizView)))
            .andExpect(status().isNotFound());
    }

    @Test // I14
    void concurrentCompleteAllowsOnlyOneWinnerAndThrowsConflictForSecond() throws Exception {
        seedBusinessApp(601L, "DOCUMENTS", StageStatus.PENDING, ApplicationStatus.IN_PROGRESS, 10L, actorUserId);
        StageRef ref = new StageRef(LoanType.BUSINESS, 601L);

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Future<String>> futures = new ArrayList<>();
        try {
            // Two distinct users; both hold the code of the stage the application moves to, so the loser
            // passes the current-stage permission check (rule 11) and gets 409 from the stale check (rule 10).
            for (Long userId : List.of(actorUserId, otherUserId)) {
                Callable<String> task = () -> {
                    setAuth(userId, LoanType.BUSINESS, Set.of(10L),
                        Set.of(PipelinePermissions.PIPELINE_DOCUMENTS_ACT,
                            PipelinePermissions.PIPELINE_TELE_VERIFICATION_ACT), DataScope.ALL);
                    ready.countDown();
                    go.await();
                    try {
                        stageEngine.complete(ref, "DOCUMENTS", "Race");
                        return "OK";
                    } catch (ConflictException ex) {
                        return "CONFLICT";
                    } finally {
                        SecurityContextHolder.clearContext();
                    }
                };
                futures.add(pool.submit(task));
            }
            ready.await();
            go.countDown();
            List<String> outcomes = List.of(futures.get(0).get(), futures.get(1).get());
            assertThat(outcomes).containsExactlyInAnyOrder("OK", "CONFLICT");
        } finally {
            pool.shutdownNow();
        }

        List<StageEvent> raceEvents =
            stageEventRepository.findByLoanTypeAndApplicationIdOrderBySeqAsc(LoanType.BUSINESS, 601L);
        assertThat(raceEvents).hasSize(1);
        assertThat(raceEvents.getFirst().getByUserId()).isIn(actorUserId, otherUserId);
    }

    @Test // rule 11 before rule 10 (spec §8 steps 3-4): stale screen without the current stage's code -> 403
    void staleScreenChecksCurrentStagePermissionBeforeConflict() throws Exception {
        seedBusinessApp(611L, "TELE_VERIFICATION", StageStatus.PENDING, ApplicationStatus.IN_PROGRESS,
            10L, actorUserId);

        Authentication docsOnly = authFor(actorUserId, LoanType.BUSINESS, Set.of(10L),
            Set.of(PipelinePermissions.PIPELINE_DOCUMENTS_ACT), DataScope.ALL);
        mockMvc.perform(post("/api/pipeline/applications/611/reject")
                .with(authentication(docsOnly))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"DOCUMENTS","reason":"Stale screen"}
                    """))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/pipeline/applications/611/send-back")
                .with(authentication(docsOnly))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"DOCUMENTS","toStage":"APPLY","reason":"Stale screen"}
                    """))
            .andExpect(status().isForbidden());
        setAuth(actorUserId, LoanType.BUSINESS, Set.of(10L),
            Set.of(PipelinePermissions.PIPELINE_DOCUMENTS_ACT), DataScope.ALL);
        assertThatThrownBy(() -> stageEngine.complete(new StageRef(LoanType.BUSINESS, 611L), "DOCUMENTS", null))
            .isInstanceOf(ForbiddenException.class);

        // With the current stage's code the stale screen gets 409, and the message does not name the stage.
        Authentication teleOnly = authFor(actorUserId, LoanType.BUSINESS, Set.of(10L),
            Set.of(PipelinePermissions.PIPELINE_TELE_VERIFICATION_ACT), DataScope.ALL);
        mockMvc.perform(post("/api/pipeline/applications/611/reject")
                .with(authentication(teleOnly))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"DOCUMENTS","reason":"Stale screen"}
                    """))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("CONFLICT"))
            .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.not(
                org.hamcrest.Matchers.containsString("TELE_VERIFICATION"))));
        assertThat(stageEventRepository.findByLoanTypeAndApplicationIdOrderBySeqAsc(LoanType.BUSINESS, 611L))
            .isEmpty();
    }

    @Test // spec §7 / §10: STAGE_NOT_EARLIER, STAGE_UNKNOWN, remarks over 500 characters
    void sendBackAndCompleteRejectBadTargetsAndLongRemarks() throws Exception {
        Authentication feeAuth = authFor(actorUserId, LoanType.BUSINESS, Set.of(10L),
            Set.of(PipelinePermissions.PIPELINE_FEE_ACT), DataScope.ALL);
        seedBusinessApp(621L, "FEE", StageStatus.PENDING, ApplicationStatus.IN_PROGRESS,
            10L, actorUserId);

        for (String target : List.of("FEE", "SHOP_VERIFICATION")) {
            mockMvc.perform(post("/api/pipeline/applications/621/send-back")
                    .with(authentication(feeAuth))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"expectedStage\":\"FEE\",\"toStage\":\"" + target
                        + "\",\"reason\":\"Not earlier\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("STAGE_NOT_EARLIER"));
        }

        // Inactive target -> STAGE_UNKNOWN (restored afterwards; StageList reads the table on every call)
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        migrateJdbc.update("UPDATE sn_core.stage SET active = 0 WHERE loan_type = 'BUSINESS' AND code = 'DOCUMENTS'");
        try {
            mockMvc.perform(post("/api/pipeline/applications/621/send-back")
                    .with(authentication(feeAuth))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                        {"expectedStage":"FEE","toStage":"DOCUMENTS","reason":"Inactive target"}
                        """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("STAGE_UNKNOWN"));
        } finally {
            migrateJdbc.update("UPDATE sn_core.stage SET active = 1 WHERE loan_type = 'BUSINESS' AND code = 'DOCUMENTS'");
        }

        // Other loan type's stage (SHOP_VERIFICATION on group) -> STAGE_UNKNOWN
        groupStagePort.seed(622L, "DISBURSEMENT", StageStatus.PENDING, ApplicationStatus.APPROVED, 10L, actorUserId);
        Authentication groupDisb = authFor(actorUserId, LoanType.GROUP, Set.of(10L),
            Set.of(PipelinePermissions.PIPELINE_DISBURSEMENT_ACT), DataScope.ALL);
        mockMvc.perform(post("/api/pipeline/applications/622/send-back")
                .with(authentication(groupDisb))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"DISBURSEMENT","toStage":"SHOP_VERIFICATION","reason":"Wrong loan type"}
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("STAGE_UNKNOWN"));

        // complete with 501-character remarks -> VALIDATION_FAILED, nothing written
        setAuth(actorUserId, LoanType.BUSINESS, Set.of(10L),
            Set.of(PipelinePermissions.PIPELINE_FEE_ACT), DataScope.ALL);
        assertThatThrownBy(() -> stageEngine.complete(
                new StageRef(LoanType.BUSINESS, 621L), "FEE", "r".repeat(501)))
            .extracting("code").isEqualTo("VALIDATION_FAILED");
        assertThat(stageEventRepository.findByLoanTypeAndApplicationIdOrderBySeqAsc(LoanType.BUSINESS, 621L))
            .isEmpty();
    }

    @Test // rule 14: audit before-state is the locked row's state, not derived from the stage list
    void auditBeforeStateComesFromTheLockedApplication() {
        // Unusual (e.g. migrated) row: APPROVED while still at TELE_VERIFICATION.
        seedBusinessApp(631L, "TELE_VERIFICATION", StageStatus.SENT_BACK, ApplicationStatus.APPROVED,
            10L, actorUserId);
        setAuth(actorUserId, LoanType.BUSINESS, Set.of(10L),
            Set.of(PipelinePermissions.PIPELINE_TELE_VERIFICATION_ACT), DataScope.ALL);
        stageEngine.reject(new StageRef(LoanType.BUSINESS, 631L), "TELE_VERIFICATION", "Failed call");

        Map<String, Object> row = appJdbc.queryForMap(
            "SELECT JSON_UNQUOTE(JSON_EXTRACT(before_json, '$.currentStage')) AS bs, "
                + "JSON_UNQUOTE(JSON_EXTRACT(before_json, '$.stageStatus')) AS bss, "
                + "JSON_UNQUOTE(JSON_EXTRACT(before_json, '$.status')) AS bst, "
                + "JSON_UNQUOTE(JSON_EXTRACT(after_json, '$.status')) AS ast "
                + "FROM sn_core.audit_log WHERE action = 'STAGE' AND row_id = 631");
        assertThat(row.get("bs")).isEqualTo("TELE_VERIFICATION");
        assertThat(row.get("bss")).isEqualTo("SENT_BACK");
        assertThat(row.get("bst")).isEqualTo("APPROVED");
        assertThat(row.get("ast")).isEqualTo("REJECTED");
    }

    @Test // I17
    void moduleRollbackRevertsStageEventAuditLogAndPortState() {
        setAuth(actorUserId, LoanType.BUSINESS, Set.of(10L), ALL_STAGE_ACT_CODES, DataScope.ALL);
        seedBusinessApp(701L, "DOCUMENTS", StageStatus.PENDING, ApplicationStatus.IN_PROGRESS, 10L, actorUserId);

        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
            stageEngine.complete(new StageRef(LoanType.BUSINESS, 701L), "DOCUMENTS", "Will rollback");
            throw new IllegalStateException("Simulated module failure");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(stageEventRepository.findByLoanTypeAndApplicationIdOrderBySeqAsc(LoanType.BUSINESS, 701L)).isEmpty();
        Integer auditCount = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.audit_log WHERE row_id = 701", Integer.class);
        assertThat(auditCount).isZero();
        StageState state = businessStagePort.find(701L).orElseThrow();
        assertThat(state.currentStage()).isEqualTo("DOCUMENTS");
        assertThat(state.stageStatus()).isEqualTo(StageStatus.PENDING);
    }

    private static void setAuth(
        Long userId,
        LoanType loanType,
        Set<Long> branchIds,
        Set<String> codes,
        DataScope scope
    ) {
        Authentication auth = authFor(userId, loanType, branchIds, codes, scope);
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    private static Authentication authFor(
        Long userId,
        LoanType loanType,
        Set<Long> branchIds,
        Set<String> codes,
        DataScope scope
    ) {
        Map<String, DataScope> grants = new LinkedHashMap<>();
        for (String code : codes) {
            grants.put(code, scope);
        }
        return AccessAuthentications.from(
            new AccessClaims(userId, loanType, branchIds, grants),
            "asha.k", "Asha Kulkarni");
    }
}
