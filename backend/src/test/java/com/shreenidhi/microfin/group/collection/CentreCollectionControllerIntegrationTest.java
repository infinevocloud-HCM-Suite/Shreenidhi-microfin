package com.shreenidhi.microfin.group.collection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import com.shreenidhi.microfin.group.applications.TestGroupApplications;
import com.shreenidhi.microfin.group.centres.GroupLoanOwnership;
import com.shreenidhi.microfin.group.centres.domain.Centre;
import com.shreenidhi.microfin.group.centres.domain.CentreAgent;
import com.shreenidhi.microfin.group.centres.domain.CentreAgentRepository;
import com.shreenidhi.microfin.group.centres.domain.CentreMember;
import com.shreenidhi.microfin.group.centres.domain.CentreMemberRepository;
import com.shreenidhi.microfin.group.centres.domain.CentreRepository;
import com.shreenidhi.microfin.group.centres.domain.CentreStatus;
import com.shreenidhi.microfin.group.centres.domain.MeetingDay;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.InstallmentStatus;
import com.shreenidhi.microfin.ledger.domain.InterestMethod;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import com.shreenidhi.microfin.ledger.domain.ReceiptStatus;
import com.shreenidhi.microfin.ledger.domain.RepaymentFrequency;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccount;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanCharge;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanChargeRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanInstallment;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanReceipt;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanReceiptRepository;
import com.shreenidhi.microfin.ledger.posting.CollectionPermissions;
import com.shreenidhi.microfin.ledger.posting.LoanOwnership;
import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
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
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Integration tests I1–I9 for T-53 Group Centre Collection Sheet and GroupLoanOwnership (H4). */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, CentreCollectionControllerIntegrationTest.FixedClockConfig.class})
@ActiveProfiles("test")
class CentreCollectionControllerIntegrationTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock fixedT53Clock() {
            // Wednesday 2026-12-30 IST (FY 26-27) -> MeetingDay.WED matches TODAY
            return Clock.fixed(Instant.parse("2026-12-30T06:00:00Z"), AppTime.IST);
        }
    }

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 30);
    private static final AtomicLong APP_SEQ = new AtomicLong(1);

    @Autowired MockMvc mockMvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired MySQLContainer mysqlContainer;
    @Autowired Clock clock;
    @Autowired StateRepository stateRepository;
    @Autowired RegionRepository regionRepository;
    @Autowired BranchRepository branchRepository;
    @Autowired UserLoginRepository userLoginRepository;
    @Autowired UserRepository userRepository;
    @Autowired UserBranchRepository userBranchRepository;
    @Autowired LoanProductRepository loanProductRepository;
    @Autowired CentreRepository centreRepository;
    @Autowired CentreAgentRepository centreAgentRepository;
    @Autowired CentreMemberRepository centreMemberRepository;
    @Autowired GroupLoanAccountRepository grpAccounts;
    @Autowired GroupLoanInstallmentRepository grpInstallments;
    @Autowired GroupLoanChargeRepository grpCharges;
    @Autowired GroupLoanReceiptRepository grpReceipts;
    @Autowired GroupLoanOwnership groupLoanOwnership;

    private JdbcTemplate jdbc;
    private Branch branch1;
    private Branch branch2;
    private User agent1;
    private User agent2;
    private Long grpProdId;
    private String originalCashLimit;

    @BeforeEach
    void setUp() {
        jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        cleanAll();
        JobActor.set(SystemUser.ID);
        originalCashLimit = jdbc.queryForObject(
            "SELECT setting_value FROM sn_core.app_setting WHERE setting_key = 'cash.limit_per_agent'",
            String.class);
        jdbc.update("UPDATE sn_core.app_setting SET setting_value = '0.00' WHERE setting_key = 'cash.limit_per_agent'");

        State state = new State();
        state.setCode("KA");
        state.setName("Karnataka");
        state = stateRepository.saveAndFlush(state);

        Region region = new Region();
        region.setStateId(state.getId());
        region.setCode("BLR");
        region.setName("Bengaluru");
        region = regionRepository.saveAndFlush(region);

        branch1 = createBranch(region.getId(), "G001", "Group Main", "G1");
        branch2 = createBranch(region.getId(), "G002", "Group North", "G2");

        agent1 = createStaff("t53.a1", "Asha", "Collector", branch1.getId());
        agent2 = createStaff("t53.a2", "Ravi", "Backup", branch1.getId());

        grpProdId = loanProductRepository.findByLoanTypeAndActiveTrueOrderByNameAsc(LoanType.GROUP)
            .getFirst().getId();
    }

    @AfterEach
    void tearDown() {
        JobActor.clear();
        if (originalCashLimit != null) {
            jdbc.update(
                "UPDATE sn_core.app_setting SET setting_value = ? WHERE setting_key = 'cash.limit_per_agent'",
                originalCashLimit);
        }
        if (grpProdId != null) {
            jdbc.update("UPDATE sn_core.loan_product SET backdate_limit_days = 0 WHERE id = ?", grpProdId);
        }
        cleanAll();
    }

    @Test // I1 + I2: V38 permission & menu seeds and 401/403/wrong-workspace guards
    void verifiesV38SeedsAndEndpointSecurity() throws Exception {
        Map<String, Object> perm = jdbc.queryForMap("""
            SELECT p.kind, p.loan_type, p.sort_order, p.scope_applies
              FROM sn_core.permission p
             WHERE p.code = 'collection.centre_sheet.view'
            """);
        assertThat(perm.get("kind")).isEqualTo("SCREEN");
        assertThat(perm.get("loan_type")).isEqualTo("GROUP");
        assertThat(((Number) perm.get("sort_order")).intValue()).isEqualTo(405);
        assertThat(perm.get("scope_applies")).isIn(true, 1, 1L);

        Map<String, Object> menu = jdbc.queryForMap("""
            SELECT m.id, m.kind, m.label_key, m.path, m.icon, m.loan_type, m.sort_order, m.phone_bar_allowed,
                   p.code AS perm_code, g.item_key AS parent_key
              FROM sn_core.menu_item m
              JOIN sn_core.permission p ON p.id = m.permission_id
              JOIN sn_core.menu_item g ON g.id = m.parent_id
             WHERE m.item_key = 'centre-collection'
            """);
        assertThat(menu.get("kind")).isEqualTo("ITEM");
        assertThat(menu.get("parent_key")).isEqualTo("collection");
        assertThat(menu.get("label_key")).isEqualTo("menu.centre-collection");
        assertThat(menu.get("path")).isEqualTo("/app/collection/centre-sheet");
        assertThat(menu.get("icon")).isEqualTo("rupee");
        assertThat(menu.get("loan_type")).isEqualTo("GROUP");
        assertThat(((Number) menu.get("sort_order")).intValue()).isEqualTo(407);
        assertThat(menu.get("phone_bar_allowed")).isIn(false, 0, 0L);
        assertThat(menu.get("perm_code")).isEqualTo("collection.centre_sheet.view");

        Integer pinCount = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_core.role_phone_bar WHERE menu_item_id = ?",
            Integer.class, menu.get("id"));
        assertThat(pinCount).isZero();

        // Anonymous -> 401
        mockMvc.perform(get("/api/group/centre-collections")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/group/centre-collections/1")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/group/centre-collections/1")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"items\":[]}"))
            .andExpect(status().isUnauthorized());

        // Authenticated without required permissions -> 403
        Authentication noPerm = auth(agent1.getId(), LoanType.GROUP, Set.of(branch1.getId()),
            Map.of(CollectionPermissions.COLLECTION_VIEW, DataScope.ALL));
        mockMvc.perform(get("/api/group/centre-collections").with(authentication(noPerm)))
            .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/group/centre-collections/1").with(authentication(noPerm)))
            .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/group/centre-collections/1")
                .with(authentication(noPerm))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"items":[{"loanId":1,"requestId":"req-00000001","amount":100.00,"mode":"CASH"}]}
                    """))
            .andExpect(status().isForbidden());

        // Valid POST payload in BUSINESS workspace -> 403 (GROUP workspace required)
        Authentication bizAuth = auth(agent1.getId(), LoanType.BUSINESS, Set.of(branch1.getId()),
            Map.of(CollectionPermissions.COLLECTION_RECORD, DataScope.ALL));
        mockMvc.perform(post("/api/group/centre-collections/1")
                .with(authentication(bizAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"items":[{"loanId":1,"requestId":"req-00000001","amount":100.00,"mode":"CASH"}]}
                    """))
            .andExpect(status().isForbidden());
    }

    @Test // I3: GroupLoanOwnership wires OWN scope, heldBy, and handoff periods into Collection
    void resolvesGroupLoanOwnershipAndHandoffOnCollection() throws Exception {
        Centre c1 = saveCentre("G1/26-27/C001", "Shakti Kendra", branch1.getId(), MeetingDay.WED, CentreStatus.ACTIVE);
        assignCentre(c1.getId(), agent1.getId(), TODAY.minusDays(10), null);

        Long m1 = TestGroupApplications.insertMember(jdbc, branch1.getId());
        addMember(c1.getId(), m1, true);
        GroupLoanAccount loan1 = createGroupLoan("G01-L001", m1, c1.getId(), branch1.getId(), LoanStatus.ACTIVE);
        saveInst(loan1.getId(), 1, TODAY, "1000.00", "0.00", InstallmentStatus.PENDING);

        Centre c2 = saveCentre("G1/26-27/C002", "Other Kendra", branch1.getId(), MeetingDay.MON, CentreStatus.ACTIVE);
        assignCentre(c2.getId(), agent2.getId(), TODAY.minusDays(5), null);
        Long m2 = TestGroupApplications.insertMember(jdbc, branch1.getId());
        addMember(c2.getId(), m2, true);
        GroupLoanAccount loan2 = createGroupLoan("G01-L002", m2, c2.getId(), branch1.getId(), LoanStatus.ACTIVE);
        saveInst(loan2.getId(), 1, TODAY, "800.00", "0.00", InstallmentStatus.PENDING);

        Authentication agent1Own = auth(agent1.getId(), LoanType.GROUP, Set.of(branch1.getId()),
            Map.of(CollectionPermissions.COLLECTION_VIEW, DataScope.OWN));
        Authentication agent2Own = auth(agent2.getId(), LoanType.GROUP, Set.of(branch1.getId()),
            Map.of(CollectionPermissions.COLLECTION_VIEW, DataScope.OWN));
        Authentication branchAuth = auth(agent1.getId(), LoanType.GROUP, Set.of(branch1.getId()),
            Map.of(CollectionPermissions.COLLECTION_VIEW, DataScope.BRANCH));

        // Before handoff: agent1 OWN sees only loan1, BRANCH heldBy=agent1 returns loan1 with agentName
        mockMvc.perform(get("/api/collection/dues").with(authentication(agent1Own)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1))
            .andExpect(jsonPath("$.content[0].loanNumber").value("G01-L001"))
            .andExpect(jsonPath("$.content[0].agentName").value("Asha Collector"));
        mockMvc.perform(get("/api/collection/summary").param("heldBy", agent1.getId().toString())
                .with(authentication(branchAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.loansDueCount").value(1))
            .andExpect(jsonPath("$.totalDue").value(1000.00));

        // Perform handoff on TODAY: end agent1 on TODAY, start agent2 on TODAY (end_date NULL)
        CentreAgent current = centreAgentRepository.findByCentreIdAndEndDateIsNull(c1.getId()).orElseThrow();
        current.setEndDate(TODAY);
        centreAgentRepository.saveAndFlush(current);
        assignCentre(c1.getId(), agent2.getId(), TODAY, null);

        // Immediately after handoff: agent1 OWN sees 0; agent2 OWN sees both loan1 and loan2
        mockMvc.perform(get("/api/collection/dues").with(authentication(agent1Own)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(0));
        mockMvc.perform(get("/api/collection/dues").with(authentication(agent2Own)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(2));

        // I3: heldPeriods (what CollectionQueryService uses) tracks each agent's own segment
        assertThat(groupLoanOwnership.heldPeriods(agent1.getId(), TODAY.minusDays(5), TODAY))
            .containsExactly(new LoanOwnership.HeldPeriod(loan1.getId(), TODAY.minusDays(5), TODAY.minusDays(1)));
        assertThat(groupLoanOwnership.heldPeriods(agent2.getId(), TODAY.minusDays(5), TODAY))
            .containsExactlyInAnyOrder(
                new LoanOwnership.HeldPeriod(loan1.getId(), TODAY, TODAY),
                new LoanOwnership.HeldPeriod(loan2.getId(), TODAY.minusDays(5), TODAY));

        // U1: holdersOf over more than one 500-id chunk still resolves the real loans
        List<Long> manyIds = new java.util.ArrayList<>();
        for (long i = 1; i <= 1200; i++) {
            manyIds.add(1_000_000L + i);
        }
        manyIds.add(loan1.getId());
        manyIds.add(loan2.getId());
        Map<Long, LoanOwnership.LoanHolder> chunked = groupLoanOwnership.holdersOf(manyIds, TODAY.minusDays(1));
        assertThat(chunked).hasSize(2);
        assertThat(chunked.get(loan1.getId()).agentUserId()).isEqualTo(agent1.getId());
        assertThat(chunked.get(loan2.getId()).agentUserId()).isEqualTo(agent2.getId());

        // Historical holdersBetween reflects both segments cleanly
        List<LoanOwnership.AgentHeldPeriod> periods = groupLoanOwnership.holdersBetween(
            List.of(loan1.getId()), TODAY.minusDays(5), TODAY);
        assertThat(periods).containsExactly(
            new LoanOwnership.AgentHeldPeriod(loan1.getId(), agent1.getId(), "Asha Collector", TODAY.minusDays(5), TODAY.minusDays(1)),
            new LoanOwnership.AgentHeldPeriod(loan1.getId(), agent2.getId(), "Ravi Backup", TODAY, TODAY)
        );
    }

    @Test // I4 + I5: centre list filters/scopes and sheet detail leader/waivers/paid-today/scope 404
    void listsScopedCentresAndLoadsCentreSheetWithLeaderAndDues() throws Exception {
        Centre wedCentre = saveCentre("G1/26-27/C010", "Wednesday Pragati", branch1.getId(), MeetingDay.WED, CentreStatus.ACTIVE);
        Centre dailyCentre = saveCentre("G1/26-27/C011", "Daily Vikas", branch1.getId(), MeetingDay.DAILY, CentreStatus.ACTIVE);
        Centre monForeign = saveCentre("G2/26-27/C020", "Mysuru Monday", branch2.getId(), MeetingDay.MON, CentreStatus.ACTIVE);
        Centre inactiveEmpty = saveCentre("G1/26-27/C012", "Dormant Empty", branch1.getId(), MeetingDay.WED, CentreStatus.INACTIVE);
        Centre inactiveWithLoan = saveCentre("G1/26-27/C013", "Paused Collecting", branch1.getId(), MeetingDay.WED, CentreStatus.INACTIVE);

        assignCentre(wedCentre.getId(), agent1.getId(), TODAY.minusDays(20), null);
        assignCentre(dailyCentre.getId(), agent2.getId(), TODAY.minusDays(20), null);
        assignCentre(monForeign.getId(), agent2.getId(), TODAY.minusDays(20), null);
        assignCentre(inactiveWithLoan.getId(), agent1.getId(), TODAY.minusDays(20), null);

        Long mLeader = TestGroupApplications.insertMember(jdbc, branch1.getId());
        Long mMember = TestGroupApplications.insertMember(jdbc, branch1.getId());
        Long mClosedToday = TestGroupApplications.insertMember(jdbc, branch1.getId());
        Long mPaused = TestGroupApplications.insertMember(jdbc, branch1.getId());
        addMember(wedCentre.getId(), mLeader, true);
        addMember(wedCentre.getId(), mMember, false);
        addMember(wedCentre.getId(), mClosedToday, false);
        addMember(inactiveWithLoan.getId(), mPaused, true);

        // Non-leader with overdue + open penalty
        GroupLoanAccount loanMember = createGroupLoan("G01-M100", mMember, wedCentre.getId(), branch1.getId(), LoanStatus.OVERDUE);
        saveInst(loanMember.getId(), 1, TODAY.minusDays(7), "500.00", "0.00", InstallmentStatus.OVERDUE);
        saveCharge(loanMember.getId(), ChargeType.PENALTY, "40.00", TODAY.minusDays(1), null);

        // Leader with due today + fully waived penalty
        GroupLoanAccount loanLeader = createGroupLoan("G01-L100", mLeader, wedCentre.getId(), branch1.getId(), LoanStatus.ACTIVE);
        saveInst(loanLeader.getId(), 1, TODAY, "600.00", "0.00", InstallmentStatus.PENDING);
        GroupLoanCharge waived = saveCharge(loanLeader.getId(), ChargeType.PENALTY, "30.00", TODAY.minusDays(1), null);
        saveCharge(loanLeader.getId(), ChargeType.WAIVER, "-30.00", TODAY, waived.getId());

        // Loan closed today with posted receipt -> still shown as PAID_TODAY with zero due
        GroupLoanAccount loanClosed = createGroupLoan("G01-C100", mClosedToday, wedCentre.getId(), branch1.getId(), LoanStatus.CLOSED);
        saveInst(loanClosed.getId(), 1, TODAY, "400.00", "400.00", InstallmentStatus.PAID);
        saveReceipt(loanClosed.getId(), "GRCP-C1", "400.00", TODAY, PaymentMode.CASH, agent1.getId(), null);

        // Open loan keeping INACTIVE centre visible
        GroupLoanAccount loanPaused = createGroupLoan("G01-P100", mPaused, inactiveWithLoan.getId(), branch1.getId(), LoanStatus.ACTIVE);
        saveInst(loanPaused.getId(), 1, TODAY, "300.00", "0.00", InstallmentStatus.PENDING);

        Authentication allAuth = auth(agent1.getId(), LoanType.GROUP, Set.of(branch1.getId(), branch2.getId()),
            Map.of(CentreCollectionPermissions.VIEW, DataScope.ALL));
        Authentication branch1Auth = auth(agent1.getId(), LoanType.GROUP, Set.of(branch1.getId()),
            Map.of(CentreCollectionPermissions.VIEW, DataScope.BRANCH));
        Authentication own1Auth = auth(agent1.getId(), LoanType.GROUP, Set.of(branch1.getId()),
            Map.of(CentreCollectionPermissions.VIEW, DataScope.OWN));

        // ALL lists ACTIVE + INACTIVE-with-open-loan (excludes Dormant Empty)
        mockMvc.perform(get("/api/group/centre-collections").with(authentication(allAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(4))
            .andExpect(jsonPath("$.content[?(@.centreNumber=='G1/26-27/C010')].totalDue").value(1140.0))
            .andExpect(jsonPath("$.content[?(@.centreNumber=='G1/26-27/C010')].collectedToday").value(400.0))
            .andExpect(jsonPath("$.content[?(@.centreNumber=='G1/26-27/C010')].openLoanCount").value(2))
            .andExpect(jsonPath("$.content[?(@.centreNumber=='G1/26-27/C010')].dueLoanCount").value(3));

        // meetingDay=TODAY returns WED and DAILY centres in BRANCH scope; foreign branch -> 403
        mockMvc.perform(get("/api/group/centre-collections").param("meetingDay", "TODAY")
                .with(authentication(branch1Auth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(3));
        mockMvc.perform(get("/api/group/centre-collections").param("branchId", branch2.getId().toString())
                .with(authentication(branch1Auth)))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("SCOPE_NOT_ALLOWED"));

        // Invalid filter q length -> 400 INVALID_FILTER
        mockMvc.perform(get("/api/group/centre-collections").param("q", "a").with(authentication(allAuth)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("INVALID_FILTER"));

        // OWN sees only agent1 centres; requesting agent2's centre returns 404
        mockMvc.perform(get("/api/group/centre-collections").param("q", "Pragati")
                .with(authentication(own1Auth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.totalElements").value(1));
        mockMvc.perform(get("/api/group/centre-collections/{id}", dailyCentre.getId())
                .with(authentication(own1Auth)))
            .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/group/centre-collections/{id}", monForeign.getId())
                .with(authentication(branch1Auth)))
            .andExpect(status().isNotFound());

        // Sheet detail orders Leader first, waived penalty = 0, closed today = PAID_TODAY
        MvcResult sheetRes = mockMvc.perform(get("/api/group/centre-collections/{id}", wedCentre.getId())
                .with(authentication(own1Auth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.centreNumber").value("G1/26-27/C010"))
            .andExpect(jsonPath("$.activeMemberCount").value(3))
            .andExpect(jsonPath("$.openLoanCount").value(2))
            .andExpect(jsonPath("$.loansDueCount").value(3))
            .andExpect(jsonPath("$.loansCollectedTodayCount").value(1))
            .andExpect(jsonPath("$.loansPendingCount").value(2))
            .andExpect(jsonPath("$.totalDue").value(1140.00))
            .andExpect(jsonPath("$.collectedToday").value(400.00))
            .andExpect(jsonPath("$.rows[0].loanNumber").value("G01-L100"))
            .andExpect(jsonPath("$.rows[0].leader").value(true))
            .andExpect(jsonPath("$.rows[0].penaltyDue").value(0.0))
            .andExpect(jsonPath("$.rows[?(@.loanNumber=='G01-C100')].collectionStatus").value("PAID_TODAY"))
            .andReturn();

        // Exact parity check against single-loan /api/loans/{id}/dues
        Authentication duesAuth = auth(agent1.getId(), LoanType.GROUP, Set.of(branch1.getId()),
            Map.of(CollectionPermissions.COLLECTION_RECORD, DataScope.ALL));
        JsonNode sheetJson = objectMapper.readTree(sheetRes.getResponse().getContentAsString());
        for (JsonNode r : sheetJson.get("rows")) {
            if (!"CLOSED".equals(r.get("loanStatus").asText())) {
                MvcResult single = mockMvc.perform(get("/api/loans/{id}/dues", r.get("loanId").asLong())
                        .with(authentication(duesAuth)))
                    .andExpect(status().isOk())
                    .andReturn();
                JsonNode singleJson = objectMapper.readTree(single.getResponse().getContentAsString());
                assertThat(r.get("totalDue").decimalValue())
                    .isEqualByComparingTo(singleJson.get("totalDue").decimalValue());
            }
        }
        assertThat(inactiveEmpty.getStatus()).isEqualTo(CentreStatus.INACTIVE);
    }

    @Test // I6 + I8 + I9: atomic bulk collect in descending loanId order, mixed modes, emiOnly, idempotency, permissions
    void postsBulkCollectionAndSupportsIdempotentReplayAndBackdatePermissions() throws Exception {
        Centre centre = saveCentre("G1/26-27/C030", "Bulk Pragati", branch1.getId(), MeetingDay.WED, CentreStatus.ACTIVE);
        assignCentre(centre.getId(), agent1.getId(), TODAY.minusDays(15), null);

        Long m1 = TestGroupApplications.insertMember(jdbc, branch1.getId());
        Long m2 = TestGroupApplications.insertMember(jdbc, branch1.getId());
        addMember(centre.getId(), m1, true);
        addMember(centre.getId(), m2, false);

        GroupLoanAccount loanA = createGroupLoan("G01-B01", m1, centre.getId(), branch1.getId(), LoanStatus.ACTIVE);
        saveInst(loanA.getId(), 1, TODAY, "500.00", "0.00", InstallmentStatus.PENDING);
        // A future instalment keeps the loan open after today's full payment (a loan with nothing left is
        // closed by the status listener, and a replay against a CLOSED loan is LOAN_NOT_OPEN, KNOWN_GAPS 74).
        saveInst(loanA.getId(), 2, TODAY.plusDays(7), "500.00", "0.00", InstallmentStatus.PENDING);

        GroupLoanAccount loanB = createGroupLoan("G01-B02", m2, centre.getId(), branch1.getId(), LoanStatus.OVERDUE);
        saveInst(loanB.getId(), 1, TODAY.minusDays(7), "600.00", "0.00", InstallmentStatus.OVERDUE);
        saveInst(loanB.getId(), 2, TODAY.plusDays(7), "600.00", "0.00", InstallmentStatus.PENDING);
        saveCharge(loanB.getId(), ChargeType.PENALTY, "50.00", TODAY.minusDays(1), null);

        // Send items with loanB (higher id) first + mixed UPI/CASH + emiOnly on loanB
        String body = """
            {
              "items": [
                {"loanId": %d, "requestId": "req-t53-bulk-0001", "amount": 600.00, "mode": "UPI", "reference": "UTR-BULK-1", "emiOnly": true},
                {"loanId": %d, "requestId": "req-t53-bulk-0002", "amount": 500.00, "mode": "CASH"}
              ]
            }
            """.formatted(loanB.getId(), loanA.getId());

        // Missing collection.emi_only -> 403 and full rollback
        Authentication noEmiOnly = auth(agent1.getId(), LoanType.GROUP, Set.of(branch1.getId()),
            Map.of(CollectionPermissions.COLLECTION_RECORD, DataScope.ALL));
        mockMvc.perform(post("/api/group/centre-collections/{id}", centre.getId())
                .with(authentication(noEmiOnly))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.loanId").value(loanB.getId()));
        assertThat(grpReceipts.count()).isZero();

        Authentication fullCollector = auth(agent1.getId(), LoanType.GROUP, Set.of(branch1.getId()),
            Map.of(
                CentreCollectionPermissions.VIEW, DataScope.OWN,
                CollectionPermissions.COLLECTION_RECORD, DataScope.OWN,
                CollectionPermissions.COLLECTION_EMI_ONLY, DataScope.OWN,
                CollectionPermissions.COLLECTION_BACKDATE, DataScope.OWN,
                CollectionPermissions.COLLECTION_RECORD_FOR_OTHER, DataScope.OWN
            ));

        // First post -> 201 Created, preserves caller item order [loanB, loanA]
        mockMvc.perform(post("/api/group/centre-collections/{id}", centre.getId())
                .with(authentication(fullCollector))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.centreId").value(centre.getId()))
            .andExpect(jsonPath("$.collectedCount").value(2))
            .andExpect(jsonPath("$.totalCollectedAmount").value(1100.00))
            .andExpect(jsonPath("$.replayed").value(false))
            .andExpect(jsonPath("$.receipts[0].loanId").value(loanB.getId()))
            .andExpect(jsonPath("$.receipts[0].penaltyApplied").value(0.00))
            .andExpect(jsonPath("$.receipts[0].principalApplied").value(600.00))
            .andExpect(jsonPath("$.receipts[1].loanId").value(loanA.getId()))
            .andExpect(jsonPath("$.receipts[1].mode").value("CASH"));

        // Balanced journal entries created in sn_group
        List<Map<String, Object>> imbalances = jdbc.queryForList("""
            SELECT je.id
              FROM sn_group.journal_entry je
              JOIN sn_group.journal_line jl ON jl.entry_id = je.id
             GROUP BY je.id
            HAVING SUM(CASE WHEN jl.direction = 'DEBIT' THEN jl.amount ELSE 0 END)
                <> SUM(CASE WHEN jl.direction = 'CREDIT' THEN jl.amount ELSE 0 END)
            """);
        assertThat(imbalances).isEmpty();
        assertThat(grpReceipts.count()).isEqualTo(2);

        // I6: instalments updated, penalty charge untouched by the emiOnly row, loans still open
        assertThat(jdbc.queryForObject(
            "SELECT paid_amount FROM sn_group.loan_installment WHERE loan_id = ? AND seq_no = 1",
            BigDecimal.class, loanA.getId())).isEqualByComparingTo("500.00");
        assertThat(jdbc.queryForObject(
            "SELECT status FROM sn_group.loan_installment WHERE loan_id = ? AND seq_no = 1",
            String.class, loanA.getId())).isEqualTo("PAID");
        assertThat(jdbc.queryForObject(
            "SELECT paid_amount FROM sn_group.loan_installment WHERE loan_id = ? AND seq_no = 1",
            BigDecimal.class, loanB.getId())).isEqualByComparingTo("600.00");
        assertThat(jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_group.loan_allocation al JOIN sn_group.loan_receipt r ON r.id = al.receipt_id "
                + "WHERE r.loan_id = ? AND al.kind = 'PENALTY' AND al.amount > 0",
            Integer.class, loanB.getId())).isZero();
        assertThat(grpAccounts.findById(loanA.getId()).orElseThrow().getStatus()).isIn(LoanStatus.ACTIVE, LoanStatus.OVERDUE);

        // I6: sheet header reflects the posted batch
        mockMvc.perform(get("/api/group/centre-collections/{id}", centre.getId()).with(authentication(fullCollector)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.collectedToday").value(1100.00))
            .andExpect(jsonPath("$.loansCollectedTodayCount").value(2))
            .andExpect(jsonPath("$.penaltyDue").value(50.00));

        // I8: Idempotent replay -> 200 OK, replayed = true, no duplicate receipts
        mockMvc.perform(post("/api/group/centre-collections/{id}", centre.getId())
                .with(authentication(fullCollector))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.replayed").value(true))
            .andExpect(jsonPath("$.collectedCount").value(2));
        assertThat(grpReceipts.count()).isEqualTo(2);

        // I8: Mutated replay -> 409 REQUEST_ID_REUSED
        String mutatedBody = """
            {
              "items": [
                {"loanId": %d, "requestId": "req-t53-bulk-0001", "amount": 550.00, "mode": "UPI", "reference": "UTR-BULK-1", "emiOnly": true}
              ]
            }
            """.formatted(loanB.getId());
        mockMvc.perform(post("/api/group/centre-collections/{id}", centre.getId())
                .with(authentication(fullCollector))
                .contentType(MediaType.APPLICATION_JSON)
                .content(mutatedBody))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("REQUEST_ID_REUSED"))
            .andExpect(jsonPath("$.loanId").value(loanB.getId()));

        // I9: Backdated receipt & collectedBy for another agent
        Long m3 = TestGroupApplications.insertMember(jdbc, branch1.getId());
        addMember(centre.getId(), m3, false);
        GroupLoanAccount loanC = createGroupLoan("G01-B03", m3, centre.getId(), branch1.getId(), LoanStatus.ACTIVE);
        saveInst(loanC.getId(), 1, TODAY.minusDays(1), "400.00", "0.00", InstallmentStatus.PENDING);
        // The seeded group product allows no back-dating; a 1-day receipt needs a product limit of at least 1 day
        jdbc.update("UPDATE sn_core.loan_product SET backdate_limit_days = 7 WHERE id = ?", grpProdId);

        String backdateBody = """
            {
              "receiptDate": "%s",
              "reason": "Collected during yesterday centre visit",
              "collectedBy": %d,
              "items": [
                {"loanId": %d, "requestId": "req-t53-backdate-1", "amount": 400.00, "mode": "CASH"}
              ]
            }
            """.formatted(TODAY.minusDays(1), agent2.getId(), loanC.getId());

        mockMvc.perform(post("/api/group/centre-collections/{id}", centre.getId())
                .with(authentication(noEmiOnly))
                .contentType(MediaType.APPLICATION_JSON)
                .content(backdateBody))
            .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/group/centre-collections/{id}", centre.getId())
                .with(authentication(fullCollector))
                .contentType(MediaType.APPLICATION_JSON)
                .content(backdateBody))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.receipts[0].receiptDate").value(TODAY.minusDays(1).toString()))
            .andExpect(jsonPath("$.receipts[0].collectedBy").value(agent2.getId()));
    }

    @Test // I7: Atomic rollback across AMOUNT_EXCEEDS_DUE, CASH_LIMIT_EXCEEDED, and LOAN_NOT_IN_CENTRE
    void rollsBackEntireBatchWhenAnyLoanFails() throws Exception {
        Centre c1 = saveCentre("G1/26-27/C040", "Atomic One", branch1.getId(), MeetingDay.WED, CentreStatus.ACTIVE);
        Centre c2 = saveCentre("G1/26-27/C041", "Atomic Two", branch1.getId(), MeetingDay.THU, CentreStatus.ACTIVE);
        assignCentre(c1.getId(), agent1.getId(), TODAY.minusDays(10), null);
        assignCentre(c2.getId(), agent1.getId(), TODAY.minusDays(10), null);

        Long m1 = TestGroupApplications.insertMember(jdbc, branch1.getId());
        Long m2 = TestGroupApplications.insertMember(jdbc, branch1.getId());
        Long m3 = TestGroupApplications.insertMember(jdbc, branch1.getId());
        addMember(c1.getId(), m1, true);
        addMember(c1.getId(), m2, false);
        addMember(c2.getId(), m3, true);

        GroupLoanAccount loan1 = createGroupLoan("G01-R01", m1, c1.getId(), branch1.getId(), LoanStatus.ACTIVE);
        saveInst(loan1.getId(), 1, TODAY, "300.00", "0.00", InstallmentStatus.PENDING);

        GroupLoanAccount loan2 = createGroupLoan("G01-R02", m2, c1.getId(), branch1.getId(), LoanStatus.ACTIVE);
        saveInst(loan2.getId(), 1, TODAY, "300.00", "0.00", InstallmentStatus.PENDING);

        GroupLoanAccount otherCentreLoan = createGroupLoan("G01-R03", m3, c2.getId(), branch1.getId(), LoanStatus.ACTIVE);
        saveInst(otherCentreLoan.getId(), 1, TODAY, "300.00", "0.00", InstallmentStatus.PENDING);

        Authentication collector = auth(agent1.getId(), LoanType.GROUP, Set.of(branch1.getId()),
            Map.of(CollectionPermissions.COLLECTION_RECORD, DataScope.ALL));

        // 1. Row 2 AMOUNT_EXCEEDS_DUE rolls back Row 1 and leaves zero receipts/journals/sequences
        String exceedsDue = """
            {
              "items": [
                {"loanId": %d, "requestId": "req-t53-rb-0001", "amount": 300.00, "mode": "CASH"},
                {"loanId": %d, "requestId": "req-t53-rb-0002", "amount": 999.00, "mode": "CASH"}
              ]
            }
            """.formatted(loan1.getId(), loan2.getId());
        mockMvc.perform(post("/api/group/centre-collections/{id}", c1.getId())
                .with(authentication(collector))
                .contentType(MediaType.APPLICATION_JSON)
                .content(exceedsDue))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("AMOUNT_EXCEEDS_DUE"))
            .andExpect(jsonPath("$.loanId").value(loan2.getId()))
            .andExpect(jsonPath("$.loanNumber").value("G01-R02"));

        assertThat(grpReceipts.count()).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sn_group.journal_entry", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sn_core.number_sequence", Integer.class)).isZero();

        // 2. Cumulative CASH_LIMIT_EXCEEDED on Row 2 rolls back Row 1 cleanly
        jdbc.update("UPDATE sn_core.app_setting SET setting_value = '500.00' WHERE setting_key = 'cash.limit_per_agent'");
        String cashLimit = """
            {
              "items": [
                {"loanId": %d, "requestId": "req-t53-cl-0001", "amount": 300.00, "mode": "CASH"},
                {"loanId": %d, "requestId": "req-t53-cl-0002", "amount": 300.00, "mode": "CASH"}
              ]
            }
            """.formatted(loan1.getId(), loan2.getId());
        mockMvc.perform(post("/api/group/centre-collections/{id}", c1.getId())
                .with(authentication(collector))
                .contentType(MediaType.APPLICATION_JSON)
                .content(cashLimit))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("CASH_LIMIT_EXCEEDED"))
            .andExpect(jsonPath("$.loanId").value(loan2.getId()))
            .andExpect(jsonPath("$.loanNumber").value("G01-R02"));

        assertThat(grpReceipts.count()).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sn_group.journal_entry", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sn_core.number_sequence", Integer.class)).isZero();

        // 3. Loan belonging to another centre -> 400 LOAN_NOT_IN_CENTRE
        String wrongCentre = """
            {
              "items": [
                {"loanId": %d, "requestId": "req-t53-wc-0001", "amount": 300.00, "mode": "CASH"},
                {"loanId": %d, "requestId": "req-t53-wc-0002", "amount": 300.00, "mode": "CASH"}
              ]
            }
            """.formatted(loan1.getId(), otherCentreLoan.getId());
        mockMvc.perform(post("/api/group/centre-collections/{id}", c1.getId())
                .with(authentication(collector))
                .contentType(MediaType.APPLICATION_JSON)
                .content(wrongCentre))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("LOAN_NOT_IN_CENTRE"))
            .andExpect(jsonPath("$.loanId").value(otherCentreLoan.getId()))
            .andExpect(jsonPath("$.loanNumber").value("G01-R03"));

        assertThat(grpReceipts.count()).isZero();
    }

    private Branch createBranch(Long regionId, String code, String name, String receiptPrefix) {
        Branch b = new Branch();
        b.setRegionId(regionId);
        b.setCode(code);
        b.setName(name);
        b.setLoanType(RoleLoanType.GROUP);
        b.setReceiptPrefix(receiptPrefix);
        return branchRepository.saveAndFlush(b);
    }

    private User createStaff(String username, String first, String last, Long branchId) {
        UserLogin login = new UserLogin();
        login.setUsername(username);
        login.setPasswordHash("$2a$10$dummyhashfordevtestingonly00000000000000000000000000");
        login.setMustResetPassword(false);
        login.setActive(true);
        login = userLoginRepository.saveAndFlush(login);

        User user = new User();
        user.setLoginId(login.getId());
        user.setFirstName(first);
        user.setLastName(last);
        user.setActive(true);
        user = userRepository.saveAndFlush(user);

        UserBranch ub = new UserBranch();
        ub.setUserId(user.getId());
        ub.setBranchId(branchId);
        ub.setPrimaryBranch(true);
        userBranchRepository.saveAndFlush(ub);
        return user;
    }

    private Centre saveCentre(
        String centreNumber, String name, Long branchId, MeetingDay day, CentreStatus status
    ) {
        Centre c = new Centre();
        c.setCentreNumber(centreNumber);
        c.setName(name);
        c.setBranchId(branchId);
        c.setMeetingDay(day);
        c.setMeetingTime(LocalTime.of(9, 30));
        c.setMeetingPlace("Community Hall");
        c.setMinMembers(1);
        c.setMaxMembers(10);
        c.setStatus(status);
        return centreRepository.saveAndFlush(c);
    }

    private void assignCentre(Long centreId, Long agentId, LocalDate start, LocalDate end) {
        CentreAgent ca = new CentreAgent();
        ca.setCentreId(centreId);
        ca.setAgentUserId(agentId);
        ca.setStartDate(start);
        ca.setEndDate(end);
        ca.setReason("Assigned for test");
        centreAgentRepository.saveAndFlush(ca);
    }

    private void addMember(Long centreId, Long memberId, boolean leader) {
        CentreMember cm = new CentreMember();
        cm.setCentreId(centreId);
        cm.setMemberId(memberId);
        cm.setLeader(leader);
        cm.setJoinedOn(TODAY.minusDays(30));
        centreMemberRepository.saveAndFlush(cm);
    }

    private GroupLoanAccount createGroupLoan(
        String loanNumber, Long memberId, Long centreId, Long branchId, LoanStatus status
    ) {
        String appNumber = String.format("G01/26-27/T53A%04d", APP_SEQ.getAndIncrement());
        KeyHolder appKey = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                "INSERT INTO sn_group.member_loan_application "
                    + "(application_number, member_id, centre_id, branch_id, product_id, "
                    + "requested_amount, sanctioned_amount, interest_rate, rate_basis, interest_method, "
                    + "repayment_frequency, tenure_months, current_stage, stage_status, status, "
                    + "applied_on, created_at, created_by) "
                    + "VALUES (?, ?, ?, ?, ?, 5000.00, 5000.00, 1.5000, 'MONTHLY', 'FLAT', "
                    + "'WEEKLY', 6, 'DISBURSEMENT', 'DONE', 'DISBURSED', ?, ?, 1)",
                Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, appNumber);
            ps.setLong(2, memberId);
            ps.setLong(3, centreId);
            ps.setLong(4, branchId);
            ps.setLong(5, grpProdId);
            ps.setObject(6, TODAY.minusDays(30));
            ps.setTimestamp(7, Timestamp.from(Instant.parse("2026-12-01T09:00:00Z")));
            return ps;
        }, appKey);
        long appId = appKey.getKey().longValue();

        GroupLoanAccount loan = new GroupLoanAccount();
        loan.setApplicationId(appId);
        loan.setLoanNumber(loanNumber);
        loan.setBorrowerId(memberId);
        loan.setBranchId(branchId);
        loan.setProductId(grpProdId);
        loan.setPrincipal(new BigDecimal("5000.00"));
        loan.setInterestRate(new BigDecimal("1.5000"));
        loan.setRateBasis(RateBasis.MONTHLY);
        loan.setInterestMethod(InterestMethod.FLAT);
        loan.setTenureMonths(6);
        loan.setRepaymentFrequency(RepaymentFrequency.WEEKLY);
        loan.setTotalInterest(BigDecimal.ZERO);
        loan.setTotalReceivable(new BigDecimal("5000.00"));
        loan.setInstalmentAmount(new BigDecimal("500.00"));
        loan.setInstalmentCount(10);
        loan.setDisbursedOn(TODAY.minusDays(30));
        loan.setStartDate(TODAY.minusDays(7));
        loan.setEndDate(TODAY.plusDays(60));
        loan.setStatus(status);
        loan.setStatusChangedAt(LocalDateTime.of(TODAY, LocalTime.NOON));
        loan.setCachedOutstanding(status == LoanStatus.CLOSED ? BigDecimal.ZERO : new BigDecimal("5000.00"));
        return grpAccounts.saveAndFlush(loan);
    }

    private GroupLoanInstallment saveInst(
        Long loanId, int seqNo, LocalDate dueDate, String due, String paid, InstallmentStatus status
    ) {
        GroupLoanInstallment i = new GroupLoanInstallment();
        i.setLoanId(loanId);
        i.setSeqNo(seqNo);
        i.setDueDate(dueDate);
        i.setPrincipalDue(new BigDecimal(due));
        i.setInterestDue(BigDecimal.ZERO);
        i.setAmountDue(new BigDecimal(due));
        i.setPaidAmount(new BigDecimal(paid));
        i.setStatus(status);
        return grpInstallments.saveAndFlush(i);
    }

    private GroupLoanCharge saveCharge(Long loanId, ChargeType type, String amt, LocalDate on, Long revId) {
        GroupLoanCharge c = new GroupLoanCharge();
        c.setLoanId(loanId);
        c.setChargeType(type);
        c.setAmount(new BigDecimal(amt));
        c.setChargedOn(on);
        c.setReversesChargeId(revId);
        return grpCharges.saveAndFlush(c);
    }

    private GroupLoanReceipt saveReceipt(
        Long loanId, String num, String amt, LocalDate on, PaymentMode mode, Long collector, Long revId
    ) {
        GroupLoanReceipt r = new GroupLoanReceipt();
        r.setLoanId(loanId);
        r.setReceiptNumber(num);
        r.setRequestId("req-" + num);
        r.setReceiptDate(on);
        r.setRecordedAt(LocalDateTime.of(on, LocalTime.NOON));
        r.setAmount(new BigDecimal(amt));
        r.setMode(mode);
        r.setStatus(ReceiptStatus.POSTED);
        r.setCollectedBy(collector);
        r.setRecordedBy(collector);
        r.setReversesReceiptId(revId);
        r.setOutstandingAfter(BigDecimal.ZERO);
        r.setInstalmentDueAfter(BigDecimal.ZERO);
        r.setChargesDueAfter(BigDecimal.ZERO);
        return grpReceipts.saveAndFlush(r);
    }

    private void cleanAll() {
        jdbc.update("DELETE FROM sn_business.agent_loan_assignment");
        for (String schema : List.of("sn_business", "sn_group")) {
            jdbc.update("DELETE FROM " + schema + ".foreclosure");
            jdbc.update("DELETE FROM " + schema + ".receipt_reversal_request");
            jdbc.update("DELETE FROM " + schema + ".journal_line");
            jdbc.update("DELETE FROM " + schema + ".journal_entry WHERE reversal_of_entry_id IS NOT NULL");
            jdbc.update("DELETE FROM " + schema + ".journal_entry");
            jdbc.update("DELETE FROM " + schema + ".loan_allocation");
            jdbc.update("DELETE FROM " + schema + ".loan_receipt WHERE reverses_receipt_id IS NOT NULL");
            jdbc.update("DELETE FROM " + schema + ".loan_receipt");
            jdbc.update("DELETE FROM " + schema + ".cash_handover");
            jdbc.update("DELETE FROM " + schema + ".loan_charge WHERE reverses_charge_id IS NOT NULL");
            jdbc.update("DELETE FROM " + schema + ".loan_charge");
            jdbc.update("DELETE FROM " + schema + ".loan_installment");
            jdbc.update("DELETE FROM " + schema + ".loan_status_history");
            jdbc.update("DELETE FROM " + schema + ".loan_account");
        }
        jdbc.update("DELETE FROM sn_group.member_loan_application");
        jdbc.update("DELETE FROM sn_group.centre_size_request");
        jdbc.update("DELETE FROM sn_group.centre_member");
        jdbc.update("DELETE FROM sn_group.centre_agent");
        jdbc.update("DELETE FROM sn_group.centre");
        jdbc.update("DELETE FROM sn_group.member_file");
        jdbc.update("DELETE FROM sn_group.nominee");
        jdbc.update("DELETE FROM sn_group.member");
        jdbc.update("DELETE FROM sn_business.application_file");
        jdbc.update("DELETE FROM sn_business.guarantor_lock");
        jdbc.update("DELETE FROM sn_business.guarantor");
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

    private static Authentication auth(
        Long userId, LoanType loanType, Set<Long> branches, Map<String, DataScope> grants
    ) {
        return AccessAuthentications.from(
            new AccessClaims(userId, loanType, branches, grants), "t53user", "T53 User");
    }
}
