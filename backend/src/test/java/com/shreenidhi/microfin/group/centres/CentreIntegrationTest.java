package com.shreenidhi.microfin.group.centres;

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
import com.shreenidhi.microfin.common.time.AppTime;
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
import com.shreenidhi.microfin.core.products.domain.LoanProduct;
import com.shreenidhi.microfin.core.products.domain.LoanProductRepository;
import com.shreenidhi.microfin.group.applications.TestGroupApplications;
import com.shreenidhi.microfin.group.members.MemberPermissions;
import com.shreenidhi.microfin.group.members.domain.Member;
import com.shreenidhi.microfin.group.members.domain.MemberRepository;
import com.shreenidhi.microfin.group.members.domain.MemberStatus;
import com.shreenidhi.microfin.ledger.domain.InterestMethod;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import com.shreenidhi.microfin.ledger.domain.RepaymentFrequency;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccount;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccountRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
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

/** Integration tests I1–I10 for T-42 group centres, agent history, members, leader, and size requests. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, CentreIntegrationTest.FixedClockConfig.class})
@ActiveProfiles("test")
class CentreIntegrationTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock fixedT42Clock() {
            return Clock.fixed(Instant.parse("2026-12-29T06:00:00Z"), AppTime.IST);
        }
    }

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
    @Autowired RoleRepository roleRepository;
    @Autowired RolePermissionRepository rolePermissionRepository;
    @Autowired UserRoleRepository userRoleRepository;
    @Autowired MemberRepository memberRepository;
    @Autowired LoanProductRepository loanProductRepository;
    @Autowired GroupLoanAccountRepository groupLoanAccountRepository;
    @Autowired CentreReadService centreReadService;

    private Branch groupBranch1;
    private Branch groupBranch2;
    private User agent1;
    private User agent2;
    private User nonAgent;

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

        agent1 = createUser("9300000001", "GAGT01", "Agent One", List.of(groupBranch1.getId()));
        agent2 = createUser("9300000002", "GAGT02", "Agent Two", List.of(groupBranch1.getId()));
        nonAgent = createUser("9300000003", "GNON01", "Non Agent", List.of(groupBranch1.getId()));

        Role holdRole = new Role();
        holdRole.setCode("GROUP_AGENT_TEST");
        holdRole.setName("Group Agent Test");
        holdRole.setLoanType(RoleLoanType.GROUP);
        holdRole.setActive(true);
        holdRole = roleRepository.saveAndFlush(holdRole);

        Long holdPermId = appJdbc.queryForObject(
            "SELECT id FROM sn_core.permission WHERE code = 'centre.hold'", Long.class);
        RolePermission rp = new RolePermission();
        rp.setRoleId(holdRole.getId());
        rp.setPermissionId(holdPermId);
        rp.setScope(DataScope.OWN);
        rolePermissionRepository.saveAndFlush(rp);

        grantRole(agent1.getId(), holdRole.getId());
        grantRole(agent2.getId(), holdRole.getId());
    }

    @AfterEach
    void tearDown() {
        JobActor.clear();
        cleanAll();
    }

    @Test // I1
    void migrationV34SeedsPermissionsSettingsMenuAndAllEndpointsEnforce403() throws Exception {
        List<Map<String, Object>> perms = appJdbc.queryForList(
            "SELECT code, sort_order FROM sn_core.permission WHERE code LIKE 'centre.%' ORDER BY sort_order");
        List<Map<String, Object>> settings = appJdbc.queryForList(
            "SELECT setting_key, setting_value FROM sn_core.app_setting WHERE setting_key LIKE 'centre.%' ORDER BY setting_key");
        assertThat(settings).extracting(r -> r.get("setting_key") + "=" + r.get("setting_value"))
            .containsExactly("centre.default_max_members=10", "centre.default_min_members=1");
        assertThat(perms).extracting(r -> r.get("code")).containsExactly(
            "centre.view", "centre.create", "centre.edit", "centre.members.manage",
            "centre.size.request", "centre.size.approve", "centre.hold");

        Integer menuCount = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.menu_item WHERE item_key = 'centres' AND path = '/app/group/centres'",
            Integer.class);
        assertThat(menuCount).isEqualTo(1);

        Authentication none = auth(nonAgent, Set.of(), DataScope.ALL, Set.of());
        mockMvc.perform(get("/api/group/centres").with(authentication(none))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/group/centres/1").with(authentication(none))).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/group/centres/eligible-agents").param("branchId", "1").with(authentication(none)))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/group/centres").with(authentication(none))
            .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
        mockMvc.perform(put("/api/group/centres/1").with(authentication(none))
            .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
        mockMvc.perform(put("/api/group/centres/1/status").with(authentication(none))
            .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/group/centres/1/agent").with(authentication(none))
            .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/group/centres/1/members").with(authentication(none))
            .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/group/centres/1/members/1/remove").with(authentication(none))
            .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
        mockMvc.perform(put("/api/group/centres/1/leader").with(authentication(none))
            .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/group/centre-size-requests").with(authentication(none)))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/group/centres/1/size-requests").with(authentication(none))
            .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/group/centre-size-requests/1/approve").with(authentication(none)))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/group/centre-size-requests/1/reject").with(authentication(none)))
            .andExpect(status().isForbidden());
    }

    @Test // I2, I3, I4
    void createUpdateAndChangeAgentWithHistory() throws Exception {
        Authentication admin = fullAuth(agent1, DataScope.ALL, Set.of());

        long centreId = createCentre(admin, groupBranch1.getId(), "Vidya Nagar", "SAT", agent1.getId(), 1, 2)
            .path("id").asLong();

        mockMvc.perform(get("/api/group/centres/eligible-agents")
                .param("branchId", String.valueOf(groupBranch1.getId()))
                .with(authentication(admin)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.length()").value(2));

        mockMvc.perform(get("/api/group/centres")
                .param("status", "UNKNOWN")
                .with(authentication(admin)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_FILTER"));

        mockMvc.perform(get("/api/group/centres/{id}", centreId).with(authentication(admin)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.centreNumber").value("G01/26-27/00001"))
            .andExpect(jsonPath("$.currentAgentUserId").value(agent1.getId()))
            .andExpect(jsonPath("$.agentHistory.length()").value(1));

        Integer insertAuditCount = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.audit_log WHERE table_name = 'centre' AND row_id = ? AND action = 'INSERT'",
            Integer.class, centreId);
        assertThat(insertAuditCount).isEqualTo(1);

        // Update + stale version 409
        mockMvc.perform(put("/api/group/centres/{id}", centreId).with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"name":"Vidya Nagar East","meetingDay":"SUN","meetingTime":"09:30","meetingPlace":"Temple","minMembers":1,"version":0}
                    """))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.name").value("Vidya Nagar East"))
            .andExpect(jsonPath("$.meetingDay").value("SUN"));

        mockMvc.perform(put("/api/group/centres/{id}", centreId).with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"name":"Stale","meetingDay":"MON","version":0}
                    """))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("STALE_VERSION"));

        // Unknown centre -> 404 CENTRE_NOT_FOUND
        mockMvc.perform(get("/api/group/centres/{id}", 999_999L).with(authentication(admin)))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("CENTRE_NOT_FOUND"));

        // Change agent -> AGENT_UNCHANGED, ineligible agent, then closes old row & opens new row + audit_log
        mockMvc.perform(post("/api/group/centres/{id}/agent", centreId).with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"agentUserId":%d,"reason":"Same agent check"}
                    """.formatted(agent1.getId())))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("AGENT_UNCHANGED"));

        mockMvc.perform(post("/api/group/centres/{id}/agent", centreId).with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"agentUserId":%d,"reason":"Area reassignment"}
                    """.formatted(nonAgent.getId())))
            .andExpect(status().isBadRequest());

        mockMvc.perform(post("/api/group/centres/{id}/agent", centreId).with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"agentUserId":%d,"reason":"Area reassignment"}
                    """.formatted(agent2.getId())))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.currentAgentUserId").value(agent2.getId()))
            .andExpect(jsonPath("$.agentHistory.length()").value(2))
            .andExpect(jsonPath("$.agentHistory[1].endDate").value("2026-12-29"));

        Integer agentAuditCount = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.audit_log WHERE table_name = 'centre' AND row_id = ? AND action = 'UPDATE' AND reason = 'Area reassignment'",
            Integer.class, centreId);
        assertThat(agentAuditCount).isEqualTo(1);

        assertThat(centreReadService.currentAgentId(centreId)).contains(agent2.getId());
    }

    @Test // I5, I6, I7, I8
    void manageMembersLeaderActiveLoanBlockAndClose() throws Exception {
        Authentication admin = fullAuth(agent1, DataScope.ALL, Set.of());
        long centre1 = createCentre(admin, groupBranch1.getId(), "Centre A", "MON", agent1.getId(), 1, 2)
            .path("id").asLong();
        long centre2 = createCentre(admin, groupBranch1.getId(), "Centre B", "TUE", agent1.getId(), 1, 2)
            .path("id").asLong();

        Member m1 = saveMember(groupBranch1.getId(), "G01/26-27/00001", "234567890124", MemberStatus.ACTIVE, agent2.getId());
        Member m2 = saveMember(groupBranch1.getId(), "G01/26-27/00002", "345678901238", MemberStatus.ACTIVE, agent2.getId());
        Member m3 = saveMember(groupBranch1.getId(), "G01/26-27/00003", "456789012341", MemberStatus.ACTIVE, agent2.getId());
        Member wrongBranch = saveMember(groupBranch2.getId(), "G02/26-27/00001", "567890123454", MemberStatus.ACTIVE, agent2.getId());
        Member inactiveMember = saveMember(groupBranch1.getId(), "G01/26-27/00004", "678901234561", MemberStatus.INACTIVE, agent2.getId());

        // Inactive member -> 409 MEMBER_NOT_ACTIVE
        mockMvc.perform(post("/api/group/centres/{id}/members", centre1).with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"memberId\":" + inactiveMember.getId() + "}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("MEMBER_NOT_ACTIVE"));

        // Wrong branch -> 400
        mockMvc.perform(post("/api/group/centres/{id}/members", centre1).with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"memberId\":" + wrongBranch.getId() + "}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("BRANCH_MISMATCH"));

        // Not a member of this centre -> 404 MEMBER_NOT_IN_CENTRE (remove and leader)
        mockMvc.perform(post("/api/group/centres/{id}/members/{mid}/remove", centre1, wrongBranch.getId())
                .with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Not here\"}"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("MEMBER_NOT_IN_CENTRE"));
        mockMvc.perform(put("/api/group/centres/{id}/leader", centre1).with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"memberId\":" + wrongBranch.getId() + "}"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("MEMBER_NOT_IN_CENTRE"));

        // Add m1 and m2
        mockMvc.perform(post("/api/group/centres/{id}/members", centre1).with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"memberId\":" + m1.getId() + "}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.activeMemberCount").value(1));

        // m1 already in centre1 -> 409 on centre2
        mockMvc.perform(post("/api/group/centres/{id}/members", centre2).with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"memberId\":" + m1.getId() + "}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("MEMBER_ALREADY_IN_CENTRE"));

        mockMvc.perform(post("/api/group/centres/{id}/members", centre1).with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"memberId\":" + m2.getId() + "}"))
            .andExpect(status().isOk());

        // Full centre (max=2) -> 409 for m3
        mockMvc.perform(post("/api/group/centres/{id}/members", centre1).with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"memberId\":" + m3.getId() + "}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("CENTRE_FULL"));

        // Set leader m1, then switch to m2
        mockMvc.perform(put("/api/group/centres/{id}/leader", centre1).with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"memberId\":" + m1.getId() + "}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.members[0].memberId").value(m1.getId()))
            .andExpect(jsonPath("$.members[0].leader").value(true));

        mockMvc.perform(put("/api/group/centres/{id}/leader", centre1).with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"memberId\":" + m2.getId() + "}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.members[0].memberId").value(m2.getId()))
            .andExpect(jsonPath("$.members[0].leader").value(true))
            .andExpect(jsonPath("$.members[1].leader").value(false));

        // Clear leader with memberId = null
        mockMvc.perform(put("/api/group/centres/{id}/leader", centre1).with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"memberId\":null}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.members[?(@.leader == true)]").isEmpty());

        // Active loan blocks removal of m2
        seedActiveGroupLoan(m2.getId(), groupBranch1.getId(), centre1);
        mockMvc.perform(post("/api/group/centres/{id}/members/{mid}/remove", centre1, m2.getId())
                .with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Moved away\"}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("MEMBER_HAS_ACTIVE_LOAN"));

        // Open application blocks removal of m1
        LoanProduct groupProduct = loanProductRepository.findAll().stream()
            .filter(p -> p.getLoanType() == LoanType.GROUP).findFirst().orElseThrow();
        long openAppId = TestGroupApplications.insert(appJdbc, m1.getId(), groupBranch1.getId(), groupProduct.getId());
        appJdbc.update("UPDATE sn_group.member_loan_application SET status = 'IN_PROGRESS' WHERE id = ?", openAppId);
        mockMvc.perform(post("/api/group/centres/{id}/members/{mid}/remove", centre1, m1.getId())
                .with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Open app block\"}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("MEMBER_HAS_OPEN_APPLICATION"));
        appJdbc.update("DELETE FROM sn_group.member_loan_application WHERE id = ?", openAppId);

        // Close blocked while members active
        mockMvc.perform(put("/api/group/centres/{id}/status", centre1).with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"CLOSED\",\"reason\":\"Done\"}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("CENTRE_HAS_ACTIVE_MEMBERS"));

        // Remove m1 (no loan, no open app) and verify DB columns
        mockMvc.perform(post("/api/group/centres/{id}/members/{mid}/remove", centre1, m1.getId())
                .with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Left group\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.activeMemberCount").value(1));

        Map<String, Object> removedRow = appJdbc.queryForMap(
            "SELECT left_on, is_leader, leave_reason FROM sn_group.centre_member WHERE centre_id = ? AND member_id = ?",
            centre1, m1.getId());
        assertThat(removedRow.get("left_on").toString()).isEqualTo("2026-12-29");
        assertThat((Boolean) removedRow.get("is_leader")).isFalse();
        assertThat(removedRow.get("leave_reason")).isEqualTo("Left group");

        // STATUS_UNCHANGED, ACTIVE -> INACTIVE (blocks addMember), INACTIVE -> ACTIVE, and CLOSED on centre2
        mockMvc.perform(put("/api/group/centres/{id}/status", centre2).with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"ACTIVE\",\"reason\":\"Same\"}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("STATUS_UNCHANGED"));

        mockMvc.perform(put("/api/group/centres/{id}/status", centre2).with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"INACTIVE\",\"reason\":\"Pause\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("INACTIVE"));

        mockMvc.perform(post("/api/group/centres/{id}/members", centre2).with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"memberId\":" + m3.getId() + "}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("CENTRE_NOT_ACTIVE"));

        mockMvc.perform(put("/api/group/centres/{id}/status", centre2).with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"ACTIVE\",\"reason\":\"Resume\"}"))
            .andExpect(status().isOk());

        mockMvc.perform(put("/api/group/centres/{id}/status", centre2).with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"CLOSED\",\"reason\":\"Closing empty centre\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("CLOSED"));

        Integer statusAuditCount = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.audit_log WHERE table_name = 'centre' AND row_id = ? AND action = 'STATUS'",
            Integer.class, centre2);
        assertThat(statusAuditCount).isEqualTo(3);
    }

    @Test // I9, I10
    void sizeRequestsAndOwnScopeForCentresAndMembers() throws Exception {
        Authentication admin = fullAuth(agent1, DataScope.ALL, Set.of());
        long centre1 = createCentre(admin, groupBranch1.getId(), "Own Centre", "FRI", agent1.getId(), 1, 5)
            .path("id").asLong();
        long centre2 = createCentre(fullAuth(agent2, DataScope.ALL, Set.of()), groupBranch1.getId(), "Other Centre", "SAT", agent2.getId(), 1, 5)
            .path("id").asLong();

        // Size request create -> duplicate 409 -> approve updates maxMembers
        MvcResult reqRes = mockMvc.perform(post("/api/group/centres/{id}/size-requests", centre1)
                .with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestedSize\":12,\"reason\":\"More members joined\"}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.status").value("PENDING"))
            .andReturn();
        long reqId = objectMapper.readTree(reqRes.getResponse().getContentAsString()).path("id").asLong();

        mockMvc.perform(post("/api/group/centres/{id}/size-requests", centre1).with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestedSize\":15,\"reason\":\"Duplicate\"}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("PENDING_SIZE_REQUEST_EXISTS"));

        mockMvc.perform(get("/api/group/centre-size-requests")
                .param("mineOnly", "true")
                .param("status", "PENDING")
                .with(authentication(admin)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content.length()").value(1))
            .andExpect(jsonPath("$.content[0].id").value(reqId));

        mockMvc.perform(post("/api/group/centre-size-requests/{reqId}/approve", reqId)
                .with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"remarks\":\"Approved\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("APPROVED"));

        Integer approveAuditCount = appJdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.audit_log WHERE table_name = 'centre' AND row_id = ? AND action = 'UPDATE' AND reason LIKE 'Size request%'",
            Integer.class, centre1);
        assertThat(approveAuditCount).isEqualTo(1);

        // Reject size request over HTTP on centre2
        MvcResult rejectCreate = mockMvc.perform(post("/api/group/centres/{id}/size-requests", centre2)
                .with(authentication(fullAuth(agent2, DataScope.ALL, Set.of())))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"requestedSize\":8,\"reason\":\"Need room\"}"))
            .andExpect(status().isCreated())
            .andReturn();
        long rejectReqId = objectMapper.readTree(rejectCreate.getResponse().getContentAsString()).path("id").asLong();
        mockMvc.perform(post("/api/group/centre-size-requests/{reqId}/reject", rejectReqId)
                .with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{}"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
            .andExpect(jsonPath("$.errors[0].code").value("REMARKS_REQUIRED"));
        mockMvc.perform(post("/api/group/centre-size-requests/{reqId}/reject", rejectReqId)
                .with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"remarks\":\"Capacity sufficient for now\"}"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.status").value("REJECTED"))
            .andExpect(jsonPath("$.decisionRemarks").value("Capacity sufficient for now"));

        mockMvc.perform(get("/api/group/centres/{id}", centre1).with(authentication(admin)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.maxMembers").value(12));

        // Add member created by admin (agent1) vs member created by agent2 in centre2 vs member in centre1
        Member inCentre1 = saveMember(groupBranch1.getId(), "G01/26-27/00010", "678901234561", MemberStatus.ACTIVE, agent2.getId());
        Member inCentre2 = saveMember(groupBranch1.getId(), "G01/26-27/00011", "789012345675", MemberStatus.ACTIVE, agent2.getId());
        mockMvc.perform(post("/api/group/centres/{id}/members", centre1).with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON).content("{\"memberId\":" + inCentre1.getId() + "}"))
            .andExpect(status().isOk());
        mockMvc.perform(post("/api/group/centres/{id}/members", centre2).with(authentication(admin))
                .contentType(MediaType.APPLICATION_JSON).content("{\"memberId\":" + inCentre2.getId() + "}"))
            .andExpect(status().isOk());

        // OWN-scoped agent1 sees centre1 (held) and inCentre1 (in held centre), not centre2 or inCentre2
        Authentication ownAgent1 = auth(agent1, Set.of(CentrePermissions.VIEW, MemberPermissions.VIEW),
            DataScope.OWN, Set.of(groupBranch1.getId()));

        mockMvc.perform(get("/api/group/centres").with(authentication(ownAgent1)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content.length()").value(1))
            .andExpect(jsonPath("$.content[0].id").value(centre1));

        mockMvc.perform(get("/api/group/members").with(authentication(ownAgent1)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.content.length()").value(1))
            .andExpect(jsonPath("$.content[0].id").value(inCentre1.getId()));
    }

    private JsonNode createCentre(
        Authentication actor, Long branchId, String name, String day, Long agentId, int min, int max
    ) throws Exception {
        MvcResult res = mockMvc.perform(post("/api/group/centres").with(authentication(actor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"branchId":%d,"name":"%s","meetingDay":"%s","agentUserId":%d,"minMembers":%d,"maxMembers":%d}
                    """.formatted(branchId, name, day, agentId, min, max)))
            .andExpect(status().isCreated())
            .andReturn();
        return objectMapper.readTree(res.getResponse().getContentAsString());
    }

    private Member saveMember(Long branchId, String number, String aadhaar, MemberStatus status, Long createdBy) {
        JobActor.set(createdBy);
        try {
            Member m = new Member();
            m.setMemberNumber(number);
            m.setAadhaarNumber(aadhaar);
            m.setFirstName("Member");
            m.setLastName(number);
            m.setDateOfBirth(LocalDate.of(1990, 1, 1));
            m.setPhone("9876543210");
            m.setBranchId(branchId);
            m.setStatus(status);
            if (status != MemberStatus.ACTIVE) {
                m.setStatusReason("Test status");
                m.setStatusChangedAt(LocalDateTime.of(2026, 12, 29, 10, 0));
                m.setStatusChangedBy(createdBy);
            }
            return memberRepository.saveAndFlush(m);
        } finally {
            JobActor.set(SystemUser.ID);
        }
    }

    private void seedActiveGroupLoan(Long memberId, Long branchId, Long centreId) {
        LoanProduct product = loanProductRepository.findAll().stream()
            .filter(p -> p.getLoanType() == LoanType.GROUP)
            .findFirst()
            .orElseThrow();
        long appId = TestGroupApplications.insert(appJdbc, memberId, branchId, product.getId());
        GroupLoanAccount loan = new GroupLoanAccount();
        loan.setApplicationId(appId);
        loan.setLoanNumber("G01/26-27/L001");
        loan.setBorrowerId(memberId);
        loan.setBranchId(branchId);
        loan.setProductId(product.getId());
        loan.setPrincipal(new BigDecimal("10000.00"));
        loan.setInterestRate(new BigDecimal("12.0000"));
        loan.setRateBasis(RateBasis.ANNUAL);
        loan.setInterestMethod(InterestMethod.FLAT);
        loan.setTenureMonths(6);
        loan.setRepaymentFrequency(RepaymentFrequency.WEEKLY);
        loan.setTotalInterest(new BigDecimal("600.00"));
        loan.setTotalReceivable(new BigDecimal("10600.00"));
        loan.setInstalmentAmount(new BigDecimal("410.00"));
        loan.setInstalmentCount(26);
        loan.setDisbursedOn(LocalDate.of(2026, 12, 1));
        loan.setStartDate(LocalDate.of(2026, 12, 8));
        loan.setEndDate(LocalDate.of(2027, 6, 1));
        loan.setStatus(LoanStatus.ACTIVE);
        loan.setStatusChangedAt(LocalDateTime.of(2026, 12, 1, 10, 0));
        groupLoanAccountRepository.saveAndFlush(loan);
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

    private void grantRole(Long userId, Long roleId) {
        UserRole ur = new UserRole();
        ur.setUserId(userId);
        ur.setRoleId(roleId);
        userRoleRepository.saveAndFlush(ur);
    }

    private static Authentication fullAuth(User user, DataScope scope, Set<Long> branches) {
        return auth(user, Set.of(
            CentrePermissions.VIEW, CentrePermissions.CREATE, CentrePermissions.EDIT,
            CentrePermissions.MANAGE_MEMBERS, CentrePermissions.SIZE_REQUEST, CentrePermissions.SIZE_APPROVE,
            MemberPermissions.VIEW
        ), scope, branches);
    }

    private static Authentication auth(User user, Set<String> actions, DataScope scope, Set<Long> branches) {
        Map<String, DataScope> scopes = actions.stream().collect(Collectors.toMap(a -> a, a -> scope));
        AccessClaims claims = new AccessClaims(user.getId(), LoanType.GROUP, branches, scopes);
        return AccessAuthentications.from(claims, "user" + user.getId(), "User " + user.getId());
    }

    private void cleanAll() {
        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        jdbc.update("DELETE FROM sn_group.centre_size_request");
        jdbc.update("DELETE FROM sn_group.centre_member");
        jdbc.update("DELETE FROM sn_group.centre_agent");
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
        jdbc.update("DELETE FROM sn_core.role_permission WHERE role_id > 1");
        jdbc.update("DELETE FROM sn_core.roles WHERE id > 1");
        jdbc.update("DELETE FROM sn_core.users WHERE id > 1");
        jdbc.update("DELETE FROM sn_core.user_login WHERE id > 1");
        jdbc.update("DELETE FROM sn_core.branch");
        jdbc.update("DELETE FROM sn_core.region");
        jdbc.update("DELETE FROM sn_core.state");
    }
}
