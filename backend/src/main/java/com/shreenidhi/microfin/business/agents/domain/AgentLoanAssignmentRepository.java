package com.shreenidhi.microfin.business.agents.domain;

import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link AgentLoanAssignment}. */
public interface AgentLoanAssignmentRepository extends JpaRepository<AgentLoanAssignment, Long> {

    @Query("SELECT a FROM AgentLoanAssignment a WHERE a.loanId = :loanId AND a.endedAt IS NULL")
    Optional<AgentLoanAssignment> findOpenByLoanId(@Param("loanId") Long loanId);

    @Query("SELECT a FROM AgentLoanAssignment a WHERE a.loanId IN :loanIds AND a.endedAt IS NULL")
    List<AgentLoanAssignment> findOpenByLoanIdIn(@Param("loanIds") Collection<Long> loanIds);

    @Query("SELECT a FROM AgentLoanAssignment a WHERE a.agentUserId = :agentUserId AND a.endedAt IS NULL")
    List<AgentLoanAssignment> findOpenByAgent(@Param("agentUserId") Long agentUserId);

    @Query("""
        SELECT a FROM AgentLoanAssignment a
         WHERE a.loanId = :loanId
           AND a.startDate <= :onDate
           AND (a.endDate IS NULL OR a.endDate >= :onDate)
           AND (a.plannedEndDate IS NULL OR a.plannedEndDate >= :onDate)
         ORDER BY a.startDate DESC, a.id DESC
        """)
    List<AgentLoanAssignment> findCovering(@Param("loanId") Long loanId, @Param("onDate") LocalDate onDate);

    @Query("""
        SELECT CASE WHEN COUNT(a) > 0 THEN true ELSE false END
          FROM AgentLoanAssignment a
         WHERE a.loanId = :loanId
           AND a.agentUserId = :userId
           AND a.startDate <= :onDate
           AND (a.endDate IS NULL OR a.endDate >= :onDate)
           AND (a.plannedEndDate IS NULL OR a.plannedEndDate >= :onDate)
        """)
    boolean existsCovering(
        @Param("loanId") Long loanId,
        @Param("userId") Long userId,
        @Param("onDate") LocalDate onDate);

    @Query("""
        SELECT a FROM AgentLoanAssignment a
         WHERE a.loanId IN :loanIds
           AND a.startDate <= :onDate
           AND (a.endDate IS NULL OR a.endDate >= :onDate)
           AND (a.plannedEndDate IS NULL OR a.plannedEndDate >= :onDate)
         ORDER BY a.loanId ASC, a.startDate DESC, a.id DESC
        """)
    List<AgentLoanAssignment> findCoveringByLoanIdIn(
        @Param("loanIds") Collection<Long> loanIds,
        @Param("onDate") LocalDate onDate);

    @Query("""
        SELECT DISTINCT a.loanId
          FROM AgentLoanAssignment a
         WHERE a.agentUserId = :userId
           AND a.startDate <= :onDate
           AND (a.endDate IS NULL OR a.endDate >= :onDate)
           AND (a.plannedEndDate IS NULL OR a.plannedEndDate >= :onDate)
        """)
    List<Long> findCoveringLoanIds(
        @Param("userId") Long userId,
        @Param("onDate") LocalDate onDate);

    @Query("""
        SELECT a FROM AgentLoanAssignment a
         WHERE a.agentUserId = :agentUserId
           AND a.startDate <= :to
           AND (a.endDate IS NULL OR a.endDate >= :from)
           AND (a.plannedEndDate IS NULL OR a.plannedEndDate >= :from)
         ORDER BY a.loanId ASC, a.startDate ASC, a.id ASC
        """)
    List<AgentLoanAssignment> findOverlapping(
        @Param("agentUserId") Long agentUserId,
        @Param("from") LocalDate from,
        @Param("to") LocalDate to);

    @Query("""
        SELECT a FROM AgentLoanAssignment a
         WHERE a.loanId IN :loanIds
           AND a.startDate <= :to
           AND (a.endDate IS NULL OR a.endDate >= :from)
           AND (a.plannedEndDate IS NULL OR a.plannedEndDate >= :from)
         ORDER BY a.loanId ASC,
                  CASE WHEN a.kind = com.shreenidhi.microfin.business.agents.domain.AssignmentKind.TEMPORARY THEN 0 ELSE 1 END ASC,
                  a.startDate DESC,
                  a.id DESC
        """)
    List<AgentLoanAssignment> findOverlappingByLoanIdIn(
        @Param("loanIds") Collection<Long> loanIds,
        @Param("from") LocalDate from,
        @Param("to") LocalDate to);

    @Query("""
        SELECT a.id FROM AgentLoanAssignment a
         WHERE a.kind = com.shreenidhi.microfin.business.agents.domain.AssignmentKind.TEMPORARY
           AND a.endedAt IS NULL
           AND a.plannedEndDate < :today
         ORDER BY a.id ASC
        """)
    List<Long> findDueCovers(@Param("today") LocalDate today);

    @Query("""
        SELECT a.id FROM AgentLoanAssignment a
          JOIN BusinessLoanAccount l ON l.id = a.loanId
         WHERE a.endedAt IS NULL
           AND l.status IN (
               com.shreenidhi.microfin.ledger.domain.LoanStatus.CLOSED,
               com.shreenidhi.microfin.ledger.domain.LoanStatus.FORECLOSED
           )
         ORDER BY a.id ASC
        """)
    List<Long> findOpenOnClosedLoans();

    @Query("""
        SELECT COUNT(a) FROM AgentLoanAssignment a
          JOIN BusinessLoanAccount l ON l.id = a.loanId
         WHERE a.agentUserId = :userId
           AND l.branchId = :branchId
           AND a.endedAt IS NULL
           AND (a.endDate IS NULL OR a.endDate >= :today)
        """)
    long countHeldInBranch(
        @Param("userId") Long userId,
        @Param("branchId") Long branchId,
        @Param("today") LocalDate today);

    @Query("""
        SELECT COUNT(a) FROM AgentLoanAssignment a
         WHERE a.agentUserId = :userId
           AND a.endedAt IS NULL
           AND (a.endDate IS NULL OR a.endDate >= :today)
        """)
    long countHeld(@Param("userId") Long userId, @Param("today") LocalDate today);

    List<AgentLoanAssignment> findByLoanIdOrderByStartDateDescIdDesc(Long loanId);

    /** Locking read (latest committed row, not the transaction snapshot): call it only after the loan row is locked. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM AgentLoanAssignment a WHERE a.id = :id")
    Optional<AgentLoanAssignment> lockById(@Param("id") Long id);

    @Query("SELECT a.loanId FROM AgentLoanAssignment a WHERE a.id = :id")
    Optional<Long> findLoanIdById(@Param("id") Long id);

    @Query("""
        SELECT a FROM AgentLoanAssignment a
          JOIN BusinessLoanAccount l ON l.id = a.loanId
         WHERE a.agentUserId = :agentUserId
           AND a.endedAt IS NULL
           AND l.status IN :statuses
         ORDER BY l.id ASC
        """)
    List<AgentLoanAssignment> findOpenByAgentAssignable(
        @Param("agentUserId") Long agentUserId,
        @Param("statuses") Collection<LoanStatus> statuses);

    @Query("""
        SELECT a FROM AgentLoanAssignment a
          JOIN BusinessLoanAccount l ON l.id = a.loanId
         WHERE a.agentUserId = :agentUserId
           AND l.branchId IN :branchIds
           AND a.endedAt IS NULL
           AND l.status IN :statuses
         ORDER BY l.id ASC
        """)
    List<AgentLoanAssignment> findOpenByAgentInBranchesAssignable(
        @Param("agentUserId") Long agentUserId,
        @Param("branchIds") Collection<Long> branchIds,
        @Param("statuses") Collection<LoanStatus> statuses);

    @Query("""
        SELECT a.agentUserId AS agentUserId,
               COUNT(a) AS heldCount,
               SUM(CASE WHEN a.kind = com.shreenidhi.microfin.business.agents.domain.AssignmentKind.TEMPORARY
                        THEN 1 ELSE 0 END) AS temporaryCount
          FROM AgentLoanAssignment a
          JOIN BusinessLoanAccount l ON l.id = a.loanId
         WHERE a.endedAt IS NULL
           AND l.branchId IN :branchIds
         GROUP BY a.agentUserId
        """)
    List<AgentCountRow> countOpenByAgentInBranches(@Param("branchIds") Collection<Long> branchIds);

    @Query("""
        SELECT a.agentUserId AS agentUserId, COUNT(a) AS heldCount
          FROM AgentLoanAssignment a
          JOIN BusinessLoanAccount l ON l.id = a.loanId
         WHERE a.endedAt IS NULL
           AND l.branchId = :branchId
           AND a.agentUserId IN :agentUserIds
         GROUP BY a.agentUserId
        """)
    List<AgentCountRow> countOpenInBranchForAgents(
        @Param("branchId") Long branchId,
        @Param("agentUserIds") Collection<Long> agentUserIds);

    /** Aggregated open-loan counts per agent. */
    interface AgentCountRow {

        Long getAgentUserId();

        long getHeldCount();

        long getTemporaryCount();
    }
}
