package com.shreenidhi.microfin.ledger.penalty;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.business.applications.TestBusinessApplications;
import com.shreenidhi.microfin.business.customers.TestCustomers;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.AccessAuthentications;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.accounts.ChartOfAccounts;
import com.shreenidhi.microfin.core.accounts.api.AccountCode;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.audit.domain.AuditLog;
import com.shreenidhi.microfin.core.audit.domain.AuditLogRepository;
import com.shreenidhi.microfin.core.identity.domain.Permission;
import com.shreenidhi.microfin.core.identity.domain.PermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.Role;
import com.shreenidhi.microfin.core.identity.domain.RolePermission;
import com.shreenidhi.microfin.core.identity.domain.RolePermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.RoleRepository;
import com.shreenidhi.microfin.core.identity.domain.User;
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
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.Direction;
import com.shreenidhi.microfin.ledger.domain.InstallmentStatus;
import com.shreenidhi.microfin.ledger.domain.InterestMethod;
import com.shreenidhi.microfin.ledger.domain.JournalEntryType;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import com.shreenidhi.microfin.ledger.domain.RepaymentFrequency;
import com.shreenidhi.microfin.ledger.domain.business.BusinessJournalEntry;
import com.shreenidhi.microfin.ledger.domain.business.BusinessJournalEntryRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessJournalLine;
import com.shreenidhi.microfin.ledger.domain.business.BusinessJournalLineRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanCharge;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanChargeRepository;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallment;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.posting.CollectionPermissions;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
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
import org.testcontainers.mysql.MySQLContainer;

/** Integration tests I6–I10 for {@link com.shreenidhi.microfin.ledger.penalty.api.PenaltyController}. */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, PenaltyControllerIntegrationTest.FixedClockConfig.class})
@ActiveProfiles("test")
class PenaltyControllerIntegrationTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedClockConfig {
        @Bean
        @Primary
        Clock fixedPenaltyControllerClock() {
            return Clock.fixed(Instant.parse("2026-02-01T05:00:00Z"), AppTime.IST);
        }
    }

    @Autowired MockMvc mockMvc;
    @Autowired MySQLContainer mysqlContainer;
    @Autowired JdbcTemplate jdbc;
    @Autowired StateRepository stateRepository;
    @Autowired RegionRepository regionRepository;
    @Autowired BranchRepository branchRepository;
    @Autowired LoanProductRepository loanProductRepository;
    @Autowired BusinessLoanAccountRepository businessAccounts;
    @Autowired BusinessLoanInstallmentRepository businessInstallments;
    @Autowired BusinessLoanChargeRepository businessCharges;
    @Autowired BusinessJournalEntryRepository businessJournalEntries;
    @Autowired BusinessJournalLineRepository businessJournalLines;
    @Autowired ChartOfAccounts chartOfAccounts;
    @Autowired AuditLogRepository auditLogRepository;
    @Autowired PermissionRepository permissionRepository;
    @Autowired RoleRepository roleRepository;
    @Autowired RolePermissionRepository rolePermissionRepository;
    @Autowired UserRepository userRepository;
    @Autowired UserLoginRepository userLoginRepository;
    @Autowired UserRoleRepository userRoleRepository;

    private Branch branch;
    private Branch otherBranch;
    private Long productId;
    private BusinessLoanAccount loan;
    private BusinessLoanCharge penaltyCharge;
    private BusinessLoanCharge waivedCharge;
    private User staffUser;
    private Role customRole;

    @BeforeEach
    void setUp() {
        cleanAll();
        JobActor.set(SystemUser.ID);
        try {
            branch = ensureBranch("KA", "BLR", "BR01");
            otherBranch = ensureBranch("KA", "BLR", "BR02");
        LoanProduct product = loanProductRepository.findAll().stream()
            .filter(p -> p.getLoanType() == LoanType.BUSINESS && p.isActive())
            .findFirst().orElseThrow();
        productId = product.getId();

        long borrowerId = TestCustomers.insert(jdbc, branch.getId());
        loan = new BusinessLoanAccount();
        loan.setApplicationId(TestBusinessApplications.insert(jdbc, borrowerId, branch.getId()));
        loan.setLoanNumber("BL-CTRL-" + UUID.randomUUID().toString().substring(0, 6));
        loan.setBorrowerId(borrowerId);
        loan.setBranchId(branch.getId());
        loan.setProductId(productId);
        loan.setPrincipal(new BigDecimal("100000.00"));
        loan.setInterestRate(new BigDecimal("1.5000"));
        loan.setRateBasis(RateBasis.MONTHLY);
        loan.setInterestMethod(InterestMethod.FLAT);
        loan.setTenureMonths(12);
        loan.setRepaymentFrequency(RepaymentFrequency.DAILY);
        loan.setTotalInterest(new BigDecimal("18000.00"));
        loan.setTotalReceivable(new BigDecimal("118000.00"));
        loan.setInstalmentAmount(new BigDecimal("323.29"));
        loan.setInstalmentCount(365);
        loan.setDisbursedOn(LocalDate.of(2026, 1, 15));
        loan.setStartDate(LocalDate.of(2026, 1, 16));
        loan.setEndDate(LocalDate.of(2027, 1, 15));
        loan.setStatus(LoanStatus.ACTIVE);
        loan.setStatusChangedAt(LocalDateTime.of(2026, 1, 15, 10, 0));
        loan = businessAccounts.saveAndFlush(loan);

            BusinessLoanInstallment inst = new BusinessLoanInstallment();
            inst.setLoanId(loan.getId());
            inst.setSeqNo(1);
            inst.setDueDate(LocalDate.of(2026, 3, 1));
            inst.setPrincipalDue(new BigDecimal("1000.00"));
            inst.setInterestDue(BigDecimal.ZERO);
            inst.setAmountDue(new BigDecimal("1000.00"));
            inst.setPaidAmount(BigDecimal.ZERO);
            inst.setStatus(InstallmentStatus.PENDING);
            businessInstallments.saveAndFlush(inst);

            BusinessLoanCharge c1 = new BusinessLoanCharge();
            c1.setLoanId(loan.getId());
            c1.setChargeType(ChargeType.PENALTY);
            c1.setPeriodKey("2026-01");
            c1.setAmount(new BigDecimal("500.00"));
            c1.setChargedOn(LocalDate.of(2026, 1, 31));
            c1.setReason("Monthly penalty Jan 2026");
            penaltyCharge = businessCharges.saveAndFlush(c1);

            BusinessLoanCharge c2 = new BusinessLoanCharge();
            c2.setLoanId(loan.getId());
            c2.setChargeType(ChargeType.PENALTY);
            c2.setPeriodKey("2025-12");
            c2.setAmount(new BigDecimal("500.00"));
            c2.setChargedOn(LocalDate.of(2025, 12, 31));
            c2.setReason("Monthly penalty Dec 2025");
            waivedCharge = businessCharges.saveAndFlush(c2);

            BusinessLoanCharge w2 = new BusinessLoanCharge();
            w2.setLoanId(loan.getId());
            w2.setChargeType(ChargeType.WAIVER);
            w2.setPeriodKey("2025-12");
            w2.setAmount(new BigDecimal("-500.00"));
            w2.setReversesChargeId(waivedCharge.getId());
            w2.setChargedOn(LocalDate.of(2026, 1, 5));
            w2.setReason("Prior waiver");
            w2.setApprovedBy(1L);
            businessCharges.saveAndFlush(w2);

            staffUser = createStaffAndRole(new BigDecimal("300.00"));
        } finally {
            JobActor.clear();
        }
    }

    @AfterEach
    void tearDown() {
        JobActor.clear();
        cleanAll();
    }

    private void cleanAll() {
        JdbcTemplate rootJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        rootJdbc.update("DELETE FROM sn_business.journal_line");
        rootJdbc.update("DELETE FROM sn_business.journal_entry");
        rootJdbc.update("DELETE FROM sn_business.loan_allocation");
        rootJdbc.update("DELETE FROM sn_business.loan_receipt");
        rootJdbc.update("DELETE FROM sn_business.cash_handover");
        rootJdbc.update("DELETE FROM sn_business.loan_charge WHERE reverses_charge_id IS NOT NULL");
        rootJdbc.update("DELETE FROM sn_business.loan_charge");
        rootJdbc.update("DELETE FROM sn_business.loan_installment");
        rootJdbc.update("DELETE FROM sn_business.loan_status_history");
        rootJdbc.update("DELETE FROM sn_business.loan_account");
        rootJdbc.update("DELETE FROM sn_business.application_file");
        rootJdbc.update("DELETE FROM sn_business.guarantor");
        rootJdbc.update("DELETE FROM sn_business.guarantor_lock");
        rootJdbc.update("DELETE FROM sn_business.loan_application");
        rootJdbc.update("DELETE FROM sn_business.customer_file");
        rootJdbc.update("DELETE FROM sn_business.customer");
        rootJdbc.update("DELETE FROM sn_core.audit_log WHERE table_name IN ('loan_charge', 'roles')");
        rootJdbc.update("DELETE FROM sn_core.user_role WHERE user_id <> 1");
        rootJdbc.update("DELETE FROM sn_core.role_permission WHERE role_id IN (SELECT id FROM sn_core.roles WHERE code LIKE 'T10_%')");
        rootJdbc.update("DELETE FROM sn_core.roles WHERE code LIKE 'T10_%'");
        rootJdbc.update("DELETE FROM sn_core.users WHERE id <> 1");
        rootJdbc.update("DELETE FROM sn_core.user_login WHERE id <> 1");
    }

    private Branch ensureBranch(String stateCode, String regionCode, String branchCode) {
        return branchRepository.findByCode(branchCode).orElseGet(() -> {
            State state = stateRepository.findByCode(stateCode).orElseGet(() -> {
                State s = new State();
                s.setCode(stateCode);
                s.setName("Karnataka");
                s.setActive(true);
                return stateRepository.saveAndFlush(s);
            });
            Region region = regionRepository.findByCode(regionCode).orElseGet(() -> {
                Region r = new Region();
                r.setStateId(state.getId());
                r.setCode(regionCode);
                r.setName("Bengaluru");
                r.setActive(true);
                return regionRepository.saveAndFlush(r);
            });
            Branch b = new Branch();
            b.setRegionId(region.getId());
            b.setCode(branchCode);
            b.setName("Branch " + branchCode);
            b.setLoanType(RoleLoanType.BOTH);
            b.setActive(true);
            return branchRepository.saveAndFlush(b);
        });
    }

    private User createStaffAndRole(BigDecimal limit) {
        UserLogin login = new UserLogin();
        login.setUsername("t10_staff_" + UUID.randomUUID().toString().substring(0, 6));
        login.setPasswordHash("{bcrypt}noop");
        login = userLoginRepository.saveAndFlush(login);

        User u = new User();
        u.setLoginId(login.getId());
        u.setFirstName("Branch");
        u.setLastName("Manager");
        u.setActive(true);
        u = userRepository.saveAndFlush(u);

        customRole = new Role();
        customRole.setCode("T10_MGR");
        customRole.setName("T10 Manager");
        customRole.setLoanType(RoleLoanType.BUSINESS);
        customRole.setPenaltyWaiveLimit(limit);
        customRole.setActive(true);
        customRole = roleRepository.saveAndFlush(customRole);

        Permission viewPerm = permissionRepository.findByCode(PenaltyPermissions.PENALTY_VIEW).orElseThrow();
        Permission waivePerm = permissionRepository.findByCode(PenaltyPermissions.PENALTY_WAIVE).orElseThrow();

        RolePermission rp1 = new RolePermission();
        rp1.setRoleId(customRole.getId());
        rp1.setPermissionId(viewPerm.getId());
        rp1.setScope(DataScope.ALL);
        rolePermissionRepository.saveAndFlush(rp1);

        RolePermission rp2 = new RolePermission();
        rp2.setRoleId(customRole.getId());
        rp2.setPermissionId(waivePerm.getId());
        rp2.setScope(DataScope.ALL);
        rolePermissionRepository.saveAndFlush(rp2);

        UserRole ur = new UserRole();
        ur.setUserId(u.getId());
        ur.setRoleId(customRole.getId());
        userRoleRepository.saveAndFlush(ur);

        return u;
    }

    private static Authentication auth(Long userId, Map<String, DataScope> actions, Set<Long> branches) {
        return AccessAuthentications.from(
            new AccessClaims(userId, LoanType.BUSINESS, branches, actions),
            "user" + userId,
            "User " + userId);
    }

    @Test // I6, I7
    void listAndScopeChecks() throws Exception {
        Authentication viewOnly = auth(staffUser.getId(),
            Map.of(PenaltyPermissions.PENALTY_VIEW, DataScope.ALL), Set.of(branch.getId()));

        mockMvc.perform(get("/api/loans/{id}/penalties", loan.getId()).with(authentication(viewOnly)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.counts.ALL").value(2))
            .andExpect(jsonPath("$.counts.UNPAID").value(1))
            .andExpect(jsonPath("$.counts.WAIVED").value(1))
            .andExpect(jsonPath("$.unpaidTotal").value(500.00))
            .andExpect(jsonPath("$.canWaive").value(false));

        mockMvc.perform(get("/api/loans/{id}/penalties?status=WAIVED", loan.getId()).with(authentication(viewOnly)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items.length()").value(1))
            .andExpect(jsonPath("$.items[0].status").value("WAIVED"));

        mockMvc.perform(get("/api/loans/{id}/penalties?status=foo", loan.getId()).with(authentication(viewOnly)))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        // I7: no penalty.view -> 403; BRANCH scope on other branch -> 404
        Authentication noPerm = auth(staffUser.getId(), Map.of(), Set.of(branch.getId()));
        mockMvc.perform(get("/api/loans/{id}/penalties", loan.getId()).with(authentication(noPerm)))
            .andExpect(status().isForbidden());

        Authentication wrongBranch = auth(staffUser.getId(),
            Map.of(PenaltyPermissions.PENALTY_VIEW, DataScope.BRANCH), Set.of(otherBranch.getId()));
        mockMvc.perform(get("/api/loans/{id}/penalties", loan.getId()).with(authentication(wrongBranch)))
            .andExpect(status().isNotFound());
    }

    @Test // I8, I9, I10
    void waiveLimitRoleUpdateAndGuards() throws Exception {
        Authentication waiveAuth = auth(staffUser.getId(),
            Map.of(
                PenaltyPermissions.PENALTY_VIEW, DataScope.ALL,
                PenaltyPermissions.PENALTY_WAIVE, DataScope.ALL,
                CollectionPermissions.COLLECTION_VIEW, DataScope.ALL,
                CollectionPermissions.COLLECTION_RECORD, DataScope.ALL
            ),
            Set.of(branch.getId()));

        // I8: limit 300 < 500 -> 403 WAIVE_LIMIT_EXCEEDED
        mockMvc.perform(post("/api/loans/{id}/penalties/{cid}/waive", loan.getId(), penaltyCharge.getId())
                .with(authentication(waiveAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Customer hardship\"}"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("WAIVE_LIMIT_EXCEEDED"));

        // I10: role limit validation (-1, 12.345 -> 400; 1000.00 -> 200; null -> stored NULL)
        Authentication roleAdmin = auth(1L, Map.of(
            "role.edit", DataScope.ALL,
            "role.view", DataScope.ALL,
            PenaltyPermissions.PENALTY_VIEW, DataScope.ALL,
            PenaltyPermissions.PENALTY_WAIVE, DataScope.ALL
        ), Set.of());
        String badNeg = """
            {"name":"T10 Manager","appliesTo":"BUSINESS","singleBranch":false,"grants":[{"code":"penalty.view","dataScope":"ALL"},{"code":"penalty.waive","dataScope":"ALL"}],"penaltyWaiveLimit":-1}
            """;
        mockMvc.perform(put("/api/roles/{id}", customRole.getId())
                .with(authentication(roleAdmin))
                .contentType(MediaType.APPLICATION_JSON)
                .content(badNeg))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        String badDecimals = """
            {"name":"T10 Manager","appliesTo":"BUSINESS","singleBranch":false,"grants":[{"code":"penalty.view","dataScope":"ALL"},{"code":"penalty.waive","dataScope":"ALL"}],"penaltyWaiveLimit":12.345}
            """;
        mockMvc.perform(put("/api/roles/{id}", customRole.getId())
                .with(authentication(roleAdmin))
                .contentType(MediaType.APPLICATION_JSON)
                .content(badDecimals))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        String clearLimit = """
            {"name":"T10 Manager","appliesTo":"BUSINESS","singleBranch":false,"grants":[{"code":"penalty.view","dataScope":"ALL"},{"code":"penalty.waive","dataScope":"ALL"}],"penaltyWaiveLimit":null}
            """;
        mockMvc.perform(put("/api/roles/{id}", customRole.getId())
                .with(authentication(roleAdmin))
                .contentType(MediaType.APPLICATION_JSON)
                .content(clearLimit))
            .andExpect(status().isOk());
        assertThat(roleRepository.findById(customRole.getId()).orElseThrow().getPenaltyWaiveLimit()).isNull();
        mockMvc.perform(get("/api/roles/{id}", customRole.getId()).with(authentication(roleAdmin)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.penaltyWaiveLimit").value(org.hamcrest.Matchers.nullValue()));

        String raiseLimit = """
            {"name":"T10 Manager","appliesTo":"BUSINESS","singleBranch":false,"grants":[{"code":"penalty.view","dataScope":"ALL"},{"code":"penalty.waive","dataScope":"ALL"}],"penaltyWaiveLimit":1000.00}
            """;
        mockMvc.perform(put("/api/roles/{id}", customRole.getId())
                .with(authentication(roleAdmin))
                .contentType(MediaType.APPLICATION_JSON)
                .content(raiseLimit))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.penaltyWaiveLimit").value(1000.00));

        // I8: now waive succeeds -> 201
        mockMvc.perform(post("/api/loans/{id}/penalties/{cid}/waive", loan.getId(), penaltyCharge.getId())
                .with(authentication(waiveAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Customer hardship\"}"))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.amount").value(500.00))
            .andExpect(jsonPath("$.unpaidTotalAfter").value(0.00));

        BusinessLoanCharge waiverRow = businessCharges.findByLoanIdOrderByChargedOnAscIdAsc(loan.getId()).stream()
            .filter(c -> c.getChargeType() == ChargeType.WAIVER && penaltyCharge.getId().equals(c.getReversesChargeId()))
            .findFirst().orElseThrow();
        assertThat(waiverRow.getAmount()).isEqualByComparingTo("-500.00");
        assertThat(waiverRow.getApprovedBy()).isEqualTo(staffUser.getId());

        BusinessJournalEntry waiverEntry = businessJournalEntries.findAll().stream()
            .filter(je -> je.getEntryType() == JournalEntryType.WAIVER)
            .findFirst().orElseThrow();
        assertThat(waiverEntry.getSourceTable()).isEqualTo("loan_charge");
        assertThat(waiverEntry.getSourceId()).isEqualTo(waiverRow.getId());

        List<BusinessJournalLine> waiverLines = businessJournalLines.findByEntryIdOrderByLineNoAsc(waiverEntry.getId());
        assertThat(waiverLines).hasSize(2);
        Long incomeId = chartOfAccounts.idOf(AccountCode.PENALTY_INCOME);
        Long receivableId = chartOfAccounts.idOf(AccountCode.PENALTY_RECEIVABLE);
        assertThat(waiverLines).anySatisfy(l -> {
            assertThat(l.getAccountId()).isEqualTo(incomeId);
            assertThat(l.getDirection()).isEqualTo(Direction.DEBIT);
            assertThat(l.getAmount()).isEqualByComparingTo("500.00");
        });
        assertThat(waiverLines).anySatisfy(l -> {
            assertThat(l.getAccountId()).isEqualTo(receivableId);
            assertThat(l.getDirection()).isEqualTo(Direction.CREDIT);
            assertThat(l.getAmount()).isEqualByComparingTo("500.00");
        });

        AuditLog reverseAudit = auditLogRepository.findAll().stream()
            .filter(a -> a.getAction() == AuditAction.REVERSE && penaltyCharge.getId().equals(a.getRowId()))
            .findFirst().orElseThrow();
        assertThat(reverseAudit.getReason()).isEqualTo("Customer hardship");

        mockMvc.perform(get("/api/loans/{id}/dues", loan.getId()).with(authentication(waiveAuth)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.chargesDue").value(0.00));

        // Second waive -> 409 PENALTY_NOT_OPEN
        mockMvc.perform(post("/api/loans/{id}/penalties/{cid}/waive", loan.getId(), penaltyCharge.getId())
                .with(authentication(waiveAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Again\"}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("PENALTY_NOT_OPEN"));

        // I9: without penalty.waive -> 403
        Authentication noWaive = auth(staffUser.getId(), Map.of(PenaltyPermissions.PENALTY_VIEW, DataScope.ALL), Set.of());
        mockMvc.perform(post("/api/loans/{id}/penalties/{cid}/waive", loan.getId(), penaltyCharge.getId())
                .with(authentication(noWaive))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"No permission\"}"))
            .andExpect(status().isForbidden());

        // I9: on a WAIVER row -> 409 NOT_A_PENALTY
        Long waiverRowId = businessCharges.findByLoanIdOrderByChargedOnAscIdAsc(loan.getId()).stream()
            .filter(c -> c.getChargeType() == ChargeType.WAIVER)
            .findFirst().orElseThrow().getId();
        mockMvc.perform(post("/api/loans/{id}/penalties/{cid}/waive", loan.getId(), waiverRowId)
                .with(authentication(waiveAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Not a penalty\"}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("NOT_A_PENALTY"));

        // I9: on CLOSED loan -> 409 LOAN_NOT_OPEN
        jdbc.update("UPDATE sn_business.loan_account SET status = 'CLOSED' WHERE id = ?", loan.getId());
        mockMvc.perform(post("/api/loans/{id}/penalties/{cid}/waive", loan.getId(), penaltyCharge.getId())
                .with(authentication(waiveAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Closed loan\"}"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("LOAN_NOT_OPEN"));
    }

    @Test // U14 (DB verification of RoleRepository.findActiveByUserIdHoldingPermission)
    void roleRepositoryFiltersInactiveAndOtherWorkspaceRoles() {
        JobActor.set(SystemUser.ID);
        try {
            Permission waivePerm = permissionRepository.findByCode(PenaltyPermissions.PENALTY_WAIVE).orElseThrow();

            Role inactiveBiz = new Role();
            inactiveBiz.setCode("T10_INACT");
            inactiveBiz.setName("T10 Inactive");
            inactiveBiz.setLoanType(RoleLoanType.BUSINESS);
            inactiveBiz.setPenaltyWaiveLimit(null);
            inactiveBiz.setActive(false);
            inactiveBiz = roleRepository.saveAndFlush(inactiveBiz);

            RolePermission rpInact = new RolePermission();
            rpInact.setRoleId(inactiveBiz.getId());
            rpInact.setPermissionId(waivePerm.getId());
            rpInact.setScope(DataScope.ALL);
            rolePermissionRepository.saveAndFlush(rpInact);

            UserRole urInact = new UserRole();
            urInact.setUserId(staffUser.getId());
            urInact.setRoleId(inactiveBiz.getId());
            userRoleRepository.saveAndFlush(urInact);

            Role groupRole = new Role();
            groupRole.setCode("T10_GRP");
            groupRole.setName("T10 Group");
            groupRole.setLoanType(RoleLoanType.GROUP);
            groupRole.setPenaltyWaiveLimit(new BigDecimal("9999.00"));
            groupRole.setActive(true);
            groupRole = roleRepository.saveAndFlush(groupRole);

            RolePermission rpGrp = new RolePermission();
            rpGrp.setRoleId(groupRole.getId());
            rpGrp.setPermissionId(waivePerm.getId());
            rpGrp.setScope(DataScope.ALL);
            rolePermissionRepository.saveAndFlush(rpGrp);

            UserRole urGrp = new UserRole();
            urGrp.setUserId(staffUser.getId());
            urGrp.setRoleId(groupRole.getId());
            userRoleRepository.saveAndFlush(urGrp);
        } finally {
            JobActor.clear();
        }

        List<Role> bizRoles = roleRepository.findActiveByUserIdHoldingPermission(
            staffUser.getId(),
            PenaltyPermissions.PENALTY_WAIVE,
            List.of(RoleLoanType.BOTH, RoleLoanType.BUSINESS));
        assertThat(bizRoles).extracting(Role::getCode).containsExactly("T10_MGR");
    }
}
