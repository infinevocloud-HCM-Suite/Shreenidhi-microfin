package com.shreenidhi.microfin.business.agents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.business.agents.api.AssignRequest;
import com.shreenidhi.microfin.business.agents.api.EndCoverRequest;
import com.shreenidhi.microfin.business.agents.api.MoveRequest;
import com.shreenidhi.microfin.business.agents.domain.AgentLoanAssignment;
import com.shreenidhi.microfin.business.agents.domain.AgentLoanAssignmentRepository;
import com.shreenidhi.microfin.business.agents.domain.AssignmentEndReason;
import com.shreenidhi.microfin.business.agents.domain.AssignmentKind;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.RuleViolation;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.security.AccessAuthentications;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.identity.domain.Role;
import com.shreenidhi.microfin.core.identity.domain.RoleRepository;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserBranchRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import com.shreenidhi.microfin.ledger.posting.LoanTypeOwnership;
import com.shreenidhi.microfin.ledger.posting.NoBorrowerNamePort;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.context.SecurityContextHolder;

/** Unit tests U1–U14 for T-36 agent-to-loan assignment rules. */
@ExtendWith(MockitoExtension.class)
class AgentAssignmentServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-16T04:30:00Z"); // 2026-12-16 10:00 IST
    private static final Clock FIXED_CLOCK = Clock.fixed(NOW, ZoneId.of("Asia/Kolkata"));
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 16);

    @Mock
    AgentLoanAssignmentRepository assignmentRepository;
    @Mock
    BusinessLoanAccountRepository loanRepository;
    @Mock
    AgentEligibility agentEligibility;
    @Mock
    StaffReadService staffReadService;
    @Mock
    BranchReadService branchReadService;
    @Mock
    AuditLogService auditLogService;

    private AgentAssignmentService service;
    private CoverEndWorker worker;
    private BusinessLoanOwnership businessOwnership;
    private BusinessAgentAccessGuard accessGuard;

    @BeforeEach
    void setUp() {
        service = new AgentAssignmentService(
            assignmentRepository,
            loanRepository,
            agentEligibility,
            staffReadService,
            branchReadService,
            new NoBorrowerNamePort(),
            auditLogService,
            FIXED_CLOCK
        );
        worker = new CoverEndWorker(assignmentRepository, loanRepository, agentEligibility, FIXED_CLOCK);
        businessOwnership = new BusinessLoanOwnership(assignmentRepository, staffReadService);
        accessGuard = new BusinessAgentAccessGuard(assignmentRepository, FIXED_CLOCK);
        authenticate(DataScope.BRANCH, Set.of(1L));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test // U1
    void tempMoveFromPermanentHolderSetsRevertToOriginalAgent() {
        BusinessLoanAccount loan = loan(10L, 1L, LoanStatus.ACTIVE);
        AgentLoanAssignment current = openRow(100L, 10L, 21L, AssignmentKind.PERMANENT, TODAY.minusDays(5), null, null);
        when(loanRepository.lockAllByIdInOrderByIdAsc(List.of(10L))).thenReturn(List.of(loan));
        when(assignmentRepository.findOpenByLoanIdIn(List.of(10L))).thenReturn(List.of(current));
        when(agentEligibility.isEligible(22L, 1L)).thenReturn(true);

        service.move(new MoveRequest(List.of(10L), null, 22L, AssignmentKind.TEMPORARY, TODAY.plusDays(4), "Leave"));

        assertThat(current.getEndDate()).isEqualTo(TODAY.minusDays(1));
        assertThat(current.getEndReason()).isEqualTo(AssignmentEndReason.MOVED);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<AgentLoanAssignment>> captor = ArgumentCaptor.forClass(List.class);
        verify(assignmentRepository).saveAllAndFlush(captor.capture());
        AgentLoanAssignment next = captor.getValue().getFirst();
        assertThat(next.getAgentUserId()).isEqualTo(22L);
        assertThat(next.getKind()).isEqualTo(AssignmentKind.TEMPORARY);
        assertThat(next.getRevertToAgentUserId()).isEqualTo(21L);
        assertThat(next.getStartDate()).isEqualTo(TODAY);
    }

    @Test // U2
    void tempMoveOverCoverKeepsOriginalPermanentRevertTarget() {
        BusinessLoanAccount loan = loan(10L, 1L, LoanStatus.ACTIVE);
        AgentLoanAssignment current = openRow(100L, 10L, 22L, AssignmentKind.TEMPORARY, TODAY.minusDays(2), TODAY.plusDays(3), 21L);
        when(loanRepository.lockAllByIdInOrderByIdAsc(List.of(10L))).thenReturn(List.of(loan));
        when(assignmentRepository.findOpenByLoanIdIn(List.of(10L))).thenReturn(List.of(current));
        when(agentEligibility.isEligible(23L, 1L)).thenReturn(true);

        service.move(new MoveRequest(List.of(10L), null, 23L, AssignmentKind.TEMPORARY, TODAY.plusDays(5), "Cover2"));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<AgentLoanAssignment>> captor = ArgumentCaptor.forClass(List.class);
        verify(assignmentRepository).saveAllAndFlush(captor.capture());
        assertThat(captor.getValue().getFirst().getRevertToAgentUserId()).isEqualTo(21L);
    }

    @Test // U3
    void permanentMoveOverCoverClearsRevertTarget() {
        BusinessLoanAccount loan = loan(10L, 1L, LoanStatus.ACTIVE);
        AgentLoanAssignment current = openRow(100L, 10L, 22L, AssignmentKind.TEMPORARY, TODAY.minusDays(2), TODAY.plusDays(3), 21L);
        when(loanRepository.lockAllByIdInOrderByIdAsc(List.of(10L))).thenReturn(List.of(loan));
        when(assignmentRepository.findOpenByLoanIdIn(List.of(10L))).thenReturn(List.of(current));
        when(agentEligibility.isEligible(23L, 1L)).thenReturn(true);

        service.move(new MoveRequest(List.of(10L), null, 23L, AssignmentKind.PERMANENT, null, "Transfer"));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<AgentLoanAssignment>> captor = ArgumentCaptor.forClass(List.class);
        verify(assignmentRepository).saveAllAndFlush(captor.capture());
        AgentLoanAssignment next = captor.getValue().getFirst();
        assertThat(next.getKind()).isEqualTo(AssignmentKind.PERMANENT);
        assertThat(next.getRevertToAgentUserId()).isNull();
    }

    @Test // U4
    void rowEndedOnStartDayClampsEndDateToStartMinusOne() {
        AgentLoanAssignment row = openRow(1L, 10L, 21L, AssignmentKind.PERMANENT, TODAY, null, null);
        row.close(TODAY.minusDays(1), 99L, NOW.atZone(ZoneId.of("Asia/Kolkata")).toLocalDateTime(), AssignmentEndReason.MOVED);
        assertThat(row.getEndDate()).isEqualTo(TODAY.minusDays(1));

        // Even if effectiveEndDate is before startDate (e.g. disbursement row starting tomorrow moved today)
        AgentLoanAssignment tomorrowRow = openRow(2L, 10L, 21L, AssignmentKind.PERMANENT, TODAY.plusDays(1), null, null);
        tomorrowRow.close(TODAY.minusDays(1), 99L, NOW.atZone(ZoneId.of("Asia/Kolkata")).toLocalDateTime(), AssignmentEndReason.MOVED);
        assertThat(tomorrowRow.getEndDate()).isEqualTo(TODAY);
    }

    @Test // U5
    void assignTemporaryWithInvalidPlannedEndDateFails() {
        assertThatThrownBy(() -> service.assign(
            new AssignRequest(List.of(10L), 21L, AssignmentKind.TEMPORARY, TODAY.minusDays(1), null)))
            .isInstanceOf(RuleViolationException.class)
            .hasFieldOrPropertyWithValue("code", "COVER_END_DATE_INVALID");

        assertThatThrownBy(() -> service.assign(
            new AssignRequest(List.of(10L), 21L, AssignmentKind.TEMPORARY, null, null)))
            .isInstanceOf(RuleViolationException.class)
            .hasFieldOrPropertyWithValue("code", "COVER_END_DATE_INVALID");
    }

    @Test // U6
    void assignIneligibleAgentAndAllFourIneligibilityCases() {
        BusinessLoanAccount loan = loan(10L, 1L, LoanStatus.ACTIVE);
        when(loanRepository.lockAllByIdInOrderByIdAsc(List.of(10L))).thenReturn(List.of(loan));
        when(assignmentRepository.findOpenByLoanIdIn(List.of(10L))).thenReturn(List.of());
        when(agentEligibility.isEligible(21L, 1L)).thenReturn(false);

        assertThatThrownBy(() -> service.assign(
            new AssignRequest(List.of(10L), 21L, AssignmentKind.PERMANENT, null, null)))
            .isInstanceOf(RuleViolationException.class)
            .hasFieldOrPropertyWithValue("code", "AGENT_NOT_ELIGIBLE");

        // All four cases on real StaffReadService + AgentEligibility
        UserRepository userRepo = mock(UserRepository.class);
        UserBranchRepository ubRepo = mock(UserBranchRepository.class);
        RoleRepository roleRepo = mock(RoleRepository.class);
        StaffReadService realStaff = new StaffReadService(userRepo, ubRepo, roleRepo);
        AgentEligibility realEligibility = new AgentEligibility(realStaff);

        // 1. System user
        assertThat(realEligibility.isEligible(SystemUser.ID, 1L)).isFalse();

        // 2. Inactive user
        User inactive = new User();
        inactive.setId(21L);
        inactive.setActive(false);
        when(userRepo.findById(21L)).thenReturn(Optional.of(inactive));
        assertThat(realEligibility.isEligible(21L, 1L)).isFalse();

        // 3. Active user not linked to branch
        User active = new User();
        active.setId(22L);
        active.setActive(true);
        when(userRepo.findById(22L)).thenReturn(Optional.of(active));
        when(ubRepo.existsByUserIdAndBranchIdIn(22L, List.of(1L))).thenReturn(false);
        assertThat(realEligibility.isEligible(22L, 1L)).isFalse();

        // 4. Active user in branch without agent_assignment.hold permission
        when(ubRepo.existsByUserIdAndBranchIdIn(22L, List.of(1L))).thenReturn(true);
        when(roleRepo.findActiveByUserIdHoldingPermission(
            22L, AgentAssignmentPermissions.HOLD, List.of(RoleLoanType.BOTH, RoleLoanType.BUSINESS)))
            .thenReturn(List.of());
        assertThat(realEligibility.isEligible(22L, 1L)).isFalse();

        // Positive: active user in branch with hold permission
        when(roleRepo.findActiveByUserIdHoldingPermission(
            22L, AgentAssignmentPermissions.HOLD, List.of(RoleLoanType.BOTH, RoleLoanType.BUSINESS)))
            .thenReturn(List.of(new Role()));
        assertThat(realEligibility.isEligible(22L, 1L)).isTrue();
    }

    @Test // U7
    void manageWithOwnScopeForbidden() {
        authenticate(DataScope.OWN, Set.of(1L));
        assertThatThrownBy(() -> service.assign(
            new AssignRequest(List.of(10L), 21L, AssignmentKind.PERMANENT, null, null)))
            .isInstanceOf(ForbiddenException.class)
            .hasFieldOrPropertyWithValue("code", "SCOPE_NOT_ALLOWED");
    }

    @Test // U8
    void workerRevertOneEndsCoverAndCreatesPermanentRow() {
        LocalDate plannedEnd = TODAY.minusDays(1);
        AgentLoanAssignment due = openRow(50L, 10L, 22L, AssignmentKind.TEMPORARY, TODAY.minusDays(5), plannedEnd, 21L);
        BusinessLoanAccount loan = loan(10L, 1L, LoanStatus.ACTIVE);
        when(assignmentRepository.findLoanIdById(50L)).thenReturn(Optional.of(10L));
        when(loanRepository.lockById(10L)).thenReturn(Optional.of(loan));
        when(assignmentRepository.lockById(50L)).thenReturn(Optional.of(due));
        when(agentEligibility.isEligible(21L, 1L)).thenReturn(true);

        boolean changed = worker.revertOne(50L, TODAY);

        assertThat(changed).isTrue();
        assertThat(due.getEndDate()).isEqualTo(plannedEnd);
        assertThat(due.getEndedBy()).isEqualTo(SystemUser.ID);
        assertThat(due.getEndReason()).isEqualTo(AssignmentEndReason.REVERTED);

        ArgumentCaptor<AgentLoanAssignment> captor = ArgumentCaptor.forClass(AgentLoanAssignment.class);
        verify(assignmentRepository).save(captor.capture());
        AgentLoanAssignment reverted = captor.getValue();
        assertThat(reverted.getAgentUserId()).isEqualTo(21L);
        assertThat(reverted.getKind()).isEqualTo(AssignmentKind.PERMANENT);
        assertThat(reverted.getStartDate()).isEqualTo(plannedEnd.plusDays(1));
    }

    @Test // U9
    void workerRevertOneSendsToPoolWhenRevertAgentIneligible() {
        LocalDate plannedEnd = TODAY.minusDays(1);
        AgentLoanAssignment due = openRow(50L, 10L, 22L, AssignmentKind.TEMPORARY, TODAY.minusDays(5), plannedEnd, 21L);
        BusinessLoanAccount loan = loan(10L, 1L, LoanStatus.ACTIVE);
        when(assignmentRepository.findLoanIdById(50L)).thenReturn(Optional.of(10L));
        when(loanRepository.lockById(10L)).thenReturn(Optional.of(loan));
        when(assignmentRepository.lockById(50L)).thenReturn(Optional.of(due));
        when(agentEligibility.isEligible(21L, 1L)).thenReturn(false);

        boolean changed = worker.revertOne(50L, TODAY);

        assertThat(changed).isTrue();
        assertThat(due.getEndReason()).isEqualTo(AssignmentEndReason.REVERTED);
        verify(assignmentRepository, never()).save(any());
    }

    @Test // U10
    void workerRevertOneSkipsEndedOrNotDueRowsAndClosesClosedLoansWithoutRevert() {
        BusinessLoanAccount activeLoan = loan(10L, 1L, LoanStatus.ACTIVE);
        when(assignmentRepository.findLoanIdById(51L)).thenReturn(Optional.of(10L));
        when(loanRepository.lockById(10L)).thenReturn(Optional.of(activeLoan));
        AgentLoanAssignment notDue = openRow(51L, 10L, 22L, AssignmentKind.TEMPORARY, TODAY.minusDays(2), TODAY, 21L);
        when(assignmentRepository.lockById(51L)).thenReturn(Optional.of(notDue));
        assertThat(worker.revertOne(51L, TODAY)).isFalse();

        when(assignmentRepository.findLoanIdById(52L)).thenReturn(Optional.of(10L));
        AgentLoanAssignment alreadyEnded = openRow(52L, 10L, 22L, AssignmentKind.TEMPORARY, TODAY.minusDays(5), TODAY.minusDays(1), 21L);
        alreadyEnded.setEndedAt(NOW.atZone(ZoneId.of("Asia/Kolkata")).toLocalDateTime());
        when(assignmentRepository.lockById(52L)).thenReturn(Optional.of(alreadyEnded));
        assertThat(worker.revertOne(52L, TODAY)).isFalse();

        // Closed loan with due cover -> ends LOAN_CLOSED, no revert row
        BusinessLoanAccount closedLoan = loan(11L, 1L, LoanStatus.CLOSED);
        closedLoan.setClosedOn(TODAY.minusDays(2));
        AgentLoanAssignment closedCover = openRow(53L, 11L, 22L, AssignmentKind.TEMPORARY, TODAY.minusDays(5), TODAY.minusDays(1), 21L);
        when(assignmentRepository.findLoanIdById(53L)).thenReturn(Optional.of(11L));
        when(loanRepository.lockById(11L)).thenReturn(Optional.of(closedLoan));
        when(assignmentRepository.lockById(53L)).thenReturn(Optional.of(closedCover));
        assertThat(worker.revertOne(53L, TODAY)).isTrue();
        assertThat(closedCover.getEndReason()).isEqualTo(AssignmentEndReason.LOAN_CLOSED);
        assertThat(closedCover.getEndDate()).isEqualTo(TODAY.minusDays(2));
        verify(assignmentRepository).save(closedCover);
    }

    @Test
    void endCoverOnClosedLoanThrowsLoanNotActive() {
        BusinessLoanAccount closed = loan(10L, 1L, LoanStatus.CLOSED);
        when(loanRepository.lockById(10L)).thenReturn(Optional.of(closed));
        assertThatThrownBy(() -> service.endCover(10L, new EndCoverRequest("done")))
            .isInstanceOf(RuleViolationException.class)
            .hasFieldOrPropertyWithValue("code", "LOAN_NOT_ACTIVE");
    }

    @Test // U11
    void businessLoanOwnershipDelegatesToExistsCovering() {
        when(assignmentRepository.existsCovering(10L, 22L, TODAY)).thenReturn(false);
        assertThat(businessOwnership.holds(10L, 22L, TODAY)).isFalse();

        when(assignmentRepository.existsCovering(10L, 21L, TODAY)).thenReturn(true);
        assertThat(businessOwnership.holds(10L, 21L, TODAY)).isTrue();
    }

    @Test // U12
    void compositeLoanOwnershipDelegatesByLoanTypeAndFailsClosed() {
        LoanTypeOwnership biz = mock(LoanTypeOwnership.class);
        when(biz.loanType()).thenReturn(LoanType.BUSINESS);
        when(biz.holds(10L, 21L, TODAY)).thenReturn(true);

        var composite = new com.shreenidhi.microfin.ledger.posting.CompositeLoanOwnership(List.of(biz));
        assertThat(composite.holds(LoanType.BUSINESS, 10L, 21L, TODAY)).isTrue();
        assertThat(composite.holds(LoanType.GROUP, 10L, 21L, TODAY)).isFalse();
    }

    @Test // U13
    void accessGuardBlocksBranchRemovalWhenAgentHoldsLoans() {
        when(assignmentRepository.countHeldInBranch(21L, 1L, TODAY)).thenReturn(2L);
        when(assignmentRepository.countHeldInBranch(21L, 2L, TODAY)).thenReturn(0L);

        List<RuleViolation> b1 = accessGuard.beforeBranchRemoved(21L, 1L);
        assertThat(b1).hasSize(1);
        assertThat(b1.getFirst().code()).isEqualTo("AGENT_HOLDS_LOANS");

        assertThat(accessGuard.beforeBranchRemoved(21L, 2L)).isEmpty();
    }

    @Test // U14
    void suggestAgentReturnsLatestEligibleOrEmpty() {
        BusinessLoanAccount latest = loan(99L, 1L, LoanStatus.ACTIVE);
        AgentLoanAssignment open = openRow(1L, 99L, 21L, AssignmentKind.PERMANENT, TODAY, null, null);
        when(loanRepository.findFirstByBorrowerIdAndBranchIdOrderByDisbursedOnDescIdDesc(500L, 1L))
            .thenReturn(Optional.of(latest));
        when(assignmentRepository.findOpenByLoanId(99L)).thenReturn(Optional.of(open));
        when(agentEligibility.isEligible(21L, 1L)).thenReturn(true);

        assertThat(service.suggestAgent(500L, 1L)).contains(21L);

        when(agentEligibility.isEligible(21L, 1L)).thenReturn(false);
        assertThat(service.suggestAgent(500L, 1L)).isEmpty();
    }

    private static BusinessLoanAccount loan(Long id, Long branchId, LoanStatus status) {
        BusinessLoanAccount l = new BusinessLoanAccount();
        l.setId(id);
        l.setBranchId(branchId);
        l.setStatus(status);
        l.setLoanNumber("BL-" + id);
        return l;
    }

    private static AgentLoanAssignment openRow(
        Long id, Long loanId, Long agentId, AssignmentKind kind,
        LocalDate startDate, LocalDate plannedEnd, Long revertTo
    ) {
        AgentLoanAssignment a = new AgentLoanAssignment();
        a.setId(id);
        a.setLoanId(loanId);
        a.setAgentUserId(agentId);
        a.setKind(kind);
        a.setStartDate(startDate);
        a.setPlannedEndDate(plannedEnd);
        a.setRevertToAgentUserId(revertTo);
        return a;
    }

    private static void authenticate(DataScope scope, Set<Long> branches) {
        SecurityContextHolder.getContext().setAuthentication(
            AccessAuthentications.from(new AccessClaims(
                10L, LoanType.BUSINESS, branches,
                Map.of(AgentAssignmentPermissions.VIEW, scope, AgentAssignmentPermissions.MANAGE, scope)
            ), "mgr", "Manager")
        );
    }
}
