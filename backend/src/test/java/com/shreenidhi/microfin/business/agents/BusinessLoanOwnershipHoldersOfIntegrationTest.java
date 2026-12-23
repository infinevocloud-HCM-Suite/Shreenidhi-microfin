package com.shreenidhi.microfin.business.agents;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.business.agents.domain.AgentLoanAssignment;
import com.shreenidhi.microfin.business.agents.domain.AgentLoanAssignmentRepository;
import com.shreenidhi.microfin.business.agents.domain.AssignmentEndReason;
import com.shreenidhi.microfin.business.agents.domain.AssignmentKind;
import com.shreenidhi.microfin.business.applications.TestBusinessApplications;
import com.shreenidhi.microfin.business.customers.TestCustomers;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.SystemUser;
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
import com.shreenidhi.microfin.core.products.domain.LoanProductRepository;
import com.shreenidhi.microfin.ledger.domain.InterestMethod;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import com.shreenidhi.microfin.ledger.domain.RepaymentFrequency;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import com.shreenidhi.microfin.ledger.posting.LoanOwnership.LoanHolder;
import jakarta.persistence.EntityManagerFactory;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.mysql.MySQLContainer;

/** Integration tests (I10) for {@link BusinessLoanOwnership#holdersOf} cover/revert/closed invariants. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class BusinessLoanOwnershipHoldersOfIntegrationTest {

    @Autowired MySQLContainer mysqlContainer;
    @Autowired EntityManagerFactory entityManagerFactory;
    @Autowired BusinessLoanOwnership businessLoanOwnership;
    @Autowired CoverEndWorker coverEndWorker;
    @Autowired AgentLoanAssignmentRepository assignmentRepository;
    @Autowired BusinessLoanAccountRepository loanAccountRepository;
    @Autowired LoanProductRepository loanProductRepository;
    @Autowired StateRepository stateRepository;
    @Autowired RegionRepository regionRepository;
    @Autowired BranchRepository branchRepository;
    @Autowired UserLoginRepository userLoginRepository;
    @Autowired UserRepository userRepository;
    @Autowired UserBranchRepository userBranchRepository;
    @Autowired PermissionRepository permissionRepository;
    @Autowired RoleRepository roleRepository;
    @Autowired RolePermissionRepository rolePermissionRepository;
    @Autowired UserRoleRepository userRoleRepository;

    private Branch branch;
    private Long productId;
    private User permAgent;
    private User coverAgent;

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

        branch = new Branch();
        branch.setRegionId(region.getId());
        branch.setCode("B101");
        branch.setName("Branch 101");
        branch.setLoanType(RoleLoanType.BOTH);
        branch = branchRepository.saveAndFlush(branch);

        productId = loanProductRepository.findByLoanTypeOrderByNameAsc(LoanType.BUSINESS).getFirst().getId();

        Role role = new Role();
        role.setCode("T21_AGENT");
        role.setName("T21 Field Agent");
        role.setLoanType(RoleLoanType.BUSINESS);
        role.setSystemRole(false);
        role.setActive(true);
        role = roleRepository.saveAndFlush(role);

        Permission holdPerm = permissionRepository.findByCode(AgentAssignmentPermissions.HOLD).orElseThrow();
        RolePermission rp = new RolePermission();
        rp.setRoleId(role.getId());
        rp.setPermissionId(holdPerm.getId());
        rp.setScope(DataScope.OWN);
        rolePermissionRepository.saveAndFlush(rp);

        permAgent = createStaff("t21.perm", "Permanent", "Agent", branch.getId(), role.getId());
        coverAgent = createStaff("t21.cover", "Cover", "Agent", branch.getId(), role.getId());
    }

    @AfterEach
    void tearDown() {
        JobActor.clear();
        cleanAll();
    }

    @Test // I10
    void resolvesPermanentActiveCoverGapAfterPlannedEndRevertAndClosedAssignments() {
        LocalDate d1 = LocalDate.of(2026, 12, 10);
        LocalDate plannedEnd = LocalDate.of(2026, 12, 15);
        LocalDate dayAfterPlannedEnd = LocalDate.of(2026, 12, 16);

        BusinessLoanAccount permLoan = saveLoan("LN-PERM", LoanStatus.ACTIVE);
        BusinessLoanAccount coverLoan = saveLoan("LN-COVER", LoanStatus.ACTIVE);
        BusinessLoanAccount closedLoan = saveLoan("LN-CLOSED", LoanStatus.CLOSED);

        AgentLoanAssignment permRow = new AgentLoanAssignment();
        permRow.setLoanId(permLoan.getId());
        permRow.setAgentUserId(permAgent.getId());
        permRow.setKind(AssignmentKind.PERMANENT);
        permRow.setStartDate(d1.minusDays(5));
        assignmentRepository.saveAndFlush(permRow);

        // Previous permanent closed when temporary cover started, plus open temporary cover
        AgentLoanAssignment closedPrev = new AgentLoanAssignment();
        closedPrev.setLoanId(coverLoan.getId());
        closedPrev.setAgentUserId(permAgent.getId());
        closedPrev.setKind(AssignmentKind.PERMANENT);
        closedPrev.setStartDate(d1.minusDays(10));
        closedPrev.close(d1.minusDays(1), SystemUser.ID, LocalDateTime.of(d1, java.time.LocalTime.NOON),
            AssignmentEndReason.COVER_ENDED);
        assignmentRepository.saveAndFlush(closedPrev);

        AgentLoanAssignment coverRow = new AgentLoanAssignment();
        coverRow.setLoanId(coverLoan.getId());
        coverRow.setAgentUserId(coverAgent.getId());
        coverRow.setKind(AssignmentKind.TEMPORARY);
        coverRow.setStartDate(d1);
        coverRow.setPlannedEndDate(plannedEnd);
        coverRow.setRevertToAgentUserId(permAgent.getId());
        coverRow.setReason("Leave cover");
        coverRow = assignmentRepository.saveAndFlush(coverRow);

        AgentLoanAssignment endedRow = new AgentLoanAssignment();
        endedRow.setLoanId(closedLoan.getId());
        endedRow.setAgentUserId(permAgent.getId());
        endedRow.setKind(AssignmentKind.PERMANENT);
        endedRow.setStartDate(d1.minusDays(20));
        endedRow.close(d1.minusDays(1), SystemUser.ID, LocalDateTime.of(d1, java.time.LocalTime.NOON),
            AssignmentEndReason.LOAN_CLOSED);
        assignmentRepository.saveAndFlush(endedRow);

        // Empty input triggers zero SQL queries
        Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);
        stats.clear();
        try {
            assertThat(businessLoanOwnership.holdersOf(List.of(), d1)).isEmpty();
            assertThat(stats.getPrepareStatementCount()).isZero();
        } finally {
            stats.setStatisticsEnabled(false);
        }

        // On d1: permanent holder for permLoan, temporary cover for coverLoan, absent for ended loan
        Map<Long, LoanHolder> onD1 = businessLoanOwnership.holdersOf(
            List.of(permLoan.getId(), coverLoan.getId(), closedLoan.getId()), d1);
        assertThat(onD1).containsOnlyKeys(permLoan.getId(), coverLoan.getId());
        assertThat(onD1.get(permLoan.getId())).isEqualTo(new LoanHolder(permAgent.getId(), "Permanent Agent"));
        assertThat(onD1.get(coverLoan.getId())).isEqualTo(new LoanHolder(coverAgent.getId(), "Cover Agent"));
        assertThat(onD1).doesNotContainKey(closedLoan.getId());

        for (Map.Entry<Long, LoanHolder> e : onD1.entrySet()) {
            Long other = e.getValue().agentUserId().equals(permAgent.getId()) ? coverAgent.getId() : permAgent.getId();
            assertThat(businessLoanOwnership.holds(e.getKey(), e.getValue().agentUserId(), d1)).isTrue();
            assertThat(businessLoanOwnership.holds(e.getKey(), other, d1)).isFalse();
        }

        // Day after planned_end_date BEFORE worker runs -> absent from holdersOf and holds false for both
        Map<Long, LoanHolder> beforeRevert = businessLoanOwnership.holdersOf(List.of(coverLoan.getId()), dayAfterPlannedEnd);
        assertThat(beforeRevert).isEmpty();
        assertThat(businessLoanOwnership.holds(coverLoan.getId(), coverAgent.getId(), dayAfterPlannedEnd)).isFalse();
        assertThat(businessLoanOwnership.holds(coverLoan.getId(), permAgent.getId(), dayAfterPlannedEnd)).isFalse();

        // After CoverEndWorker.revertOne -> permanent agent restored
        assertThat(coverEndWorker.revertOne(coverRow.getId(), dayAfterPlannedEnd)).isTrue();
        Map<Long, LoanHolder> afterRevert = businessLoanOwnership.holdersOf(List.of(coverLoan.getId()), dayAfterPlannedEnd);
        assertThat(afterRevert).containsEntry(coverLoan.getId(), new LoanHolder(permAgent.getId(), "Permanent Agent"));
        assertThat(businessLoanOwnership.holds(coverLoan.getId(), permAgent.getId(), dayAfterPlannedEnd)).isTrue();
        assertThat(businessLoanOwnership.holds(coverLoan.getId(), coverAgent.getId(), dayAfterPlannedEnd)).isFalse();
    }

    private BusinessLoanAccount saveLoan(String loanNumber, LoanStatus status) {
        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        long custId = TestCustomers.insert(jdbc, branch.getId());
        BusinessLoanAccount l = new BusinessLoanAccount();
        // loan_account.application_id has an FK to loan_application since T-34 (V24).
        l.setApplicationId(TestBusinessApplications.insert(jdbc, custId, branch.getId(), productId));
        l.setLoanNumber(loanNumber);
        l.setBorrowerId(custId);
        l.setBranchId(branch.getId());
        l.setProductId(productId);
        l.setPrincipal(new BigDecimal("10000.00"));
        l.setInterestRate(new BigDecimal("1.5000"));
        l.setRateBasis(RateBasis.MONTHLY);
        l.setInterestMethod(InterestMethod.FLAT);
        l.setTenureMonths(12);
        l.setRepaymentFrequency(RepaymentFrequency.MONTHLY);
        l.setTotalInterest(new BigDecimal("1800.00"));
        l.setTotalReceivable(new BigDecimal("11800.00"));
        l.setInstalmentAmount(new BigDecimal("983.33"));
        l.setInstalmentCount(12);
        l.setDisbursedOn(LocalDate.of(2026, 11, 1));
        l.setStartDate(LocalDate.of(2026, 12, 1));
        l.setEndDate(LocalDate.of(2027, 11, 1));
        l.setStatus(status);
        l.setStatusChangedAt(LocalDateTime.of(2026, 11, 1, 10, 0));
        return loanAccountRepository.saveAndFlush(l);
    }

    private User createStaff(String username, String first, String last, Long branchId, Long roleId) {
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

        UserRole ur = new UserRole();
        ur.setUserId(user.getId());
        ur.setRoleId(roleId);
        userRoleRepository.saveAndFlush(ur);
        return user;
    }

    private void cleanAll() {
        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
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
        jdbc.update("DELETE FROM sn_business.application_file");
        jdbc.update("DELETE FROM sn_business.guarantor");
        jdbc.update("DELETE FROM sn_business.loan_application");
        jdbc.update("DELETE FROM sn_business.customer_file");
        jdbc.update("DELETE FROM sn_business.customer");
        jdbc.update("DELETE FROM sn_core.audit_log");
        jdbc.update("DELETE FROM sn_core.number_sequence");
        jdbc.update("DELETE FROM sn_core.user_branch");
        jdbc.update("DELETE FROM sn_core.user_role WHERE user_id > 1");
        jdbc.update("DELETE rp FROM sn_core.role_permission rp JOIN sn_core.roles r ON rp.role_id = r.id WHERE r.code LIKE 'T21_%'");
        jdbc.update("DELETE FROM sn_core.roles WHERE code LIKE 'T21_%'");
        jdbc.update("DELETE FROM sn_core.users WHERE id > 1");
        jdbc.update("DELETE FROM sn_core.user_login WHERE id > 1");
        jdbc.update("DELETE FROM sn_core.branch");
        jdbc.update("DELETE FROM sn_core.region");
        jdbc.update("DELETE FROM sn_core.state");
    }
}
