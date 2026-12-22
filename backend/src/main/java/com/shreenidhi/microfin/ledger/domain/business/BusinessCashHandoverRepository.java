package com.shreenidhi.microfin.ledger.domain.business;

import com.shreenidhi.microfin.ledger.domain.CashHandoverRepository;
import com.shreenidhi.microfin.ledger.domain.HandoverStatus;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link BusinessCashHandover}. */
public interface BusinessCashHandoverRepository extends CashHandoverRepository<BusinessCashHandover> {

    @Override
    @Query("""
        SELECT c FROM BusinessCashHandover c
        WHERE c.handoverDate BETWEEN :from AND :to
          AND (:status IS NULL OR c.status = :status)
          AND (:filterBranch = false OR c.branchId IN :branchIds)
          AND (:agentUserId IS NULL OR c.agentUserId = :agentUserId)
        """)
    Page<BusinessCashHandover> searchInternal(
        @Param("from") LocalDate from,
        @Param("to") LocalDate to,
        @Param("status") HandoverStatus status,
        @Param("filterBranch") boolean filterBranch,
        @Param("branchIds") Collection<Long> branchIds,
        @Param("agentUserId") Long agentUserId,
        Pageable pageable);

    @Override
    @Query("""
        SELECT c FROM BusinessCashHandover c
        WHERE c.status <> com.shreenidhi.microfin.ledger.domain.HandoverStatus.OPEN
          AND c.handoverDate = (
              SELECT MAX(c2.handoverDate) FROM BusinessCashHandover c2
              WHERE c2.agentUserId = c.agentUserId
                AND c2.status <> com.shreenidhi.microfin.ledger.domain.HandoverStatus.OPEN
          )
          AND (:filterBranch = false OR c.branchId IN :branchIds)
        """)
    List<BusinessCashHandover> latestPerAgentInternal(
        @Param("filterBranch") boolean filterBranch,
        @Param("branchIds") Collection<Long> branchIds);

    @Override
    @Modifying
    @Query(nativeQuery = true, value = """
        INSERT INTO sn_business.cash_handover
            (agent_user_id, branch_id, handover_date, opening_balance, cash_collected, cash_handed, shortfall,
             status, created_at, created_by)
        VALUES (:agentUserId, :branchId, :handoverDate, 0.00, 0.00, 0.00, 0.00, 'OPEN', :now, :actorId)
        ON DUPLICATE KEY UPDATE id = id
        """)
    int insertOpenIfAbsent(
        @Param("agentUserId") Long agentUserId,
        @Param("branchId") Long branchId,
        @Param("handoverDate") LocalDate handoverDate,
        @Param("now") LocalDateTime now,
        @Param("actorId") Long actorId);
}
