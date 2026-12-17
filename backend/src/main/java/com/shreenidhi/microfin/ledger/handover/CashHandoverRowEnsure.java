package com.shreenidhi.microfin.ledger.handover;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.time.AppTime;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Ensures an {@code OPEN} {@code cash_handover} row exists in an isolated {@code REQUIRES_NEW}
 * transaction using {@code INSERT IGNORE} so concurrent callers acquire an InnoDB record lock
 * without gap-lock deadlocks or rollback-only transaction poisoning.
 */
@Component
@RequiredArgsConstructor
class CashHandoverRowEnsure {

    private final EntityManager entityManager;
    private final Clock clock;

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void ensureOpenRow(LoanType loanType, Long agentUserId, Long branchId, LocalDate handoverDate) {
        String table = switch (loanType) {
            case BUSINESS -> "sn_business.cash_handover";
            case GROUP -> "sn_group.cash_handover";
        };
        Long actorId = CurrentUsers.find().map(CurrentUser::userId)
            .or(JobActor::get)
            .orElse(SystemUser.ID);
        LocalDateTime now = AppTime.now(clock);

        entityManager.createNativeQuery(
            "INSERT IGNORE INTO " + table
                + " (agent_user_id, branch_id, handover_date, opening_balance, cash_collected,"
                + " cash_handed, shortfall, status, created_at, created_by)"
                + " VALUES (:agentUserId, :branchId, :handoverDate, 0.00, 0.00, 0.00, 0.00, 'OPEN', :now, :actorId)")
            .setParameter("agentUserId", agentUserId)
            .setParameter("branchId", branchId)
            .setParameter("handoverDate", handoverDate)
            .setParameter("now", now)
            .setParameter("actorId", actorId)
            .executeUpdate();
    }
}
