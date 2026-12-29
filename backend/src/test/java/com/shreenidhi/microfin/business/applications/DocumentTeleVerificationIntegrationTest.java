package com.shreenidhi.microfin.business.applications;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.business.applications.domain.BusinessApplicationRepository;
import com.shreenidhi.microfin.business.customers.domain.Customer;
import com.shreenidhi.microfin.business.customers.domain.CustomerRepository;
import com.shreenidhi.microfin.business.customers.domain.CustomerStatus;
import com.shreenidhi.microfin.business.customers.domain.Gender;
import com.shreenidhi.microfin.business.customers.domain.MaritalStatus;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserLogin;
import com.shreenidhi.microfin.core.identity.domain.UserLoginRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import com.shreenidhi.microfin.core.masters.domain.Branch;
import com.shreenidhi.microfin.core.masters.domain.BranchRepository;
import com.shreenidhi.microfin.core.masters.domain.Region;
import com.shreenidhi.microfin.core.masters.domain.RegionRepository;
import com.shreenidhi.microfin.core.masters.domain.State;
import com.shreenidhi.microfin.core.masters.domain.StateRepository;
import com.shreenidhi.microfin.core.pipeline.PipelinePermissions;
import com.shreenidhi.microfin.core.settings.SettingsPermissions;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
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
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Integration tests for T-52 document verification and tele-verification (spec §11 I1–I21).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, DocumentTeleVerificationIntegrationTest.FixedClockConfig.class})
@ActiveProfiles("test")
class DocumentTeleVerificationIntegrationTest {

    @TestConfiguration
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock fixedT52Clock() {
            return Clock.fixed(Instant.parse("2026-12-23T06:00:00Z"), AppTime.IST);
        }
    }

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 23);
    private static final List<String> APPLICANT_MANDATORY_TYPES = List.of(
        "PHOTO", "AADHAAR", "PAN", "ADDRESS_PROOF", "BANK_STATEMENT", "CHEQUE");
    private static final AtomicLong SEQ = new AtomicLong(1);

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired MySQLContainer mysqlContainer;
    @Autowired JdbcTemplate appJdbc;
    @Autowired StateRepository stateRepository;
    @Autowired RegionRepository regionRepository;
    @Autowired BranchRepository branchRepository;
    @Autowired UserLoginRepository userLoginRepository;
    @Autowired UserRepository userRepository;
    @Autowired CustomerRepository customerRepository;
    @Autowired BusinessApplicationRepository applicationRepository;

    private Branch branch1;
    private Branch branch2;
    private User verifier;
    private Long blStdId;

    @BeforeEach
    void setUp() {
        cleanAll();
        JobActor.set(SystemUser.ID);

        State state = new State();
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

        branch1 = createBranch(region.getId(), "B01", "Branch 1");
        branch2 = createBranch(region.getId(), "B02", "Branch 2");
        verifier = createUser("verifier1", "Veri", "Fier");
        blStdId = appJdbc.queryForObject(
            "SELECT id FROM sn_core.loan_product WHERE code = 'BL-STD'", Long.class);
    }

    @AfterEach
    void tearDown() {
        JobActor.clear();
    }

    @Test // I1, I2, I3, I4, I9
    void documentVerifyChecksFilesMandatoryChecklistAndFileLinkWithoutCustomerView() throws Exception {
        // I1: setting seeded to 3
        String maxSetting = appJdbc.queryForObject(
            "SELECT setting_value FROM sn_core.app_setting WHERE setting_key = 'pipeline.tele_max_attempts'",
            String.class);
        assertThat(maxSetting).isEqualTo("3");

        Customer cust = createCustomer(branch1.getId(), "910000000001", "9876543210", CustomerStatus.ACTIVE);
        Customer otherCust = createCustomer(branch1.getId(), "910000000002", "9876543211", CustomerStatus.ACTIVE);
        List<Long> custFileIds = insertApplicantMandatoryFiles(cust.getId());
        long otherCustFileId = insertCustomerFile(otherCust.getId(), "AADHAAR");

        long appId = createApplication(cust.getId(), List.of(
            guarantorJson("G One", "9876500001", "222233334444"),
            guarantorJson("G Two", "9876500002", "333344445555")));
        List<Long> guarantorIds = appJdbc.queryForList(
            "SELECT id FROM sn_business.guarantor WHERE application_id = ? AND active = 1 ORDER BY seq_no ASC",
            Long.class, appId);
        long g1FileId = insertAppFile(appId, guarantorIds.get(0), "AADHAAR", true);
        long removedAppFileId = insertAppFile(appId, guarantorIds.get(0), "OTHER", false);

        Authentication docAuth = auth(verifier.getId(), Set.of(branch1.getId()), Map.of(
            PipelinePermissions.PIPELINE_DOCUMENTS_ACT, DataScope.BRANCH,
            PipelinePermissions.PIPELINE_APPLICATION_VIEW, DataScope.BRANCH));
        long v = versionOf(appId);

        // I3a: checks: [] -> MANDATORY_DOCUMENTS_MISSING, nothing written
        mockMvc.perform(post("/api/business/applications/{id}/documents/verify", appId)
                .with(authentication(docAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"DOCUMENTS","version":%d,"result":"APPROVED","checks":[]}
                    """.formatted(v)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("MANDATORY_DOCUMENTS_MISSING"));
        assertThat(count("sn_business.document_verification", appId)).isZero();

        // I3b: guarantor 2 missing AADHAAR -> MANDATORY_DOCUMENTS_MISSING
        String checksMissingG2 = buildChecksJson(custFileIds, List.of(g1FileId), "OK");
        mockMvc.perform(post("/api/business/applications/{id}/documents/verify", appId)
                .with(authentication(docAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"DOCUMENTS","version":%d,"result":"APPROVED","checks":%s}
                    """.formatted(v, checksMissingG2)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("MANDATORY_DOCUMENTS_MISSING"));

        // Add g2 file; test I3c: one REJECTED check -> DOCUMENT_CHECK_NOT_OK
        long g2FileId = insertAppFile(appId, guarantorIds.get(1), "AADHAAR", true);
        String checksWithRejected = buildChecksJson(custFileIds, List.of(g1FileId), "OK");
        checksWithRejected = checksWithRejected.substring(0, checksWithRejected.length() - 1)
            + ",{\"fileSource\":\"APPLICATION_FILE\",\"fileId\":" + g2FileId + ",\"result\":\"REJECTED\",\"remarks\":\"Blurry\"}]";
        mockMvc.perform(post("/api/business/applications/{id}/documents/verify", appId)
                .with(authentication(docAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"DOCUMENTS","version":%d,"result":"APPROVED","checks":%s}
                    """.formatted(v, checksWithRejected)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("DOCUMENT_CHECK_NOT_OK"));

        // I4: another customer's customer_file & removed application_file -> DOCUMENT_CHECK_FILE_INVALID
        mockMvc.perform(post("/api/business/applications/{id}/documents/verify", appId)
                .with(authentication(docAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"DOCUMENTS","version":%d,"result":"APPROVED",
                     "checks":[{"fileSource":"CUSTOMER_FILE","fileId":%d,"result":"OK"}]}
                    """.formatted(v, otherCustFileId)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("DOCUMENT_CHECK_FILE_INVALID"));

        mockMvc.perform(post("/api/business/applications/{id}/documents/verify", appId)
                .with(authentication(docAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"DOCUMENTS","version":%d,"result":"APPROVED",
                     "checks":[{"fileSource":"APPLICATION_FILE","fileId":%d,"result":"OK"}]}
                    """.formatted(v, removedAppFileId)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("DOCUMENT_CHECK_FILE_INVALID"));
        // I3b, I3c, I4: every refusal above wrote nothing
        assertThat(count("sn_business.document_verification", appId)).isZero();
        assertThat(versionOf(appId)).isEqualTo(v);

        // I17: generic send-back at DOCUMENTS -> 400 USE_STAGE_ENDPOINT (reject at DOCUMENTS is T-34 I17)
        mockMvc.perform(post("/api/pipeline/applications/{id}/send-back", appId)
                .with(authentication(docAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedStage\":\"DOCUMENTS\",\"toStage\":\"APPLY\",\"reason\":\"Generic sb\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("USE_STAGE_ENDPOINT"));

        // I9: verifier without customer.view opens customer KYC file via T-34 link -> 200 + FILE_VIEW audit
        mockMvc.perform(get("/api/business/applications/{id}/files/{fileId}/link", appId, custFileIds.get(0))
                .param("source", "CUSTOMER_FILE")
                .with(authentication(docAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.url").isNotEmpty());
        Integer fileViewAudits = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.audit_log WHERE table_name = 'customer_file' AND row_id = ? "
                + "AND action = 'FILE_VIEW' AND user_id = ?",
            Integer.class, custFileIds.get(0), verifier.getId());
        assertThat(fileViewAudits).isEqualTo(1);

        // I2: APPROVED with all mandatory items OK -> TELE_VERIFICATION / PENDING
        String allOkChecks = buildChecksJson(custFileIds, List.of(g1FileId, g2FileId), "OK");
        mockMvc.perform(post("/api/business/applications/{id}/documents/verify", appId)
                .with(authentication(docAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"DOCUMENTS","version":%d,"result":"APPROVED","remarks":"All verified","checks":%s}
                    """.formatted(v, allOkChecks)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currentStage").value("TELE_VERIFICATION"))
            .andExpect(jsonPath("$.stageStatus").value("PENDING"));

        assertThat(count("sn_business.document_verification", appId)).isEqualTo(1);
        Integer checksSaved = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_business.document_check dc "
                + "JOIN sn_business.document_verification dv ON dv.id = dc.verification_id "
                + "WHERE dv.application_id = ?",
            Integer.class, appId);
        assertThat(checksSaved).isEqualTo(8);
        Integer completeEvents = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.stage_event WHERE loan_type = 'BUSINESS' AND application_id = ? "
                + "AND from_stage = 'DOCUMENTS' AND kind = 'COMPLETE'",
            Integer.class, appId);
        assertThat(completeEvents).isEqualTo(1);

        // I20 (document side): summary carries the checklist, the round with its checks, and no Aadhaar / PAN
        mockMvc.perform(get("/api/business/applications/{id}/verification", appId)
                .with(authentication(docAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currentStage").value("TELE_VERIFICATION"))
            .andExpect(jsonPath("$.maxTeleAttempts").value(3))
            .andExpect(jsonPath("$.checklist.length()").value(8))
            .andExpect(jsonPath("$.checklist[?(@.satisfied == false)]").isEmpty())
            .andExpect(jsonPath("$.checklist[?(@.appliesTo == 'GUARANTOR')]", hasSize(2)))
            .andExpect(jsonPath("$.documentRounds.length()").value(1))
            .andExpect(jsonPath("$.documentRounds[0].roundNo").value(1))
            .andExpect(jsonPath("$.documentRounds[0].result").value("APPROVED"))
            .andExpect(jsonPath("$.documentRounds[0].verifiedBy").value(verifier.getId()))
            .andExpect(jsonPath("$.documentRounds[0].checks.length()").value(8))
            .andExpect(jsonPath("$.teleSubjects.length()").value(3))
            .andExpect(jsonPath("$.teleSubjects[0].currentPhone").value("9876543210"))
            .andExpect(jsonPath("$.teleSubjects[0].status").value("NONE"))
            .andExpect(jsonPath("$..aadhaarNumber").doesNotExist())
            .andExpect(jsonPath("$..panNumber").doesNotExist());
    }

    @Test // I5, I6, I7, I8
    void documentVerifyCorrectionRejectStaleVersionAndBlacklist() throws Exception {
        Customer cust = createCustomer(branch1.getId(), "910000000010", "9876543220", CustomerStatus.ACTIVE);
        List<Long> custFileIds = insertApplicantMandatoryFiles(cust.getId());
        long appId = createApplication(cust.getId(), List.of(
            guarantorJson("G One", "9876500010", "222233334444")));
        long g1Id = appJdbc.queryForObject(
            "SELECT id FROM sn_business.guarantor WHERE application_id = ? AND active = 1", Long.class, appId);
        long g1FileId = insertAppFile(appId, g1Id, "AADHAAR", true);

        Authentication auth = auth(verifier.getId(), Set.of(branch1.getId()), Map.of(
            PipelinePermissions.PIPELINE_APPLY_ACT, DataScope.BRANCH,
            PipelinePermissions.PIPELINE_DOCUMENTS_ACT, DataScope.BRANCH,
            PipelinePermissions.PIPELINE_APPLICATION_VIEW, DataScope.BRANCH));
        long v1 = versionOf(appId);

        // I5: remarks 4 chars, 501 chars -> 400 VALIDATION_FAILED; 20 chars -> 200 APPLY / SENT_BACK
        mockMvc.perform(post("/api/business/applications/{id}/documents/verify", appId)
                .with(authentication(auth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"DOCUMENTS","version":%d,"result":"CORRECTION","remarks":"abcd","checks":[]}
                    """.formatted(v1)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        String tooLong = "x".repeat(501);
        mockMvc.perform(post("/api/business/applications/{id}/documents/verify", appId)
                .with(authentication(auth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"DOCUMENTS","version":%d,"result":"CORRECTION","remarks":"%s","checks":[]}
                    """.formatted(v1, tooLong)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(post("/api/business/applications/{id}/documents/verify", appId)
                .with(authentication(auth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"DOCUMENTS","version":%d,"result":"CORRECTION","remarks":"Need clearer PAN scan","checks":[]}
                    """.formatted(v1)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currentStage").value("APPLY"))
            .andExpect(jsonPath("$.stageStatus").value("SENT_BACK"));
        // I5: the CORRECTION round is saved (round 1, no checks, remarks kept)
        assertThat(count("sn_business.document_verification", appId)).isEqualTo(1);
        assertThat(appJdbc.queryForObject(
            "SELECT result FROM sn_business.document_verification WHERE application_id = ? AND round_no = 1",
            String.class, appId)).isEqualTo("CORRECTION");

        // Resubmit via PUT (T-34) -> back to DOCUMENTS with new version
        long sentBackV = versionOf(appId);
        mockMvc.perform(put("/api/business/applications/{id}", appId)
                .with(authentication(auth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":%d,"productId":%d,"requestedAmount":50000,"tenureMonths":12,
                     "interestRate":null,"rateBasis":null,"monthlyIncome":25000,"yearsInBusiness":4,"termsAccepted":true,
                     "guarantors":[%s]}
                    """.formatted(sentBackV, blStdId, guarantorJson("G One", "9876500010", "222233334444"))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currentStage").value("DOCUMENTS"));

        // I7: stale version v1 -> 409 CONFLICT
        mockMvc.perform(post("/api/business/applications/{id}/documents/verify", appId)
                .with(authentication(auth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"DOCUMENTS","version":%d,"result":"CORRECTION","remarks":"Stale screen","checks":[]}
                    """.formatted(v1)))
            .andExpect(status().isConflict());

        // I8: blacklisted customer -> APPROVED 400 CUSTOMER_NOT_ACTIVE; blacklisted guarantor -> 400 GUARANTOR_BLACKLISTED; CORRECTION -> 200
        long docV = versionOf(appId);
        String allOk = buildChecksJson(custFileIds, List.of(g1FileId), "OK");
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        migrateJdbc.update(
            "UPDATE sn_business.customer SET status = 'BLACKLISTED', status_reason = 'Fraud' WHERE id = ?",
            cust.getId());
        mockMvc.perform(post("/api/business/applications/{id}/documents/verify", appId)
                .with(authentication(auth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"DOCUMENTS","version":%d,"result":"APPROVED","checks":%s}
                    """.formatted(docV, allOk)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("CUSTOMER_NOT_ACTIVE"));

        migrateJdbc.update(
            "UPDATE sn_business.customer SET status = 'ACTIVE', status_reason = NULL WHERE id = ?",
            cust.getId());
        createCustomer(branch1.getId(), "222233334444", "9876500099", CustomerStatus.BLACKLISTED);
        mockMvc.perform(post("/api/business/applications/{id}/documents/verify", appId)
                .with(authentication(auth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"DOCUMENTS","version":%d,"result":"APPROVED","checks":%s}
                    """.formatted(docV, allOk)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("GUARANTOR_BLACKLISTED"));

        // CORRECTION still allowed when blacklisted
        mockMvc.perform(post("/api/business/applications/{id}/documents/verify", appId)
                .with(authentication(auth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"DOCUMENTS","version":%d,"result":"CORRECTION","remarks":"Replace guarantor","checks":[]}
                    """.formatted(docV)))
            .andExpect(status().isOk());

        // Resubmit and I6: REJECTED -> FAILED / REJECTED; next verify -> 400 APPLICATION_CLOSED
        long sbV = versionOf(appId);
        mockMvc.perform(put("/api/business/applications/{id}", appId)
                .with(authentication(auth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":%d,"productId":%d,"requestedAmount":50000,"tenureMonths":12,
                     "interestRate":null,"rateBasis":null,"monthlyIncome":25000,"yearsInBusiness":4,"termsAccepted":true,
                     "guarantors":[%s]}
                    """.formatted(sbV, blStdId, guarantorJson("G Clean", "9876500011", "333344445555"))))
            .andExpect(status().isOk());

        long rejV = versionOf(appId);
        mockMvc.perform(post("/api/business/applications/{id}/documents/verify", appId)
                .with(authentication(auth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"DOCUMENTS","version":%d,"result":"REJECTED","remarks":"Forged document","checks":[]}
                    """.formatted(rejV)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.stageStatus").value("FAILED"))
            .andExpect(jsonPath("$.status").value("REJECTED"));

        mockMvc.perform(post("/api/business/applications/{id}/documents/verify", appId)
                .with(authentication(auth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"DOCUMENTS","version":%d,"result":"CORRECTION","remarks":"Retry after reject","checks":[]}
                    """.formatted(versionOf(appId))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("APPLICATION_CLOSED"));
    }

    @Test // I10, I11, I12, I13, I14, I15, I16, I17, I19, I20, I21
    void teleVerificationAttemptsPhoneChangeGuarantorReplaceStageCommandsAndSummary() throws Exception {
        Customer cust = createCustomer(branch1.getId(), "910000000020", "9876543230", CustomerStatus.ACTIVE);
        long appId = createApplication(cust.getId(), List.of(
            guarantorJson("G One", "9876500020", "999988887779")));
        moveAppToStage(appId, "TELE_VERIFICATION", "PENDING");

        Authentication teleAuth = auth(verifier.getId(), Set.of(branch1.getId()), Map.of(
            PipelinePermissions.PIPELINE_APPLY_ACT, DataScope.BRANCH,
            PipelinePermissions.PIPELINE_DOCUMENTS_ACT, DataScope.BRANCH,
            PipelinePermissions.PIPELINE_TELE_VERIFICATION_ACT, DataScope.BRANCH,
            PipelinePermissions.PIPELINE_FEE_ACT, DataScope.BRANCH,
            PipelinePermissions.PIPELINE_APPLICATION_VIEW, DataScope.BRANCH));
        Authentication noPermAuth = auth(verifier.getId(), Set.of(branch1.getId()), Map.of(
            PipelinePermissions.PIPELINE_APPLY_ACT, DataScope.BRANCH));
        Authentication outOfScopeAuth = auth(verifier.getId(), Set.of(branch2.getId()), Map.of(
            PipelinePermissions.PIPELINE_APPLICATION_VIEW, DataScope.BRANCH));

        // I21: 401 without token & 403 without permission
        mockMvc.perform(get("/api/business/applications/{id}/verification", appId))
            .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/business/applications/{id}/verification", appId)
                .with(authentication(noPermAuth)))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/business/applications/{id}/documents/verify", appId)
                .with(authentication(noPermAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/business/applications/{id}/tele-verification", appId)
                .with(authentication(noPermAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isForbidden());

        // I17: generic reject / send-back at TELE_VERIFICATION -> 400 USE_STAGE_ENDPOINT; unauthorized -> 403
        mockMvc.perform(post("/api/pipeline/applications/{id}/reject", appId)
                .with(authentication(noPermAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedStage\":\"TELE_VERIFICATION\",\"reason\":\"No perm\"}"))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/pipeline/applications/{id}/reject", appId)
                .with(authentication(teleAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedStage\":\"TELE_VERIFICATION\",\"reason\":\"Generic reject\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("USE_STAGE_ENDPOINT"));
        mockMvc.perform(post("/api/pipeline/applications/{id}/send-back", appId)
                .with(authentication(teleAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedStage\":\"TELE_VERIFICATION\",\"toStage\":\"DOCUMENTS\",\"reason\":\"Generic sb\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("USE_STAGE_ENDPOINT"));

        // I10: 3x UNREACHABLE, 4th UNREACHABLE -> TELE_MAX_ATTEMPTS_REACHED
        for (int i = 1; i <= 3; i++) {
            mockMvc.perform(post("/api/business/applications/{id}/tele-verification", appId)
                    .with(authentication(teleAuth))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                        {"expectedStage":"TELE_VERIFICATION","version":%d,"action":"LOG_ATTEMPT",
                         "attempts":[{"person":"APPLICANT","result":"UNREACHABLE","nextCallOn":"%s","remarks":"Call %d"}]}
                        """.formatted(versionOf(appId), TODAY.plusDays(1), i)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currentStage").value("TELE_VERIFICATION"));
        }
        mockMvc.perform(post("/api/business/applications/{id}/tele-verification", appId)
                .with(authentication(teleAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"TELE_VERIFICATION","version":%d,"action":"LOG_ATTEMPT",
                     "attempts":[{"person":"APPLICANT","result":"UNREACHABLE","nextCallOn":"%s"}]}
                    """.formatted(versionOf(appId), TODAY.plusDays(1))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("TELE_MAX_ATTEMPTS_REACHED"));
        assertThat(count("sn_business.tele_verification", appId)).isEqualTo(3);

        // I10 / rules 6-7: rows attempt_no 1..3, guarantor_id NULL, phone / caller / date set by the server
        List<Map<String, Object>> applicantRows = appJdbc.queryForList(
            "SELECT attempt_no, guarantor_id, phone_called, called_by, call_date, result, next_call_on "
                + "FROM sn_business.tele_verification WHERE application_id = ? ORDER BY attempt_no",
            appId);
        assertThat(applicantRows).hasSize(3);
        for (int i = 0; i < 3; i++) {
            Map<String, Object> row = applicantRows.get(i);
            assertThat(((Number) row.get("attempt_no")).intValue()).isEqualTo(i + 1);
            assertThat(row.get("guarantor_id")).isNull();
            assertThat(row.get("phone_called")).isEqualTo("9876543230");
            assertThat(((Number) row.get("called_by")).longValue()).isEqualTo(verifier.getId());
            assertThat(String.valueOf(row.get("call_date"))).isEqualTo(TODAY.toString());
            assertThat(row.get("result")).isEqualTo("UNREACHABLE");
            assertThat(String.valueOf(row.get("next_call_on"))).isEqualTo(TODAY.plusDays(1).toString());
        }
        // Rule 10: each LOG_ATTEMPT writes an audit_log UPDATE on loan_application carrying the attempt ids
        Integer logAttemptAudits = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.audit_log WHERE schema_name = 'sn_business' "
                + "AND table_name = 'loan_application' AND row_id = ? AND action = 'UPDATE' "
                + "AND JSON_LENGTH(after_json, '$.teleAttemptIds') = 1 AND user_id = ?",
            Integer.class, appId, verifier.getId());
        assertThat(logAttemptAudits).isEqualTo(3);

        // I20: GET .../verification summary + out-of-scope 403
        mockMvc.perform(get("/api/business/applications/{id}/verification", appId)
                .with(authentication(outOfScopeAuth)))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/business/applications/{id}/verification", appId)
                .with(authentication(teleAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.teleAttempts.length()").value(3))
            .andExpect(jsonPath("$.teleAttempts[0].phoneCalled").value("9876543230"))
            .andExpect(jsonPath("$.teleSubjects.length()").value(2))
            .andExpect(jsonPath("$.teleSubjects[0].person").value("APPLICANT"))
            .andExpect(jsonPath("$.teleSubjects[0].currentPhone").value("9876543230"))
            .andExpect(jsonPath("$.teleSubjects[0].status").value("UNREACHABLE"))
            .andExpect(jsonPath("$.teleSubjects[0].failedCount").value(3))
            .andExpect(jsonPath("$.teleSubjects[0].attemptsLeft").value(0))
            .andExpect(jsonPath("$.teleSubjects[1].person").value("GUARANTOR_1"))
            .andExpect(jsonPath("$.teleSubjects[1].currentPhone").value("9876500020"))
            .andExpect(jsonPath("$.teleSubjects[1].status").value("NONE"))
            .andExpect(jsonPath("$.teleSubjects[1].attemptsLeft").value(3))
            .andExpect(jsonPath("$..aadhaarNumber").doesNotExist());

        // I19: PUT setting = 0 -> 400 INVALID_SETTING; = 5 -> 4th & 5th failed calls accepted, 6th refused
        Authentication settingsAuth = auth(verifier.getId(), Set.of(branch1.getId()), Map.of(
            SettingsPermissions.SETTINGS_APP_EDIT, DataScope.ALL));
        long settingVersion = appJdbc.queryForObject(
            "SELECT version FROM sn_core.app_setting WHERE setting_key = 'pipeline.tele_max_attempts'", Long.class);
        mockMvc.perform(put("/api/settings/app/pipeline.tele_max_attempts")
                .with(authentication(settingsAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"value\":\"0\",\"version\":" + settingVersion + "}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].code").value("INVALID_SETTING"));

        mockMvc.perform(put("/api/settings/app/pipeline.tele_max_attempts")
                .with(authentication(settingsAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"value\":\"5\",\"version\":" + settingVersion + "}"))
            .andExpect(status().isOk());

        for (int i = 4; i <= 5; i++) {
            mockMvc.perform(post("/api/business/applications/{id}/tele-verification", appId)
                    .with(authentication(teleAuth))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                        {"expectedStage":"TELE_VERIFICATION","version":%d,"action":"LOG_ATTEMPT",
                         "attempts":[{"person":"APPLICANT","result":"CALL_BACK","nextCallOn":"%s"}]}
                        """.formatted(versionOf(appId), TODAY.plusDays(1))))
                .andExpect(status().isOk());
        }
        mockMvc.perform(post("/api/business/applications/{id}/tele-verification", appId)
                .with(authentication(teleAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"TELE_VERIFICATION","version":%d,"action":"LOG_ATTEMPT",
                     "attempts":[{"person":"APPLICANT","result":"UNREACHABLE","nextCallOn":"%s"}]}
                    """.formatted(versionOf(appId), TODAY.plusDays(1))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("TELE_MAX_ATTEMPTS_REACHED"));

        // Reset setting back to 3; COMPLETE with applicant + guarantor VERIFIED -> FEE / PENDING (attempt_no = 6 for applicant)
        long updatedSettingVersion = appJdbc.queryForObject(
            "SELECT version FROM sn_core.app_setting WHERE setting_key = 'pipeline.tele_max_attempts'", Long.class);
        mockMvc.perform(put("/api/settings/app/pipeline.tele_max_attempts")
                .with(authentication(settingsAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"value\":\"3\",\"version\":" + updatedSettingVersion + "}"))
            .andExpect(status().isOk());

        mockMvc.perform(post("/api/business/applications/{id}/tele-verification", appId)
                .with(authentication(teleAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"TELE_VERIFICATION","version":%d,"action":"COMPLETE",
                     "attempts":[{"person":"APPLICANT","result":"VERIFIED"},{"person":"GUARANTOR_1","result":"VERIFIED"}]}
                    """.formatted(versionOf(appId))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currentStage").value("FEE"))
            .andExpect(jsonPath("$.stageStatus").value("PENDING"));
        // I10: the COMPLETE call wrote the applicant's row as attempt 6 (3 UNREACHABLE + 2 CALL_BACK before it)
        // and the guarantor's row as attempt 1 with the active guarantor's id and current phone
        long g1Id = appJdbc.queryForObject(
            "SELECT id FROM sn_business.guarantor WHERE application_id = ? AND active = 1", Long.class, appId);
        Map<String, Object> applicantLast = appJdbc.queryForMap(
            "SELECT attempt_no, result FROM sn_business.tele_verification WHERE application_id = ? "
                + "AND person = 'APPLICANT' ORDER BY attempt_no DESC LIMIT 1", appId);
        assertThat(((Number) applicantLast.get("attempt_no")).intValue()).isEqualTo(6);
        assertThat(applicantLast.get("result")).isEqualTo("VERIFIED");
        Map<String, Object> g1Row = appJdbc.queryForMap(
            "SELECT attempt_no, guarantor_id, phone_called, result FROM sn_business.tele_verification "
                + "WHERE application_id = ? AND person = 'GUARANTOR_1'", appId);
        assertThat(((Number) g1Row.get("attempt_no")).intValue()).isEqualTo(1);
        assertThat(((Number) g1Row.get("guarantor_id")).longValue()).isEqualTo(g1Id);
        assertThat(g1Row.get("phone_called")).isEqualTo("9876500020");
        assertThat(g1Row.get("result")).isEqualTo("VERIFIED");
        int rowsAfterComplete = count("sn_business.tele_verification", appId);
        assertThat(rowsAfterComplete).isEqualTo(7);

        // I14: REJECT all verified -> 400 TELE_CANNOT_REJECT_ALL_VERIFIED (move back to TELE_VERIFICATION first)
        // I13: generic send-back FEE -> TELE_VERIFICATION (allowed: current stage is FEE)
        mockMvc.perform(post("/api/pipeline/applications/{id}/send-back", appId)
                .with(authentication(teleAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"expectedStage\":\"FEE\",\"toStage\":\"TELE_VERIFICATION\",\"reason\":\"Re-verify call\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currentStage").value("TELE_VERIFICATION"))
            .andExpect(jsonPath("$.stageStatus").value("SENT_BACK"));

        // LOG_ATTEMPT while SENT_BACK keeps SENT_BACK
        mockMvc.perform(post("/api/business/applications/{id}/tele-verification", appId)
                .with(authentication(teleAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"TELE_VERIFICATION","version":%d,"action":"LOG_ATTEMPT",
                     "attempts":[{"person":"APPLICANT","result":"VERIFIED","remarks":"Re-checked"}]}
                    """.formatted(versionOf(appId))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currentStage").value("TELE_VERIFICATION"))
            .andExpect(jsonPath("$.stageStatus").value("SENT_BACK"));
        // I13: the row was saved while SENT_BACK (attempt 7 for the applicant)
        assertThat(count("sn_business.tele_verification", appId)).isEqualTo(rowsAfterComplete + 1);
        assertThat(appJdbc.queryForObject(
            "SELECT MAX(attempt_no) FROM sn_business.tele_verification WHERE application_id = ? AND person = 'APPLICANT'",
            Integer.class, appId)).isEqualTo(7);

        mockMvc.perform(post("/api/business/applications/{id}/tele-verification", appId)
                .with(authentication(teleAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"TELE_VERIFICATION","version":%d,"action":"REJECT","remarks":"Trying reject"}
                    """.formatted(versionOf(appId))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("TELE_CANNOT_REJECT_ALL_VERIFIED"));

        // I15: SEND_BACK to FEE -> 400 STAGE_NOT_EARLIER; to DOCUMENTS -> DOCUMENTS / SENT_BACK
        mockMvc.perform(post("/api/business/applications/{id}/tele-verification", appId)
                .with(authentication(teleAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"TELE_VERIFICATION","version":%d,"action":"SEND_BACK",
                     "toStage":"FEE","remarks":"Wrong direction","attempts":[]}
                    """.formatted(versionOf(appId))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("STAGE_NOT_EARLIER"));

        // I15: SEND_BACK to DOCUMENTS -> DOCUMENTS / SENT_BACK; then return to TELE_VERIFICATION for the APPLY case
        mockMvc.perform(post("/api/business/applications/{id}/tele-verification", appId)
                .with(authentication(teleAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"TELE_VERIFICATION","version":%d,"action":"SEND_BACK",
                     "toStage":"DOCUMENTS","remarks":"Re-check the PAN scan","attempts":[]}
                    """.formatted(versionOf(appId))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currentStage").value("DOCUMENTS"))
            .andExpect(jsonPath("$.stageStatus").value("SENT_BACK"));
        moveAppToStage(appId, "TELE_VERIFICATION", "PENDING");

        long staleTeleV = versionOf(appId);
        mockMvc.perform(post("/api/business/applications/{id}/tele-verification", appId)
                .with(authentication(teleAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"TELE_VERIFICATION","version":%d,"action":"SEND_BACK",
                     "toStage":"APPLY","remarks":"Replace guarantor","attempts":[]}
                    """.formatted(staleTeleV)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currentStage").value("APPLY"))
            .andExpect(jsonPath("$.stageStatus").value("SENT_BACK"));

        // I12: replace guarantor via PUT, return to TELE_VERIFICATION, new guarantor starts at attempt_no = 1
        mockMvc.perform(put("/api/business/applications/{id}", appId)
                .with(authentication(teleAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version":%d,"productId":%d,"requestedAmount":50000,"tenureMonths":12,
                     "interestRate":null,"rateBasis":null,"monthlyIncome":25000,"yearsInBusiness":4,"termsAccepted":true,
                     "guarantors":[%s]}
                    """.formatted(versionOf(appId), blStdId, guarantorJson("G Replaced", "9876500099", "666677778888"))))
            .andExpect(status().isOk());
        moveAppToStage(appId, "TELE_VERIFICATION", "PENDING");

        // I16: stale version on tele-verification -> 409 CONFLICT
        mockMvc.perform(post("/api/business/applications/{id}/tele-verification", appId)
                .with(authentication(teleAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"TELE_VERIFICATION","version":%d,"action":"LOG_ATTEMPT",
                     "attempts":[{"person":"GUARANTOR_1","result":"VERIFIED"}]}
                    """.formatted(staleTeleV)))
            .andExpect(status().isConflict());

        // New guarantor starts at attempt_no = 1
        mockMvc.perform(post("/api/business/applications/{id}/tele-verification", appId)
                .with(authentication(teleAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"TELE_VERIFICATION","version":%d,"action":"LOG_ATTEMPT",
                     "attempts":[{"person":"GUARANTOR_1","result":"VERIFIED"}]}
                    """.formatted(versionOf(appId))))
            .andExpect(status().isOk());
        Integer newGAttempt = appJdbc.queryForObject(
            "SELECT MAX(attempt_no) FROM sn_business.tele_verification tv "
                + "JOIN sn_business.guarantor g ON g.id = tv.guarantor_id "
                + "WHERE tv.application_id = ? AND g.active = 1",
            Integer.class, appId);
        assertThat(newGAttempt).isEqualTo(1);
        // I12: the replaced guarantor's rows remain in the history under the old guarantor_id
        Integer oldGRows = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_business.tele_verification WHERE application_id = ? AND guarantor_id = ?",
            Integer.class, appId, g1Id);
        assertThat(oldGRows).isEqualTo(1);

        // I14: 3-char remarks -> 400 VALIDATION_FAILED; REJECT with REFUSED -> FAILED / REJECTED
        mockMvc.perform(post("/api/business/applications/{id}/tele-verification", appId)
                .with(authentication(teleAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"TELE_VERIFICATION","version":%d,"action":"REJECT","remarks":"bad",
                     "attempts":[{"person":"APPLICANT","result":"REFUSED"}]}
                    """.formatted(versionOf(appId))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        mockMvc.perform(post("/api/business/applications/{id}/tele-verification", appId)
                .with(authentication(teleAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"TELE_VERIFICATION","version":%d,"action":"REJECT","remarks":"Applicant refused call",
                     "attempts":[{"person":"APPLICANT","result":"REFUSED"}]}
                    """.formatted(versionOf(appId))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.stageStatus").value("FAILED"))
            .andExpect(jsonPath("$.status").value("REJECTED"));
    }

    @Test // I11
    void phoneChangeRestartsFailedCountWhileContinuingAttemptNo() throws Exception {
        Customer cust = createCustomer(branch1.getId(), "910000000030", "9876543240", CustomerStatus.ACTIVE);
        long appId = createApplication(cust.getId(), List.of(
            guarantorJson("G One", "9876500030", "920000000030")));
        moveAppToStage(appId, "TELE_VERIFICATION", "PENDING");

        Authentication teleAuth = auth(verifier.getId(), Set.of(branch1.getId()), Map.of(
            PipelinePermissions.PIPELINE_TELE_VERIFICATION_ACT, DataScope.BRANCH,
            PipelinePermissions.PIPELINE_APPLICATION_VIEW, DataScope.BRANCH));

        for (int i = 1; i <= 2; i++) {
            mockMvc.perform(post("/api/business/applications/{id}/tele-verification", appId)
                    .with(authentication(teleAuth))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                        {"expectedStage":"TELE_VERIFICATION","version":%d,"action":"LOG_ATTEMPT",
                         "attempts":[{"person":"APPLICANT","result":"UNREACHABLE","nextCallOn":"%s"}]}
                        """.formatted(versionOf(appId), TODAY.plusDays(1))))
                .andExpect(status().isOk());
        }

        // Phone changed on customer -> 3 more UNREACHABLE accepted (attempt_no 3, 4, 5), 4th refused
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        migrateJdbc.update("UPDATE sn_business.customer SET phone = '9999911111' WHERE id = ?", cust.getId());

        for (int i = 3; i <= 5; i++) {
            mockMvc.perform(post("/api/business/applications/{id}/tele-verification", appId)
                    .with(authentication(teleAuth))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                        {"expectedStage":"TELE_VERIFICATION","version":%d,"action":"LOG_ATTEMPT",
                         "attempts":[{"person":"APPLICANT","result":"UNREACHABLE","nextCallOn":"%s"}]}
                        """.formatted(versionOf(appId), TODAY.plusDays(1))))
                .andExpect(status().isOk());
        }

        mockMvc.perform(post("/api/business/applications/{id}/tele-verification", appId)
                .with(authentication(teleAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"TELE_VERIFICATION","version":%d,"action":"LOG_ATTEMPT",
                     "attempts":[{"person":"APPLICANT","result":"UNREACHABLE","nextCallOn":"%s"}]}
                    """.formatted(versionOf(appId), TODAY.plusDays(1))))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("TELE_MAX_ATTEMPTS_REACHED"));

        List<Integer> attemptNos = appJdbc.queryForList(
            "SELECT attempt_no FROM sn_business.tele_verification WHERE application_id = ? AND person = 'APPLICANT' ORDER BY attempt_no",
            Integer.class, appId);
        assertThat(attemptNos).containsExactly(1, 2, 3, 4, 5);
    }

    private long createApplication(Long customerId, List<String> guarantors) throws Exception {
        Authentication applyAuth = auth(verifier.getId(), Set.of(branch1.getId()), Map.of(
            PipelinePermissions.PIPELINE_APPLY_ACT, DataScope.BRANCH,
            PipelinePermissions.PIPELINE_APPLICATION_VIEW, DataScope.BRANCH));
        String payload = """
            {"customerId":%d,"branchId":%d,"productId":%d,"requestedAmount":50000,"tenureMonths":12,
             "interestRate":null,"rateBasis":null,"monthlyIncome":25000,"yearsInBusiness":4,"termsAccepted":true,
             "guarantors":[%s]}
            """.formatted(customerId, branch1.getId(), blStdId, String.join(",", guarantors));
        String body = mockMvc.perform(post("/api/business/applications")
                .with(authentication(applyAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content(payload))
            .andExpect(status().isCreated())
            .andReturn().getResponse().getContentAsString();
        JsonNode json = objectMapper.readTree(body);
        return json.get("id").asLong();
    }

    private List<Long> insertApplicantMandatoryFiles(Long customerId) {
        return APPLICANT_MANDATORY_TYPES.stream()
            .map(type -> insertCustomerFile(customerId, type))
            .toList();
    }

    private long insertCustomerFile(Long customerId, String fileType) {
        String key = "customer_kyc/2026/12/" + java.util.UUID.randomUUID() + ".pdf";
        Timestamp now = Timestamp.from(Instant.parse("2026-12-23T06:00:00Z"));
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        migrateJdbc.update(
            "INSERT INTO sn_business.customer_file (customer_id, file_type, storage_key, file_name, content_type, "
                + "size_bytes, original_size_bytes, sha256, uploaded_at, active, created_at, created_by) "
                + "VALUES (?, ?, ?, 'doc.pdf', 'application/pdf', 100, 100, ?, ?, 1, ?, 1)",
            customerId, fileType, key, "a".repeat(64), now, now);
        return migrateJdbc.queryForObject(
            "SELECT id FROM sn_business.customer_file WHERE storage_key = ?", Long.class, key);
    }

    private long insertAppFile(Long appId, Long guarantorId, String fileType, boolean active) {
        long n = SEQ.getAndIncrement();
        Timestamp now = Timestamp.from(Instant.parse("2026-12-23T06:00:00Z"));
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        migrateJdbc.update(
            "INSERT INTO sn_business.application_file (application_id, guarantor_id, applies_to, file_type, storage_key, "
                + "file_name, content_type, size_bytes, original_size_bytes, sha256, uploaded_at, active, "
                + "removed_at, removed_by, remove_reason, created_at, created_by) "
                + "VALUES (?, ?, 'GUARANTOR', ?, ?, 'g.pdf', 'application/pdf', 100, 100, ?, ?, ?, ?, ?, ?, ?, 1)",
            appId, guarantorId, fileType, "app/key/" + n + ".pdf", "b".repeat(64), now, active ? 1 : 0,
            active ? null : now, active ? null : 1L, active ? null : "Removed in test", now);
        return migrateJdbc.queryForObject(
            "SELECT id FROM sn_business.application_file WHERE storage_key = ?", Long.class, "app/key/" + n + ".pdf");
    }

    private static String buildChecksJson(List<Long> custFileIds, List<Long> appFileIds, String result) {
        StringBuilder sb = new StringBuilder("[");
        boolean first = true;
        for (Long id : custFileIds) {
            if (!first) sb.append(",");
            first = false;
            sb.append("{\"fileSource\":\"CUSTOMER_FILE\",\"fileId\":").append(id)
                .append(",\"result\":\"").append(result).append("\"}");
        }
        for (Long id : appFileIds) {
            if (!first) sb.append(",");
            first = false;
            sb.append("{\"fileSource\":\"APPLICATION_FILE\",\"fileId\":").append(id)
                .append(",\"result\":\"").append(result).append("\"}");
        }
        sb.append("]");
        return sb.toString();
    }

    private void moveAppToStage(Long appId, String stage, String stageStatus) {
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        migrateJdbc.update(
            "UPDATE sn_business.loan_application SET current_stage = ?, stage_status = ?, status = 'IN_PROGRESS', "
                + "version = version + 1 WHERE id = ?",
            stage, stageStatus, appId);
    }

    private long versionOf(Long appId) {
        return applicationRepository.findById(appId).orElseThrow().getVersion();
    }

    private int count(String table, Long appId) {
        Integer c = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM " + table + " WHERE application_id = ?", Integer.class, appId);
        return c == null ? 0 : c;
    }

    private static String guarantorJson(String name, String phone, String aadhaar) {
        return """
            {"name":"%s","phone":"%s","aadhaarNumber":"%s","relation":"SPOUSE"}
            """.formatted(name, phone, aadhaar).trim();
    }

    private Customer createCustomer(Long branchId, String aadhaar, String phone, CustomerStatus status) {
        Customer c = new Customer();
        c.setCustomerNumber("B01/26-27/" + String.format("%05d", SEQ.getAndIncrement()));
        c.setName("Customer " + aadhaar);
        c.setPhone(phone);
        c.setAadhaarNumber(aadhaar);
        c.setBranchId(branchId);
        c.setStatus(status);
        if (status != CustomerStatus.ACTIVE) {
            c.setStatusReason("Blacklisted in test");
        }
        c.setGender(Gender.MALE);
        c.setMaritalStatus(MaritalStatus.MARRIED);
        c.setDateOfBirth(LocalDate.of(1990, 1, 1));
        c.setAddress("123 Main Road");
        return customerRepository.saveAndFlush(c);
    }

    private Branch createBranch(long regionId, String code, String name) {
        Branch b = new Branch();
        b.setRegionId(regionId);
        b.setCode(code);
        b.setName(name);
        b.setLoanType(RoleLoanType.BUSINESS);
        b.setActive(true);
        return branchRepository.saveAndFlush(b);
    }

    private User createUser(String username, String first, String last) {
        UserLogin ul = new UserLogin();
        ul.setUsername(username);
        ul.setPasswordHash("!");
        ul.setActive(true);
        ul = userLoginRepository.saveAndFlush(ul);

        User u = new User();
        u.setLoginId(ul.getId());
        u.setFirstName(first);
        u.setLastName(last);
        u.setActive(true);
        return userRepository.saveAndFlush(u);
    }

    private static Authentication auth(Long userId, Set<Long> branchIds, Map<String, DataScope> scopes) {
        CurrentUser cu = new CurrentUser(
            userId, "user" + userId, "User " + userId, LoanType.BUSINESS, branchIds, scopes);
        List<SimpleGrantedAuthority> authorities = scopes.keySet().stream()
            .map(SimpleGrantedAuthority::new)
            .toList();
        return new UsernamePasswordAuthenticationToken(cu, null, authorities);
    }

    private void cleanAll() {
        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        jdbc.update("DELETE FROM sn_business.tele_verification");
        jdbc.update("DELETE FROM sn_business.document_check");
        jdbc.update("DELETE FROM sn_business.document_verification");
        jdbc.update("DELETE FROM sn_business.loan_account");
        jdbc.update("DELETE FROM sn_business.application_file");
        jdbc.update("DELETE FROM sn_business.guarantor");
        jdbc.update("DELETE FROM sn_business.guarantor_lock");
        jdbc.update("DELETE FROM sn_business.loan_application");
        jdbc.update("DELETE FROM sn_business.customer_file");
        jdbc.update("DELETE FROM sn_business.customer");
        jdbc.update("DELETE FROM sn_core.stage_event");
        jdbc.update("DELETE FROM sn_core.audit_log");
        jdbc.update("DELETE FROM sn_core.number_sequence");
        jdbc.update("DELETE FROM sn_core.user_branch");
        jdbc.update("DELETE FROM sn_core.user_role");
        jdbc.update("DELETE FROM sn_core.users WHERE id <> ?", SystemUser.ID);
        jdbc.update("DELETE FROM sn_core.user_login WHERE id <> ?", SystemUser.ID);
        jdbc.update("DELETE FROM sn_core.branch");
        jdbc.update("DELETE FROM sn_core.region");
        jdbc.update("DELETE FROM sn_core.state");
        jdbc.update("UPDATE sn_core.app_setting SET setting_value = '3' WHERE setting_key = 'pipeline.tele_max_attempts'");
    }
}
