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
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.audit.domain.AuditLog;
import com.shreenidhi.microfin.core.audit.domain.AuditLogRepository;
import com.shreenidhi.microfin.core.products.domain.LoanProductRepository;
import com.shreenidhi.microfin.group.applications.TestGroupApplications;
import com.shreenidhi.microfin.ledger.domain.InstallmentStatus;
import com.shreenidhi.microfin.ledger.domain.InterestMethod;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import com.shreenidhi.microfin.ledger.domain.RepaymentFrequency;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccount;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanInstallment;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.posting.PostingService;
import com.shreenidhi.microfin.ledger.posting.api.DuesResponse;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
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
    @Autowired LoanProductRepository loanProductRepository;
    @Autowired GroupLoanAccountRepository groupLoanAccountRepository;
    @Autowired GroupLoanInstallmentRepository groupLoanInstallmentRepository;
    @Autowired PostingService postingService;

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
    void migrationV30SeedsPermissionsOccupationAndMenu() {
        Integer v28Count = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.flyway_schema_history WHERE version = '28' AND success = 1",
            Integer.class);
        assertThat(v28Count).isEqualTo(1);

        // 7 member.* permissions: member.view (SCREEN) and member.lookup (API) at top level, 5 BUTTONs under member.view
        List<Map<String, Object>> perms = appJdbc.queryForList(
            "SELECT p.code, p.kind, p.loan_type, p.sort_order, p.scope_applies, parent.code AS parent_code "
                + "FROM sn_core.permission p LEFT JOIN sn_core.permission parent ON parent.id = p.parent_id "
                + "WHERE p.code LIKE 'member.%' ORDER BY p.sort_order");
        assertThat(perms).extracting(r -> r.get("code"))
            .containsExactly("member.view", "member.create", "member.edit", "member.edit_identity",
                "member.status", "member.view_full_id", "member.lookup");
        assertThat(perms).allSatisfy(r -> assertThat(r.get("loan_type")).isEqualTo("GROUP"));
        Map<String, Map<String, Object>> byCode = perms.stream()
            .collect(Collectors.toMap(r -> (String) r.get("code"), r -> r));
        assertThat(byCode.get("member.view").get("kind")).isEqualTo("SCREEN");
        assertThat(byCode.get("member.view").get("parent_code")).isNull();
        assertThat(byCode.get("member.lookup").get("kind")).isEqualTo("API");
        assertThat(byCode.get("member.lookup").get("parent_code")).isNull();
        // scope_applies is BIT(1): the driver returns Boolean
        assertThat(scopeApplies(byCode.get("member.lookup"))).isFalse();
        assertThat(scopeApplies(byCode.get("member.view_full_id"))).isFalse();
        for (String button : List.of("member.create", "member.edit", "member.edit_identity", "member.status", "member.view_full_id")) {
            assertThat(byCode.get(button).get("kind")).as(button).isEqualTo("BUTTON");
            assertThat(byCode.get(button).get("parent_code")).as(button).isEqualTo("member.view");
        }

        // ADMIN holds all 7 with scope ALL
        List<String> adminGrants = appJdbc.queryForList(
            "SELECT p.code FROM sn_core.role_permission rp "
                + "JOIN sn_core.roles r ON r.id = rp.role_id JOIN sn_core.permission p ON p.id = rp.permission_id "
                + "WHERE r.code = 'ADMIN' AND p.code LIKE 'member.%' AND rp.scope = 'ALL' ORDER BY p.code",
            String.class);
        assertThat(adminGrants).containsExactly("member.create", "member.edit", "member.edit_identity",
            "member.lookup", "member.status", "member.view", "member.view_full_id");

        // 6 default OCCUPATION values
        List<String> occupations = appJdbc.queryForList(
            "SELECT lv.code FROM sn_core.lookup_value lv JOIN sn_core.lookup_type lt ON lt.id = lv.lookup_type_id "
                + "WHERE lt.code = 'OCCUPATION' AND lv.active = 1 ORDER BY lv.sort_order",
            String.class);
        assertThat(occupations).containsExactly("AGRICULTURE", "TAILORING", "TRADING", "DAIRY", "LABOUR", "OTHER");

        // menu item members -> /app/group/members guarded by member.view, sort 310, top level
        Map<String, Object> menu = appJdbc.queryForMap(
            "SELECT m.kind, m.parent_id, m.label_key, m.path, m.icon, m.loan_type, m.sort_order, m.phone_bar_allowed, p.code AS perm "
                + "FROM sn_core.menu_item m JOIN sn_core.permission p ON p.id = m.permission_id WHERE m.item_key = 'members'");
        assertThat(menu.get("kind")).isEqualTo("ITEM");
        assertThat(menu.get("parent_id")).isNull();
        assertThat(menu.get("label_key")).isEqualTo("menu.members");
        assertThat(menu.get("path")).isEqualTo("/app/group/members");
        assertThat(menu.get("icon")).isEqualTo("people");
        assertThat(menu.get("loan_type")).isEqualTo("GROUP");
        assertThat(((Number) menu.get("sort_order")).intValue()).isEqualTo(310);
        assertThat(bit(menu.get("phone_bar_allowed"))).isFalse();
        assertThat(menu.get("perm")).isEqualTo("member.view");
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

        // I2: audit INSERT on sn_group.member with masked Aadhaar/PAN (member and nominee)
        List<AuditLog> createAudits = auditLogRepository
            .findBySchemaNameAndTableNameAndRowIdOrderByAtAsc("sn_group", "member", memberId);
        assertThat(createAudits).hasSize(1);
        AuditLog createAudit = createAudits.get(0);
        assertThat(createAudit.getAction()).isEqualTo(AuditAction.INSERT);
        assertThat(createAudit.getUserId()).isEqualTo(staff1.getId());
        assertThat(createAudit.getAfterJson())
            .contains("G01/26-27/00001")
            .doesNotContain(AADHAAR_1)
            .doesNotContain(NOMINEE_AADHAAR)
            .doesNotContain("ABCDE1234F");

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

        // I9 (phone): both members share 9876543210 at this point -> two matches, needsReview ASC, id DESC
        Authentication lookupOnly = auth(staff2, Set.of(MemberPermissions.LOOKUP), DataScope.ALL, Set.of(groupBranch2.getId()));
        mockMvc.perform(get("/api/group/members/lookup")
                .param("phone", "+91 98765 43210")
                .with(authentication(lookupOnly)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.found").value(true))
            .andExpect(jsonPath("$.matches.length()").value(2))
            .andExpect(jsonPath("$.matches[0].memberNumber").value("G01/26-27/00002"))
            .andExpect(jsonPath("$.matches[1].memberNumber").value("G01/26-27/00001"))
            .andExpect(jsonPath("$.matches[0].inScope").value(false))
            .andExpect(jsonPath("$.matches[0].member").doesNotExist());
        // with member.view in scope the summary is included
        mockMvc.perform(get("/api/group/members/lookup")
                .param("phone", "9876543210")
                .with(authentication(auth1)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.matches.length()").value(2))
            .andExpect(jsonPath("$.matches[0].inScope").value(true))
            .andExpect(jsonPath("$.matches[0].member.name").value("Meena Rao"))
            .andExpect(jsonPath("$.matches[0].member.aadhaarNumber").value("•••• •••• 1238"));
        mockMvc.perform(get("/api/group/members/lookup")
                .param("phone", "9876543210").param("aadhaar", AADHAAR_1)
                .with(authentication(auth1)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_FILTER"));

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
                      "clearPan": true,
                      "nomineePanNumber": "LMNOP1234Q",
                      "reason": "Member updated phone and nominee PAN"
                    }
                    """.formatted(v2)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.phone").value("9876543299"))
            .andExpect(jsonPath("$.panNumber").value(org.hamcrest.Matchers.nullValue()))
            .andExpect(jsonPath("$.nominee.panNumber").value("••••••234Q"))
            .andReturn();
        long v3 = objectMapper.readTree(idEdited.getResponse().getContentAsString()).get("version").asLong();
        assertThat(appJdbc.queryForObject(
            "SELECT pan_number FROM sn_group.member WHERE id = ?", String.class, memberId)).isNull();

        List<AuditLog> memberAudits = auditLogRepository
            .findBySchemaNameAndTableNameAndRowIdOrderByAtAsc("sn_group", "member", memberId);
        // INSERT (create), UPDATE (I5 edit), UPDATE (I6 identity edit)
        assertThat(memberAudits).extracting(AuditLog::getAction)
            .containsExactly(AuditAction.INSERT, AuditAction.UPDATE, AuditAction.UPDATE);
        AuditLog identityAudit = memberAudits.get(2);
        assertThat(identityAudit.getReason()).isEqualTo("Member updated phone and nominee PAN");
        assertThat(identityAudit.getUserId()).isEqualTo(staff1.getId());
        assertThat(identityAudit.getBeforeJson()).isNotBlank().doesNotContain("ABCDE1234F").doesNotContain("9876543210");
        assertThat(identityAudit.getAfterJson()).isNotBlank().doesNotContain("9876543299").doesNotContain("LMNOP1234Q");
        // the I5 edit must not have carried the reason of the identity edit
        assertThat(memberAudits.get(1).getReason()).isNull();

        // I7: status BLACKLISTED
        assertThat(memberReadService.canApply(memberId)).isTrue();
        mockMvc.perform(put("/api/group/members/" + memberId + "/status")
                .with(authentication(auth1))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version": %d, "status": "BLACKLISTED", "reason": "Defaulted in another group"}
                    """.formatted(v3)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("BLACKLISTED"))
            .andExpect(jsonPath("$.statusReason").value("Defaulted in another group"));
        assertThat(memberReadService.canApply(memberId)).isFalse();
        Map<String, Object> statusRow = appJdbc.queryForMap(
            "SELECT status, status_reason, status_changed_at, status_changed_by FROM sn_group.member WHERE id = ?", memberId);
        assertThat(statusRow.get("status")).isEqualTo("BLACKLISTED");
        assertThat(statusRow.get("status_reason")).isEqualTo("Defaulted in another group");
        assertThat(statusRow.get("status_changed_at")).isNotNull();
        assertThat(((Number) statusRow.get("status_changed_by")).longValue()).isEqualTo(staff1.getId());
        List<AuditLog> afterStatus = auditLogRepository
            .findBySchemaNameAndTableNameAndRowIdOrderByAtAsc("sn_group", "member", memberId);
        AuditLog statusAudit = afterStatus.get(afterStatus.size() - 1);
        assertThat(statusAudit.getAction()).isEqualTo(AuditAction.STATUS);
        assertThat(statusAudit.getReason()).isEqualTo("Defaulted in another group");
        assertThat(statusAudit.getBeforeJson()).contains("ACTIVE");
        assertThat(statusAudit.getAfterJson()).contains("BLACKLISTED");
        // same status again -> 400 STATUS_UNCHANGED
        long v4 = appJdbc.queryForObject("SELECT version FROM sn_group.member WHERE id = ?", Long.class, memberId);
        mockMvc.perform(put("/api/group/members/" + memberId + "/status")
                .with(authentication(auth1))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"version": %d, "status": "BLACKLISTED", "reason": "Still blacklisted"}
                    """.formatted(v4)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("STATUS_UNCHANGED"));

        // I8: OWN scope & out-of-scope 404
        Authentication ownStaff2 = auth(staff2, Set.of(MemberPermissions.VIEW), DataScope.OWN, Set.of(groupBranch1.getId()));
        mockMvc.perform(get("/api/group/members").with(authentication(ownStaff2)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content.length()").value(0));
        mockMvc.perform(get("/api/group/members/" + memberId).with(authentication(ownStaff2)))
            .andExpect(status().isNotFound());
        // positive OWN: the creator sees both members they created, status filter narrows to one
        Authentication ownStaff1 = auth(staff1, Set.of(MemberPermissions.VIEW), DataScope.OWN, Set.of(groupBranch1.getId()));
        mockMvc.perform(get("/api/group/members").param("sort", "memberNumber").with(authentication(ownStaff1)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content.length()").value(2))
            .andExpect(jsonPath("$.content[0].memberNumber").value("G01/26-27/00001"))
            .andExpect(jsonPath("$.content[0].status").value("BLACKLISTED"))
            .andExpect(jsonPath("$.content[0].aadhaarNumber").value("•••• •••• 0124"));
        mockMvc.perform(get("/api/group/members").param("status", "ACTIVE").with(authentication(ownStaff1)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content.length()").value(1))
            .andExpect(jsonPath("$.content[0].name").value("Meena Rao"));
        // BRANCH scope: staff2 (branch G02 only) sees nothing; branchId outside scope -> 403
        Authentication branchStaff2 = auth(staff2, Set.of(MemberPermissions.VIEW), DataScope.BRANCH, Set.of(groupBranch2.getId()));
        mockMvc.perform(get("/api/group/members").with(authentication(branchStaff2)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content.length()").value(0));
        mockMvc.perform(get("/api/group/members").param("branchId", String.valueOf(groupBranch1.getId()))
                .with(authentication(branchStaff2)))
            .andExpect(status().isForbidden());
        // full-id holder sees the unmasked Aadhaar
        Authentication fullId = auth(staff1, Set.of(MemberPermissions.VIEW, MemberPermissions.VIEW_FULL_ID),
            DataScope.ALL, Set.of(groupBranch1.getId()));
        mockMvc.perform(get("/api/group/members/" + member2Id).with(authentication(fullId)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.aadhaarNumber").value(AADHAAR_2))
            .andExpect(jsonPath("$.nominee.aadhaarNumber").value(NOMINEE_AADHAAR));

        // I9: lookup with member.lookup ONLY (no member.view) -> 200 inScope=false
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
        // a disbursed group loan with one overdue instalment: the profile row must match the ledger's dues (rule 33)
        LocalDate today = LocalDate.of(2026, 12, 24);
        GroupLoanAccount loan = seedGroupLoan(memberId, today);
        DuesResponse dues = postingService.dues(LoanType.GROUP, loan.getId(), today, null, false);
        assertThat(dues.totalDue()).isEqualByComparingTo("340.38");
        assertThat(dues.instalmentOutstanding()).isEqualByComparingTo("17700.00");
        mockMvc.perform(get("/api/group/members/" + memberId + "/profile").with(authentication(auth1)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.member.id").value(memberId))
            .andExpect(jsonPath("$.member.nominee.name").value("Ramesh K Rao"))
            .andExpect(jsonPath("$.files.length()").value(0))
            .andExpect(jsonPath("$.loans.length()").value(1))
            .andExpect(jsonPath("$.loans[0].loanId").value(loan.getId()))
            .andExpect(jsonPath("$.loans[0].loanNumber").value("G01/26-27/L00001"))
            .andExpect(jsonPath("$.loans[0].branchName").value("Group Branch One"))
            .andExpect(jsonPath("$.loans[0].status").value("ACTIVE"))
            .andExpect(jsonPath("$.loans[0].principal").value(15000.00))
            .andExpect(jsonPath("$.loans[0].disbursedOn").value(today.minusDays(20).toString()))
            .andExpect(jsonPath("$.loans[0].endDate").value(today.plusDays(300).toString()))
            .andExpect(jsonPath("$.loans[0].totalDue").value(dues.totalDue().doubleValue()))
            .andExpect(jsonPath("$.loans[0].instalmentOutstanding").value(dues.instalmentOutstanding().doubleValue()));
        // the list row counts the active loan
        mockMvc.perform(get("/api/group/members").param("q", "G01/26-27/00001").with(authentication(auth1)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content.length()").value(1))
            .andExpect(jsonPath("$.content[0].id").value(memberId))
            .andExpect(jsonPath("$.content[0].activeLoans").value(1));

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
            .andExpect(jsonPath("$.fileType").value("AADHAAR"))
            .andExpect(jsonPath("$.nomineeId").isNumber())
            .andExpect(jsonPath("$.active").value(true))
            .andReturn();
        long fileId = objectMapper.readTree(uploaded.getResponse().getContentAsString()).get("id").asLong();

        // MEMBER photo: nominee_id stays NULL; default appliesTo is MEMBER
        MockMultipartFile photo = new MockMultipartFile("file", "member-photo.png", "image/png", pngHeader);
        MvcResult uploadedPhoto = mockMvc.perform(multipart("/api/group/members/" + memberId + "/files")
                .file(photo)
                .param("fileType", "PHOTO")
                .with(authentication(auth1)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.appliesTo").value("MEMBER"))
            .andExpect(jsonPath("$.nomineeId").value(org.hamcrest.Matchers.nullValue()))
            .andReturn();
        long photoId = objectMapper.readTree(uploadedPhoto.getResponse().getContentAsString()).get("id").asLong();
        assertThat(appJdbc.queryForObject(
            "SELECT nominee_id FROM sn_group.member_file WHERE id = ?", Long.class, photoId)).isNull();
        assertThat(appJdbc.queryForObject(
            "SELECT nominee_id FROM sn_group.member_file WHERE id = ?", Long.class, fileId)).isNotNull();

        // business-only file type refused
        mockMvc.perform(multipart("/api/group/members/" + memberId + "/files")
                .file(new MockMultipartFile("file", "shop.png", "image/png", pngHeader))
                .param("fileType", "SHOP_FRONT")
                .with(authentication(auth1)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("FILE_TYPE_NOT_ALLOWED_HERE"));

        // upload audit: INSERT on member_file
        List<AuditLog> fileAudits = auditLogRepository
            .findBySchemaNameAndTableNameAndRowIdOrderByAtAsc("sn_group", "member_file", fileId);
        assertThat(fileAudits).extracting(AuditLog::getAction).containsExactly(AuditAction.INSERT);

        mockMvc.perform(get("/api/group/members/" + memberId + "/files").with(authentication(auth1)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(2));

        // signed link writes a FILE_VIEW audit row
        mockMvc.perform(get("/api/group/members/" + memberId + "/files/" + fileId + "/link")
                .with(authentication(auth1)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.url").isNotEmpty())
            // T-25 FileUploadService re-encodes every image as JPEG, so the stored name and type change
            .andExpect(jsonPath("$.fileName").value("nominee-aadhaar.jpg"))
            .andExpect(jsonPath("$.contentType").value("image/jpeg"));
        fileAudits = auditLogRepository
            .findBySchemaNameAndTableNameAndRowIdOrderByAtAsc("sn_group", "member_file", fileId);
        assertThat(fileAudits).extracting(AuditLog::getAction)
            .containsExactly(AuditAction.INSERT, AuditAction.FILE_VIEW);

        // soft remove: reason required, then active=0 with removed_* columns and an UPDATE audit with the reason
        mockMvc.perform(post("/api/group/members/" + memberId + "/files/" + fileId + "/remove")
                .with(authentication(auth1))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"bad\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("REASON_REQUIRED"));
        mockMvc.perform(post("/api/group/members/" + memberId + "/files/" + fileId + "/remove")
                .with(authentication(auth1))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Blurry scan replaced\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.active").value(false))
            .andExpect(jsonPath("$.removeReason").value("Blurry scan replaced"));
        Map<String, Object> removedRow = appJdbc.queryForMap(
            "SELECT active, removed_at, removed_by, remove_reason, storage_key FROM sn_group.member_file WHERE id = ?", fileId);
        assertThat(bit(removedRow.get("active"))).isFalse();
        assertThat(removedRow.get("removed_at")).isNotNull();
        assertThat(((Number) removedRow.get("removed_by")).longValue()).isEqualTo(staff1.getId());
        assertThat(removedRow.get("remove_reason")).isEqualTo("Blurry scan replaced");
        assertThat(removedRow.get("storage_key")).isNotNull(); // stored object kept
        fileAudits = auditLogRepository
            .findBySchemaNameAndTableNameAndRowIdOrderByAtAsc("sn_group", "member_file", fileId);
        assertThat(fileAudits.get(fileAudits.size() - 1).getAction()).isEqualTo(AuditAction.UPDATE);
        assertThat(fileAudits.get(fileAudits.size() - 1).getReason()).isEqualTo("Blurry scan replaced");
        mockMvc.perform(post("/api/group/members/" + memberId + "/files/" + fileId + "/remove")
                .with(authentication(auth1))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Blurry scan replaced\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("FILE_ALREADY_REMOVED"));

        // removed files are hidden unless includeRemoved=true (needs member.edit)
        mockMvc.perform(get("/api/group/members/" + memberId + "/files").with(authentication(auth1)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(1))
            .andExpect(jsonPath("$[0].id").value(photoId));
        mockMvc.perform(get("/api/group/members/" + memberId + "/files").param("includeRemoved", "true")
                .with(authentication(auth1)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(2));
    }

    private GroupLoanAccount seedGroupLoan(long memberId, LocalDate today) {
        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        long productId = loanProductRepository.findByLoanTypeAndActiveTrueOrderByNameAsc(LoanType.GROUP).get(0).getId();
        long appId = TestGroupApplications.insert(jdbc, memberId, groupBranch1.getId(), productId);
        GroupLoanAccount g = new GroupLoanAccount();
        g.setApplicationId(appId);
        g.setLoanNumber("G01/26-27/L00001");
        g.setBorrowerId(memberId);
        g.setBranchId(groupBranch1.getId());
        g.setProductId(productId);
        g.setPrincipal(new BigDecimal("15000.00"));
        g.setInterestRate(new BigDecimal("1.5000"));
        g.setRateBasis(RateBasis.MONTHLY);
        g.setInterestMethod(InterestMethod.FLAT);
        g.setTenureMonths(12);
        g.setRepaymentFrequency(RepaymentFrequency.WEEKLY);
        g.setTotalInterest(new BigDecimal("2700.00"));
        g.setTotalReceivable(new BigDecimal("17700.00"));
        g.setInstalmentAmount(new BigDecimal("340.38"));
        g.setInstalmentCount(52);
        g.setDisbursedOn(today.minusDays(20));
        g.setStartDate(today.minusDays(13));
        g.setEndDate(today.plusDays(300));
        g.setStatus(LoanStatus.ACTIVE);
        g.setStatusChangedAt(LocalDateTime.of(today.minusDays(20), LocalTime.NOON));
        g = groupLoanAccountRepository.saveAndFlush(g);
        // one overdue instalment (due a week ago) and one not yet due
        saveInstallment(g.getId(), 1, today.minusDays(6), "340.38");
        saveInstallment(g.getId(), 2, today.plusDays(1), "340.38");
        // remaining receivable so instalmentOutstanding = 17700.00
        saveInstallment(g.getId(), 3, today.plusDays(8), "17019.24");
        return g;
    }

    private void saveInstallment(Long loanId, int seqNo, LocalDate dueDate, String due) {
        GroupLoanInstallment i = new GroupLoanInstallment();
        i.setLoanId(loanId);
        i.setSeqNo(seqNo);
        i.setDueDate(dueDate);
        i.setPrincipalDue(new BigDecimal(due));
        i.setInterestDue(BigDecimal.ZERO);
        i.setAmountDue(new BigDecimal(due));
        i.setPaidAmount(BigDecimal.ZERO);
        i.setStatus(InstallmentStatus.PENDING);
        groupLoanInstallmentRepository.saveAndFlush(i);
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

    /** {@code scope_applies} is BIT(1); the MySQL driver returns Boolean, older rows may come back as a number. */
    private static boolean scopeApplies(Map<String, Object> row) {
        return bit(row.get("scope_applies"));
    }

    /** BIT(1) columns come back as Boolean from the MySQL driver (CI) or as a number (some local setups). */
    private static boolean bit(Object v) {
        return v instanceof Boolean b ? b : ((Number) v).intValue() != 0;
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
        jdbc.update("DELETE FROM sn_group.loan_installment");
        jdbc.update("DELETE FROM sn_group.loan_account");
        jdbc.update("DELETE FROM sn_group.member_loan_application");
        jdbc.update("DELETE FROM sn_group.centre");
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
