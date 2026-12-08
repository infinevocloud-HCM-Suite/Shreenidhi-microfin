package com.shreenidhi.microfin.core.pipeline;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shreenidhi.microfin.TestcontainersConfiguration;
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
 * Integration tests for Flyway V12, {@link StageEngine}, {@code StageAuditListener}, and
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
        InMemoryStageSubjectPort businessStagePort() {
            return new InMemoryStageSubjectPort(LoanType.BUSINESS, "sn_business", "loan_application");
        }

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
    @Autowired InMemoryStageSubjectPort businessStagePort;
    @Autowired InMemoryStageSubjectPort groupStagePort;

    private Long actorUserId;

    @BeforeEach
    void setup() {
        businessStagePort.clear();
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
    }

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
        businessStagePort.clear();
        groupStagePort.clear();
        cleanDb();
    }

    private void cleanDb() {
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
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
    void flywayV12PopulatesStagesBarriersPermissionsAndAdminGrants() {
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
        assertThat(pipelinePerms).hasSize(8);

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
        businessStagePort.seed(101L, null, null, null, 10L, actorUserId);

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
        businessStagePort.seed(301L, "DOCUMENTS", StageStatus.PENDING, ApplicationStatus.IN_PROGRESS, 10L, actorUserId);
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
        Authentication teleAuth = authFor(
            actorUserId, LoanType.BUSINESS, Set.of(10L),
            Set.of(PipelinePermissions.PIPELINE_TELE_VERIFICATION_ACT, PipelinePermissions.PIPELINE_DOCUMENTS_ACT),
            DataScope.BRANCH);

        // I7: sendBack TELE_VERIFICATION -> DOCUMENTS, then complete(DOCUMENTS) -> TELE_VERIFICATION
        businessStagePort.seed(401L, "TELE_VERIFICATION", StageStatus.PENDING, ApplicationStatus.IN_PROGRESS, 10L, actorUserId);
        mockMvc.perform(post("/api/pipeline/applications/401/send-back")
                .with(authentication(teleAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"TELE_VERIFICATION","toStage":"DOCUMENTS","reason":"Blurry Aadhaar"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currentStage").value("DOCUMENTS"))
            .andExpect(jsonPath("$.stageStatus").value("SENT_BACK"))
            .andExpect(jsonPath("$.status").value("IN_PROGRESS"));

        setAuth(actorUserId, LoanType.BUSINESS, Set.of(10L),
            Set.of(PipelinePermissions.PIPELINE_DOCUMENTS_ACT), DataScope.BRANCH);
        StageView reVerified = stageEngine.complete(new StageRef(LoanType.BUSINESS, 401L), "DOCUMENTS", "Clear scan");
        assertThat(reVerified.currentStage()).isEqualTo("TELE_VERIFICATION");
        assertThat(reVerified.stageStatus()).isEqualTo(StageStatus.PENDING);

        // I8: stale expectedStage -> 409 CONFLICT, no event added
        int beforeCount = stageEventRepository.findByLoanTypeAndApplicationIdOrderBySeqAsc(LoanType.BUSINESS, 401L).size();
        mockMvc.perform(post("/api/pipeline/applications/401/send-back")
                .with(authentication(teleAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"DOCUMENTS","toStage":"APPLY","reason":"Stale"}
                    """))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("CONFLICT"));
        assertThat(stageEventRepository.findByLoanTypeAndApplicationIdOrderBySeqAsc(LoanType.BUSINESS, 401L))
            .hasSize(beforeCount);

        // I10: holding only pipeline.fee.act while app is at DOCUMENTS -> 403
        businessStagePort.seed(402L, "DOCUMENTS", StageStatus.PENDING, ApplicationStatus.IN_PROGRESS, 10L, actorUserId);
        Authentication feeOnly = authFor(actorUserId, LoanType.BUSINESS, Set.of(10L),
            Set.of(PipelinePermissions.PIPELINE_FEE_ACT), DataScope.ALL);
        mockMvc.perform(post("/api/pipeline/applications/402/reject")
                .with(authentication(feeOnly))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"DOCUMENTS","reason":"Wrong stage perm"}
                    """))
            .andExpect(status().isForbidden());

        // I9: reject -> FAILED/REJECTED, rejectionReason stored, subsequent commands -> 400 APPLICATION_CLOSED
        mockMvc.perform(post("/api/pipeline/applications/402/reject")
                .with(authentication(teleAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"DOCUMENTS","reason":"Forged KYC"}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.stageStatus").value("FAILED"))
            .andExpect(jsonPath("$.status").value("REJECTED"));
        assertThat(businessStagePort.rejectionReason(402L)).contains("Forged KYC");

        mockMvc.perform(post("/api/pipeline/applications/402/send-back")
                .with(authentication(teleAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"DOCUMENTS","toStage":"APPLY","reason":"Reopen"}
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
                .with(authentication(teleAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"TELE_VERIFICATION","toStage":"DOCUMENTS","reason":"   "}
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        String longReason = "x".repeat(501);
        mockMvc.perform(post("/api/pipeline/applications/401/reject")
                .with(authentication(teleAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedStage\":\"TELE_VERIFICATION\",\"reason\":\"" + longReason + "\"}"))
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
            .andExpect(jsonPath("$[0].code").value("APPLY"))
            .andExpect(jsonPath("$[5].code").value("DISBURSEMENT"));

        mockMvc.perform(get("/api/pipeline/stages").with(authentication(grpView)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(5));

        mockMvc.perform(get("/api/pipeline/stages").with(authentication(noPipelinePerm)))
            .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/pipeline/stages")).andExpect(status().isUnauthorized());

        // I13: create 2 events for app 501 on branch 10
        setAuth(actorUserId, LoanType.BUSINESS, Set.of(10L), ALL_STAGE_ACT_CODES, DataScope.BRANCH);
        businessStagePort.seed(501L, null, null, null, 10L, actorUserId);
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
        businessStagePort.seed(601L, "DOCUMENTS", StageStatus.PENDING, ApplicationStatus.IN_PROGRESS, 10L, actorUserId);
        StageRef ref = new StageRef(LoanType.BUSINESS, 601L);

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        List<Future<String>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < 2; i++) {
                Callable<String> task = () -> {
                    setAuth(actorUserId, LoanType.BUSINESS, Set.of(10L),
                        Set.of(PipelinePermissions.PIPELINE_DOCUMENTS_ACT), DataScope.ALL);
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

        assertThat(stageEventRepository.findByLoanTypeAndApplicationIdOrderBySeqAsc(LoanType.BUSINESS, 601L))
            .hasSize(1);
    }

    @Test // I17
    void moduleRollbackRevertsStageEventAuditLogAndPortState() {
        setAuth(actorUserId, LoanType.BUSINESS, Set.of(10L), ALL_STAGE_ACT_CODES, DataScope.ALL);
        businessStagePort.seed(701L, "DOCUMENTS", StageStatus.PENDING, ApplicationStatus.IN_PROGRESS, 10L, actorUserId);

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
