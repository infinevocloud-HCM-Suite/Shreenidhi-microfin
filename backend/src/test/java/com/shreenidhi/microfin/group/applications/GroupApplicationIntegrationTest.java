package com.shreenidhi.microfin.group.applications;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.AccessAuthentications;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.SystemUser;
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
import com.shreenidhi.microfin.core.pipeline.PipelinePermissions;
import com.shreenidhi.microfin.group.centres.domain.Centre;
import com.shreenidhi.microfin.group.centres.domain.CentreAgent;
import com.shreenidhi.microfin.group.centres.domain.CentreAgentRepository;
import com.shreenidhi.microfin.group.centres.domain.CentreMember;
import com.shreenidhi.microfin.group.centres.domain.CentreMemberRepository;
import com.shreenidhi.microfin.group.centres.domain.CentreRepository;
import com.shreenidhi.microfin.group.centres.domain.CentreStatus;
import com.shreenidhi.microfin.group.centres.domain.MeetingDay;
import com.shreenidhi.microfin.group.members.domain.Member;
import com.shreenidhi.microfin.group.members.domain.MemberFile;
import com.shreenidhi.microfin.group.members.domain.MemberFileAppliesTo;
import com.shreenidhi.microfin.group.members.domain.MemberFileRepository;
import com.shreenidhi.microfin.group.members.domain.MemberRepository;
import com.shreenidhi.microfin.group.members.domain.MemberStatus;
import com.shreenidhi.microfin.group.members.domain.Nominee;
import com.shreenidhi.microfin.group.members.domain.NomineeRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Integration tests I1–I5 for T-43 group loan applications, documents, and tele-verification. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import({TestcontainersConfiguration.class, GroupApplicationIntegrationTest.FixedClockConfig.class})
class GroupApplicationIntegrationTest {

    @TestConfiguration
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock fixedTestClock() {
            return Clock.fixed(Instant.parse("2026-04-10T06:00:00Z"), ZoneOffset.UTC);
        }
    }

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JdbcTemplate appJdbc;
    @Autowired private MySQLContainer mysqlContainer;
    @Autowired private StateRepository stateRepository;
    @Autowired private RegionRepository regionRepository;
    @Autowired private BranchRepository branchRepository;
    @Autowired private UserLoginRepository userLoginRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private UserBranchRepository userBranchRepository;
    @Autowired private CentreRepository centreRepository;
    @Autowired private CentreAgentRepository centreAgentRepository;
    @Autowired private CentreMemberRepository centreMemberRepository;
    @Autowired private MemberRepository memberRepository;
    @Autowired private NomineeRepository nomineeRepository;
    @Autowired private MemberFileRepository memberFileRepository;

    private Branch branch;
    private Branch otherBranch;
    private User staff;
    private User agent;
    private Long productId;
    private Long centreId;
    private Long otherCentreId;
    private Long memberId;
    private Long otherMemberId;
    private Long memberAadhaarFileId;
    private Long nomineeAadhaarFileId;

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

        branch = new Branch();
        branch.setRegionId(region.getId());
        branch.setCode("G01");
        branch.setName("Group Branch");
        branch.setLoanType(RoleLoanType.GROUP);
        branch.setActive(true);
        branch = branchRepository.saveAndFlush(branch);

        otherBranch = new Branch();
        otherBranch.setRegionId(region.getId());
        otherBranch.setCode("G02");
        otherBranch.setName("Other Group Branch");
        otherBranch.setLoanType(RoleLoanType.GROUP);
        otherBranch.setActive(true);
        otherBranch = branchRepository.saveAndFlush(otherBranch);

        staff = createUser("9400000001", "GSTF01", "Group Staff", List.of(branch.getId()));
        agent = createUser("9400000002", "GAGT02", "Centre Agent", List.of(branch.getId()));

        productId = appJdbc.queryForObject(
            "SELECT id FROM sn_core.loan_product WHERE code = 'GL-STD'", Long.class);

        centreId = createCentre("G01/26-27/00001", "Shakti Centre", branch.getId());
        otherCentreId = createCentre("G02/26-27/00001", "Unheld Centre", otherBranch.getId());

        CentreAgent ca = new CentreAgent();
        ca.setCentreId(centreId);
        ca.setAgentUserId(agent.getId());
        ca.setStartDate(LocalDate.of(2026, 4, 1));
        centreAgentRepository.saveAndFlush(ca);

        memberId = createMemberWithNomineeAndCentre(
            "G01/26-27/M00001", "912345678901", "Kavitha", "9876543210", branch.getId(), centreId);
        Nominee n1 = nomineeRepository.findByMemberId(memberId).orElseThrow();
        memberAadhaarFileId = insertMemberFile(memberId, null, MemberFileAppliesTo.MEMBER, "AADHAAR", "m-aadhaar.pdf");
        nomineeAadhaarFileId = insertMemberFile(memberId, n1.getId(), MemberFileAppliesTo.NOMINEE, "AADHAAR", "n-aadhaar.pdf");

        otherMemberId = createMemberWithNomineeAndCentre(
            "G02/26-27/M00001", "912345678902", "Suma", "9876543211", otherBranch.getId(), otherCentreId);
        Nominee n2 = nomineeRepository.findByMemberId(otherMemberId).orElseThrow();
        insertMemberFile(otherMemberId, null, MemberFileAppliesTo.MEMBER, "AADHAAR", "m2-aadhaar.pdf");
        insertMemberFile(otherMemberId, n2.getId(), MemberFileAppliesTo.NOMINEE, "AADHAAR", "n2-aadhaar.pdf");
    }

    @AfterEach
    void tearDown() {
        JobActor.clear();
        cleanAll();
    }

    @Test // I1 + 404 cases
    void v38WidensMenuAndAllEndpointsEnforce403And404() throws Exception {
        String menuLoanType = appJdbc.queryForObject(
            "SELECT loan_type FROM sn_core.menu_item WHERE item_key = 'loan-pipeline'", String.class);
        assertThat(menuLoanType).isEqualTo("BOTH");

        Authentication none = auth(staff, Set.of(), DataScope.ALL, Set.of());
        mockMvc.perform(get("/api/group/applications").with(authentication(none))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/group/applications/1").with(authentication(none))).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/group/applications").with(authentication(none))
            .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
        mockMvc.perform(put("/api/group/applications/1").with(authentication(none))
            .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/group/applications/1/submit").with(authentication(none)))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/group/applications/1/files/1/link").with(authentication(none)))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/group/applications/1/documents").with(authentication(none)))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/group/applications/1/documents/verify").with(authentication(none))
            .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/group/applications/1/tele-verification").with(authentication(none)))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/group/applications/1/tele-verification").with(authentication(none))
            .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());

        Authentication allAuth = fullAuth(staff, DataScope.ALL, Set.of(branch.getId()));
        mockMvc.perform(get("/api/group/applications/999999").with(authentication(allAuth)))
            .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/group/applications/999999/submit").with(authentication(allAuth)))
            .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/group/applications/999999/files/1/link").with(authentication(allAuth)))
            .andExpect(status().isNotFound());
    }

    @Test // I2, I3, I4, I5
    void fullPipelineApplyDocumentsTeleAndScopes() throws Exception {
        Authentication allAuth = fullAuth(staff, DataScope.ALL, Set.of(branch.getId(), otherBranch.getId()));

        // I2: Create draft (currentStage = null), check APPLY tab returns it, edit + STALE_VERSION 409, submit -> DOCUMENTS
        MvcResult createRes = mockMvc.perform(post("/api/group/applications")
                .with(authentication(allAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "memberId": %d,
                      "productId": %d,
                      "requestedAmount": 25000.00,
                      "tenureMonths": 12,
                      "repaymentFrequency": "WEEKLY",
                      "loanPurpose": "Tailoring"
                    }
                    """.formatted(memberId, productId)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.currentStage").isEmpty())
            .andExpect(jsonPath("$.stageStatus").value("PENDING"))
            .andReturn();
        JsonNode created = objectMapper.readTree(createRes.getResponse().getContentAsString());
        long appId = created.path("id").asLong();
        long version = created.path("version").asLong();

        // Draft appears on stage=APPLY filter
        mockMvc.perform(get("/api/group/applications").param("stage", "APPLY").with(authentication(allAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1));

        // Stale version rejected with 409
        mockMvc.perform(put("/api/group/applications/" + appId)
                .with(authentication(allAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "productId": %d,
                      "requestedAmount": 30000.00,
                      "tenureMonths": 12,
                      "repaymentFrequency": "WEEKLY",
                      "loanPurpose": "Dairy",
                      "version": %d
                    }
                    """.formatted(productId, version + 99)))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("STALE_VERSION"));

        // Edit draft
        mockMvc.perform(put("/api/group/applications/" + appId)
                .with(authentication(allAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "productId": %d,
                      "requestedAmount": 30000.00,
                      "tenureMonths": 12,
                      "repaymentFrequency": "WEEKLY",
                      "loanPurpose": "Dairy",
                      "version": %d
                    }
                    """.formatted(productId, version)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.requestedAmount").value(30000.0));

        // Submit -> DOCUMENTS (START stage_event)
        mockMvc.perform(post("/api/group/applications/" + appId + "/submit")
                .with(authentication(allAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currentStage").value("DOCUMENTS"));

        // I3: Clicking OK without opening file fails with 409 FILE_NOT_VIEWED
        mockMvc.perform(post("/api/group/applications/" + appId + "/documents/verify")
                .with(authentication(allAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "action": "APPROVE",
                      "checks": [
                        { "memberFileId": %d, "status": "OK" },
                        { "memberFileId": %d, "status": "OK" }
                      ]
                    }
                    """.formatted(memberAadhaarFileId, nomineeAadhaarFileId)))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("FILE_NOT_VIEWED"));

        // SEND_BACK to APPLY, then resubmit -> COMPLETE stage_event
        mockMvc.perform(post("/api/group/applications/" + appId + "/documents/verify")
                .with(authentication(allAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "action": "SEND_BACK",
                      "checks": [],
                      "remarks": "Please recheck amount"
                    }
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currentStage").value("APPLY"))
            .andExpect(jsonPath("$.stageStatus").value("SENT_BACK"));

        mockMvc.perform(post("/api/group/applications/" + appId + "/submit")
                .with(authentication(allAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currentStage").value("DOCUMENTS"));

        List<String> eventKinds = appJdbc.queryForList(
            "SELECT kind FROM sn_core.stage_event WHERE loan_type = 'GROUP' AND application_id = ? ORDER BY seq",
            String.class, appId);
        assertThat(eventKinds).containsExactly("START", "SEND_BACK", "COMPLETE");

        // Open both files -> assert FILE_VIEW rows in sn_core.audit_log
        mockMvc.perform(get("/api/group/applications/" + appId + "/files/" + memberAadhaarFileId + "/link")
                .with(authentication(allAuth)))
            .andExpect(status().isOk());
        mockMvc.perform(get("/api/group/applications/" + appId + "/files/" + nomineeAadhaarFileId + "/link")
                .with(authentication(allAuth)))
            .andExpect(status().isOk());

        Integer fileViews = appJdbc.queryForObject(
            "SELECT COUNT(DISTINCT row_id) FROM sn_core.audit_log WHERE schema_name = 'sn_group' AND table_name = 'member_file' AND action = 'FILE_VIEW' AND user_id = ? AND row_id IN (?, ?)",
            Integer.class, staff.getId(), memberAadhaarFileId, nomineeAadhaarFileId);
        assertThat(fileViews).isEqualTo(2);

        // Approve -> TELE_VERIFICATION
        mockMvc.perform(post("/api/group/applications/" + appId + "/documents/verify")
                .with(authentication(allAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "action": "APPROVE",
                      "checks": [
                        { "memberFileId": %d, "status": "OK" },
                        { "memberFileId": %d, "status": "OK" }
                      ]
                    }
                    """.formatted(memberAadhaarFileId, nomineeAadhaarFileId)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currentStage").value("TELE_VERIFICATION"));

        // I4: Log 3 failed attempts; 4th failed attempt gets 409 MAX_TELE_ATTEMPTS_REACHED; then VERIFIED + COMPLETE -> FEE
        for (int i = 1; i <= 3; i++) {
            mockMvc.perform(post("/api/group/applications/" + appId + "/tele-verification")
                    .with(authentication(allAuth))
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("""
                        {
                          "action": "LOG_ATTEMPT",
                          "attempt": { "result": "CALL_BACK", "nextCallOn": "2026-04-11", "remarks": "Attempt %d" }
                        }
                        """.formatted(i)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.failedAttempts").value(i));
        }

        mockMvc.perform(post("/api/group/applications/" + appId + "/tele-verification")
                .with(authentication(allAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "action": "LOG_ATTEMPT",
                      "attempt": { "result": "NOT_VERIFIED", "remarks": "Attempt 4" }
                    }
                    """))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("MAX_TELE_ATTEMPTS_REACHED"));

        mockMvc.perform(post("/api/group/applications/" + appId + "/tele-verification")
                .with(authentication(allAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "action": "COMPLETE",
                      "attempt": { "result": "VERIFIED", "remarks": "Confirmed" }
                    }
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.verified").value(true));

        mockMvc.perform(get("/api/group/applications/" + appId).with(authentication(allAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currentStage").value("FEE"));

        // I5: Create second application in unheld centre/otherBranch; verify OWN and BRANCH scopes
        mockMvc.perform(post("/api/group/applications")
                .with(authentication(allAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "memberId": %d,
                      "productId": %d,
                      "requestedAmount": 20000.00,
                      "tenureMonths": 12,
                      "repaymentFrequency": "WEEKLY"
                    }
                    """.formatted(otherMemberId, productId)))
            .andExpect(status().isCreated());

        Authentication ownAgent = auth(agent, Set.of(PipelinePermissions.PIPELINE_APPLICATION_VIEW),
            DataScope.OWN, Set.of(branch.getId()));
        mockMvc.perform(get("/api/group/applications").with(authentication(ownAgent)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.content[0].id").value(appId));

        Authentication branchStaff = auth(staff, Set.of(PipelinePermissions.PIPELINE_APPLICATION_VIEW),
            DataScope.BRANCH, Set.of(branch.getId()));
        mockMvc.perform(get("/api/group/applications").with(authentication(branchStaff)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.content[0].id").value(appId));
    }

    private long createCentre(String number, String name, Long branchId) {
        Centre c = new Centre();
        c.setCentreNumber(number);
        c.setName(name);
        c.setBranchId(branchId);
        c.setMeetingDay(MeetingDay.MON);
        c.setMinMembers(1);
        c.setMaxMembers(10);
        c.setStatus(CentreStatus.ACTIVE);
        return centreRepository.saveAndFlush(c).getId();
    }

    private long createMemberWithNomineeAndCentre(
        String number, String aadhaar, String firstName, String phone, Long branchId, Long centreId
    ) {
        Member member = new Member();
        member.setMemberNumber(number);
        member.setAadhaarNumber(aadhaar);
        member.setFirstName(firstName);
        member.setLastName("Rao");
        member.setDateOfBirth(LocalDate.of(1992, 5, 15));
        member.setPhone(phone);
        member.setBranchId(branchId);
        member.setStatus(MemberStatus.ACTIVE);
        long id = memberRepository.saveAndFlush(member).getId();

        Nominee nominee = new Nominee();
        nominee.setMemberId(id);
        nominee.setName("Nominee " + firstName);
        nominee.setRelation("SPOUSE");
        nomineeRepository.saveAndFlush(nominee);

        CentreMember cm = new CentreMember();
        cm.setCentreId(centreId);
        cm.setMemberId(id);
        cm.setJoinedOn(LocalDate.of(2026, 4, 1));
        centreMemberRepository.saveAndFlush(cm);
        return id;
    }

    private long insertMemberFile(
        Long memberId, Long nomineeId, MemberFileAppliesTo appliesTo, String fileType, String fileName
    ) {
        MemberFile f = new MemberFile();
        f.setMemberId(memberId);
        f.setNomineeId(nomineeId);
        f.setAppliesTo(appliesTo);
        f.setFileType(fileType);
        f.setStorageKey("member_documents/2026/04/" + java.util.UUID.randomUUID() + ".pdf");
        f.setFileName(fileName);
        f.setContentType("application/pdf");
        f.setSizeBytes(1024L);
        f.setOriginalSizeBytes(1024L);
        f.setSha256("a".repeat(64));
        f.setUploadedAt(LocalDateTime.of(2026, 4, 1, 10, 0));
        f.setActive(true);
        return memberFileRepository.saveAndFlush(f).getId();
    }

    private User createUser(String phone, String code, String name, List<Long> branchIds) {
        UserLogin login = new UserLogin();
        login.setUsername(code.toLowerCase(java.util.Locale.ROOT));
        login.setPhone(phone);
        login.setPasswordHash("x");
        login.setActive(true);
        login = userLoginRepository.saveAndFlush(login);

        User user = new User();
        user.setLoginId(login.getId());
        user.setEmployeeCode(code);
        user.setFirstName(name);
        user.setLastName("User");
        user.setActive(true);
        user = userRepository.saveAndFlush(user);

        for (int i = 0; i < branchIds.size(); i++) {
            UserBranch ub = new UserBranch();
            ub.setUserId(user.getId());
            ub.setBranchId(branchIds.get(i));
            ub.setPrimaryBranch(i == 0);
            userBranchRepository.saveAndFlush(ub);
        }
        return user;
    }

    private static Authentication fullAuth(User user, DataScope scope, Set<Long> branches) {
        return auth(user, Set.of(
            PipelinePermissions.PIPELINE_APPLICATION_VIEW,
            PipelinePermissions.PIPELINE_APPLY_ACT,
            PipelinePermissions.PIPELINE_DOCUMENTS_ACT,
            PipelinePermissions.PIPELINE_TELE_VERIFICATION_ACT
        ), scope, branches);
    }

    private static Authentication auth(User user, Set<String> actions, DataScope scope, Set<Long> branches) {
        Map<String, DataScope> scopes = actions.stream().collect(Collectors.toMap(a -> a, a -> scope));
        AccessClaims claims = new AccessClaims(user.getId(), LoanType.GROUP, branches, scopes);
        return AccessAuthentications.from(claims, "user" + user.getId(), "User " + user.getId());
    }

    private void cleanAll() {
        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        jdbc.update("DELETE FROM sn_core.stage_event");
        jdbc.update("DELETE FROM sn_group.tele_verification");
        jdbc.update("DELETE FROM sn_group.loan_document");
        jdbc.update("DELETE FROM sn_group.member_loan_application");
        jdbc.update("DELETE FROM sn_group.centre_size_request");
        jdbc.update("DELETE FROM sn_group.centre_member");
        jdbc.update("DELETE FROM sn_group.centre_agent");
        jdbc.update("DELETE FROM sn_group.member_file");
        jdbc.update("DELETE FROM sn_group.nominee");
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
}
