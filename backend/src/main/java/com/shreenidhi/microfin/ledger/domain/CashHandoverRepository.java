package com.shreenidhi.microfin.ledger.domain;

import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.NoRepositoryBean;
import org.springframework.data.repository.query.Param;

/** Shared repository contract for {@code cash_handover} across both loan schemas. */
@NoRepositoryBean
public interface CashHandoverRepository<T extends CashHandoverBase> extends JpaRepository<T, Long> {

    Optional<T> findByAgentUserIdAndHandoverDate(Long agentUserId, LocalDate handoverDate);

    boolean existsByAgentUserIdAndHandoverDate(Long agentUserId, LocalDate handoverDate);

    /**
     * Inserts today's {@code OPEN} row unless {@code uk_cash_handover_agent_date} already has one. Uses
     * {@code INSERT ... ON DUPLICATE KEY UPDATE id = id}, so a concurrent creator never raises a duplicate-key
     * error (which would mark the caller's transaction rollback-only). Concrete native SQL per schema.
     */
    int insertOpenIfAbsent(
        @Param("agentUserId") Long agentUserId,
        @Param("branchId") Long branchId,
        @Param("handoverDate") LocalDate handoverDate,
        @Param("now") LocalDateTime now,
        @Param("actorId") Long actorId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM #{#entityName} c WHERE c.agentUserId = :agentUserId AND c.handoverDate = :handoverDate")
    Optional<T> lockByAgentUserIdAndHandoverDate(
        @Param("agentUserId") Long agentUserId,
        @Param("handoverDate") LocalDate handoverDate);

    List<T> findByBranchIdAndHandoverDate(Long branchId, LocalDate handoverDate);

    Page<T> searchInternal(
        @Param("from") LocalDate from,
        @Param("to") LocalDate to,
        @Param("status") HandoverStatus status,
        @Param("filterBranch") boolean filterBranch,
        @Param("branchIds") Collection<Long> branchIds,
        @Param("agentUserId") Long agentUserId,
        Pageable pageable);

    default Page<T> search(
        LocalDate from,
        LocalDate to,
        HandoverStatus status,
        Collection<Long> branchIds,
        Long agentUserId,
        Pageable pageable
    ) {
        boolean filterBranch = branchIds != null;
        Collection<Long> safeBranches = (branchIds == null || branchIds.isEmpty()) ? Set.of(-1L) : branchIds;
        return searchInternal(from, to, status, filterBranch, safeBranches, agentUserId, pageable);
    }

    List<T> latestPerAgentInternal(
        @Param("filterBranch") boolean filterBranch,
        @Param("branchIds") Collection<Long> branchIds);

    default List<T> latestPerAgent(Collection<Long> branchIds) {
        boolean filterBranch = branchIds != null;
        Collection<Long> safeBranches = (branchIds == null || branchIds.isEmpty()) ? Set.of(-1L) : branchIds;
        return latestPerAgentInternal(filterBranch, safeBranches);
    }
}
