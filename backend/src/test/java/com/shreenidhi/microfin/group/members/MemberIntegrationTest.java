package com.shreenidhi.microfin.group.members;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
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
import com.shreenidhi.microfin.common.time.AppTime;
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
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort;
import java.time.Clock;
import java.time.Instant;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Integration tests I1–I12 for T-41 group member master, nominee, lookup, and files. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, MemberIntegrationTest.FixedClockConfig.class})
@ActiveProfiles("test")
class MemberIntegrationTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock fixedT41Clock() {
            return Clock.fixed(Instant.parse("2026-12-24T06:00:00Z"), AppTime.IST);
        }
    }

    private static final String AADHAAR_1 = "234567890124";
    private static final String AADHAAR_2 = "345678901238";
    private static final String NOMINEE_AADHAAR = "456789012341";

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
    @Autowired MemberReadService memberReadService;
    @Autowired BorrowerNamePort borrowerNamePort;
    @Autowired AuditLogRepository auditLogRepository;

    private Branch groupBranch1;
    private Branch groupBranch2;
    private Branch businessBranch;
    private User staff1;
    private User staff2;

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

        groupBranch1 = saveBranch(region.getId(), "G01", "Group Branch One", RoleLoanType.GROUP);
        groupBranch2 = saveBranch(region.getId(), "G02", "Group Branch Two", RoleLoanType.GROUP);
        businessBranch = saveBranch(region.getId(), "B01", "Business Branch", RoleLoanType.BUSINESS);

        staff1 = createUser("9200000001", "GSTF01", "Group Staff One", List.of(groupBranch1.getId(), businessBranch.getId()));
        staff2 = createUser("9200000002", "GSTF02", "Group Staff Two", List.of(groupBranch2.getId()));
    }

    @AfterEach
    void tearDown() {
        JobActor.clear();
        cleanAll();
    }

    @Test // I1
    void migrationV28SeedsPermissionsOccupationAndMenu() {
        Integer v28Count = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.flyway_schema_history WHERE version = '28' AND success = 1",
            Integer.class);
        assertThat(v28Count).isEqualTo(1);

        Integer occCount = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.lookup_value lv JOIN sn_core.lookup_type lt ON lt.id = lv.lookup_type_id "
                + "WHERE lt.code = 'OCCUPATION' AND lv.active = 1",
            Integer.class);
        assertThat(occCount).isGreaterThanOrEqualTo(6);
    }

    @Test // I2, I3, I4, I5, I6, I7, I8, I9, I10, I11
    void fullMemberLifecycleNomineeFilesLookupAndScope() throws Exception {
        Authentication auth1 = auth(staff1, Set.of(
            MemberPermissions.VIEW, MemberPermissions.CREATE, MemberPermissions.EDIT,
            MemberPermissions.EDIT_IDENTITY, MemberPermissions.STATUS, MemberPermissions.LOOKUP
        ), DataScope.BRANCH, Set.of(groupBranch1.getId(), businessBranch.getId()));

        String createBody = memberCreateJson(groupBranch1.getId(), "Kavitha", "Rao", "9876543210", AADHAAR_1, "ABCDE1234F", "1994-05-10");

        // I2: create with mandatory nominee
        MvcResult created = mockMvc.perform(post("/api/group/members")
                .with(authentication(auth1))
                .contentType(MediaType.APPLICATION_JSON)
                .content(createBody))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.memberNumber").value("G01/26-27/00001"))
            .andExpect(jsonPath("$.aadhaarNumber").value("•••• •••• 0124"))
            .andExpect(jsonPath("$.panNumber").value("••••••234F"))
            .andExpect(jsonPath("$.nominee.name").value("Ramesh Rao"))
            .andExpect(jsonPath("$.nominee.aadhaarNumber").value("•••• •••• 2341"))
            .andReturn();

        JsonNode createdJson = objectMapper.readTree(created.getResponse().getContentAsString());
        long memberId = createdJson.get("id").asLong();
        long version = createdJson.get("version").asLong();

        // I3: branch outside scope -> 403; wrong branch type -> 400 INACTIVE_BRANCH; under-age -> 400 UNDER_AGE
        mockMvc.perform(post("/api/group/members")
                .with(authentication(auth1))
                .contentType(MediaType.APPLICATION_JSON)
                .content(memberCreateJson(groupBranch2.getId(), "A", "B", "9876543219", AADHAAR_2, "FGHIJ5678K", "1995-01-01")))
            .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/group/members")
                .with(authentication(auth1))
                .contentType(MediaType.APPLICATION_JSON)
                .content(memberCreateJson(businessBranch.getId(), "A", "B", "9876543219", AADHAAR_2, "FGHIJ5678K", "1995-01-01")))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].code").value("INACTIVE_BRANCH"));

        mockMvc.perform(post("/api/group/members")
                .with(authentication(auth1))
                .contentType(MediaType.APPLICATION_JSON)
                .content(memberCreateJson(groupBranch1.getId(), "Young", "Member", "9876543219", AADHAAR_2, "FGHIJ5678K", "2012-01-01")))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.errors[0].code").value("UNDER_AGE"));

        // I4: duplicate Aadhaar -> 409; duplicate phone & PAN -> 201
        mockMvc.perform(post("/api/group/members")
                .with(authentication(auth1))
                .contentType(MediaType.APPLICATION_JSON)
                .content(createBody))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("AADHAAR_EXISTS"));

        MvcResult created2 = mockMvc.perform(post("/api/group/members")
                .with(authentication(auth1))
                .contentType(MediaType.APPLICATION_JSON)
                .content(memberCreateJson(groupBranch1.getId(), "Meena", "Rao", "9876543210", AADHAAR_2, "ABCDE1234F", "1996-08-20")))
            .andExpect(status().isCreated())
            .andReturn();
        long member2Id = objectMapper.readTree(created2.getResponse().getContentAsString()).get("id").asLong();

        // I5: edit member + nominee & stale version -> 409
        String editBody = """
            {
              "version": %d,
              "gender": "FEMALE",
              "maritalStatus": "MARRIED",
              "presentAddressLine1": "44 New Road",
              "presentPincode": "560002",
              "monthlyIncome": 20000,
              "occupation": "DAIRY",
              "nominee": {
                "name": "Ramesh K Rao",
                "relation": "SPOUSE",
                "dateOfBirth": "1990-02-15",
                "phone": "9876543219"
              }
            }
            """.formatted(version);
        MvcResult edited = mockMvc.perform(put("/api/group/members/" + memberId)
                .with(authentication(auth1))
                .contentType(MediaType.APPLICATION_JSON)
                .content(editBody))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.nominee.name").value("Ramesh K Rao"))
            .andReturn();
        long v2 = objectMapper.readTree(edited.getResponse().getContentAsString()).get("version").asLong();

        mockMvc.perform(put("/api/group/members/" + memberId)
                .with(authentication(auth1))
                .contentType(MediaType.APPLICATION_JSON)
                .content(editBody))
            .andExpect(status().isConflict());

        // I6: identity edit (member phone + nominee PAN) with reason & masked audit
        MvcResult idEdited = mockMvc.perform(put("/api/group/members/" + memberId + "/identity")
                .with(authentication(auth1))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "version": %d,
                      "phone": "9876543299",
                      "nomineePanNumber": "LMNOP1234Q",
                      "reason": "Member updated phone and nominee PAN"
                    }
                    """.formatted(v2)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.phone").value("9876543299"))
            .andExpect(jsonPath("$.nominee.panNumber").value("••••••234Q"))
            .andReturn();
        long v3 = objectMapper.readTree(idEdited.getResponse().getContentAsString()).get("version").asLong();

        List<AuditLog> audits = auditLogRepository.findAll();
        assertThat(audits).anySatisfy(a -> {
            assertThat(a.getTableName()).isEqualTo("member");
            assertThat(a.getAfterJson()).doesNotContain("9876543299");
            assertThat(a.getAfterJson()).doesNotContain("LMNOP1234Q");
        });

        // I7: status BLACKLISTED
        assertThat(memberReadService.canApply(memberId)).isTrue();
        mockMvc.perform(put("/api/group/members/" + memberId + "/status")
                .with(authentication(auth1))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version": %d, "status": "BLACKLISTED", "reason": "Defaulted in another group"}
                    """.formatted(v3)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("BLACKLISTED"));
        assertThat(memberReadService.canApply(memberId)).isFalse();

        // I8: OWN scope & out-of-scope 404
        Authentication ownStaff2 = auth(staff2, Set.of(MemberPermissions.VIEW), DataScope.OWN, Set.of(groupBranch1.getId()));
        mockMvc.perform(get("/api/group/members").with(authentication(ownStaff2)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content.length()").value(0));
        mockMvc.perform(get("/api/group/members/" + memberId).with(authentication(ownStaff2)))
            .andExpect(status().isNotFound());

        // I9: lookup with member.lookup ONLY (no member.view) -> 200 inScope=false; phone returns matches list
        Authentication lookupOnly = auth(staff2, Set.of(MemberPermissions.LOOKUP), DataScope.ALL, Set.of(groupBranch2.getId()));
        mockMvc.perform(get("/api/group/members/lookup")
                .param("aadhaar", AADHAAR_1)
                .with(authentication(lookupOnly)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.found").value(true))
            .andExpect(jsonPath("$.matches.length()").value(1))
            .andExpect(jsonPath("$.matches[0].inScope").value(false))
            .andExpect(jsonPath("$.matches[0].memberNumber").value("G01/26-27/00001"))
            .andExpect(jsonPath("$.matches[0].member").doesNotExist());

        // I10: profile & BorrowerNamePort
        assertThat(borrowerNamePort.nameOf(LoanType.GROUP, memberId)).contains("Kavitha Rao");
        assertThat(borrowerNamePort.namesOf(LoanType.GROUP, List.of(memberId, member2Id)))
            .containsEntry(memberId, "Kavitha Rao")
            .containsEntry(member2Id, "Meena Rao");
        mockMvc.perform(get("/api/group/members/" + memberId + "/profile").with(authentication(auth1)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.member.id").value(memberId));

        // I11: file upload (MEMBER & NOMINEE), link, remove
        byte[] pngHeader = new byte[] {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0, 0, 0, 0x0D, 0x49, 0x48, 0x44, 0x52, 0, 0, 0, 1, 0, 0, 0, 1, 8, 2, 0, 0, 0,
            (byte) 0x90, 0x77, 0x53, (byte) 0xDE, 0, 0, 0, 0x0C, 0x49, 0x44, 0x41, 0x54,
            0x08, (byte) 0xD7, 0x63, (byte) 0xF8, (byte) 0xCF, (byte) 0xC0, 0, 0, 0x03, 0x01, 0x01, 0,
            0x18, (byte) 0xDD, (byte) 0x8D, (byte) 0xB0, 0, 0, 0, 0, 0x49, 0x45, 0x4E, 0x44,
            (byte) 0xAE, 0x42, 0x60, (byte) 0x82};
        MockMultipartFile file = new MockMultipartFile("file", "nominee-aadhaar.png", "image/png", pngHeader);
        MvcResult uploaded = mockMvc.perform(multipart("/api/group/members/" + memberId + "/files")
                .file(file)
                .param("fileType", "AADHAAR")
                .param("appliesTo", "NOMINEE")
                .with(authentication(auth1)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.appliesTo").value("NOMINEE"))
            .andExpect(jsonPath("$.nomineeId").isNumber())
            .andReturn();
        long fileId = objectMapper.readTree(uploaded.getResponse().getContentAsString()).get("id").asLong();

        mockMvc.perform(get("/api/group/members/" + memberId + "/files/" + fileId + "/link")
                .with(authentication(auth1)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.url").isNotEmpty());

        mockMvc.perform(post("/api/group/members/" + memberId + "/files/" + fileId + "/remove")
                .with(authentication(auth1))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Blurry scan replaced\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.active").value(false));
    }

    @Test // I12
    void allTwelveEndpointsReturn403WithoutPermissions() throws Exception {
        Authentication noPerm = auth(staff1, Set.of(), DataScope.ALL, Set.of(groupBranch1.getId()));
        MockMultipartFile file = new MockMultipartFile("file", "a.png", "image/png", new byte[] {1, 2});

        mockMvc.perform(get("/api/group/members").with(authentication(noPerm))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/group/members/lookup").param("aadhaar", AADHAAR_1).with(authentication(noPerm))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/group/members/1").with(authentication(noPerm))).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/group/members").with(authentication(noPerm)).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
        mockMvc.perform(put("/api/group/members/1").with(authentication(noPerm)).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
        mockMvc.perform(put("/api/group/members/1/identity").with(authentication(noPerm)).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
        mockMvc.perform(put("/api/group/members/1/status").with(authentication(noPerm)).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/group/members/1/profile").with(authentication(noPerm))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/group/members/1/files").with(authentication(noPerm))).andExpect(status().isForbidden());
        mockMvc.perform(multipart("/api/group/members/1/files").file(file).param("fileType", "PHOTO").param("appliesTo", "MEMBER").with(authentication(noPerm))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/group/members/1/files/1/link").with(authentication(noPerm))).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/group/members/1/files/1/remove").with(authentication(noPerm)).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
    }

    private static String memberCreateJson(
        Long branchId, String firstName, String lastName, String phone, String aadhaar, String pan, String dob
    ) {
        return """
            {
              "branchId": %d,
              "firstName": "%s",
              "lastName": "%s",
              "gender": "FEMALE",
              "maritalStatus": "MARRIED",
              "dateOfBirth": "%s",
              "phone": "+91 %s",
              "aadhaarNumber": "%s",
              "panNumber": "%s",
              "presentAddressLine1": "12 MG Road",
              "presentPincode": "560 001",
              "monthlyIncome": 18000.50,
              "occupation": "TAILORING",
              "nominee": {
                "name": "Ramesh Rao",
                "relation": "SPOUSE",
                "dateOfBirth": "1990-02-15",
                "phone": "9876543211",
                "aadhaarNumber": "%s"
              }
            }
            """.formatted(branchId, firstName, lastName, dob, phone, aadhaar, pan, NOMINEE_AADHAAR);
    }

    private Branch saveBranch(Long regionId, String code, String name, RoleLoanType loanType) {
        Branch b = new Branch();
        b.setRegionId(regionId);
        b.setCode(code);
        b.setName(name);
        b.setLoanType(loanType);
        b.setActive(true);
        return branchRepository.saveAndFlush(b);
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

    private static Authentication auth(User user, Set<String> actions, DataScope scope, Set<Long> branches) {
        Map<String, DataScope> scopes = actions.stream().collect(Collectors.toMap(a -> a, a -> scope));
        AccessClaims claims = new AccessClaims(user.getId(), LoanType.GROUP, branches, scopes);
        return AccessAuthentications.from(claims, "user" + user.getId(), "User " + user.getId());
    }

    private void cleanAll() {
        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        jdbc.update("DELETE FROM sn_group.member_file");
        jdbc.update("DELETE FROM sn_group.nominee");
        jdbc.update("DELETE FROM sn_group.loan_account");
        jdbc.update("DELETE FROM sn_group.member");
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
