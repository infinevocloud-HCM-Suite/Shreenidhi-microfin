package com.shreenidhi.microfin.ledger.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.NoRepositoryBean;
import org.springframework.data.repository.query.Param;

/** Shared repository contract for {@code loan_installment} across both loan schemas. */
@NoRepositoryBean
public interface LoanInstallmentRepository<T extends LoanInstallmentBase> extends JpaRepository<T, Long> {

    List<T> findByLoanIdOrderBySeqNo(Long loanId);

    List<T> findByLoanIdAndStatusNotOrderBySeqNo(Long loanId, InstallmentStatus status);

    List<T> findByLoanIdInOrderByLoanIdAscSeqNoAsc(Collection<Long> loanIds);

    List<T> findByLoanIdInAndStatusNotOrderByLoanIdAscSeqNoAsc(Collection<Long> loanIds, InstallmentStatus status);

    boolean existsByLoanId(Long loanId);

    @Query("""
        SELECT i.loanId as loanId,
               coalesce(sum(case when i.status <> com.shreenidhi.microfin.ledger.domain.InstallmentStatus.PAID
                   and i.dueDate = :today then (i.amountDue - i.paidAmount) else 0.00 end), 0.00) as todayEmiDue,
               coalesce(sum(case when i.status <> com.shreenidhi.microfin.ledger.domain.InstallmentStatus.PAID
                   and i.dueDate < :today then (i.amountDue - i.paidAmount) else 0.00 end), 0.00) as overdueEarlierDue,
               coalesce(sum(case when i.status <> com.shreenidhi.microfin.ledger.domain.InstallmentStatus.PAID
                   then (i.amountDue - i.paidAmount) else 0.00 end), 0.00) as instalmentOutstanding,
               min(case when i.status <> com.shreenidhi.microfin.ledger.domain.InstallmentStatus.PAID
                   then i.dueDate end) as nextDueDate,
               coalesce(sum(case when i.status <> com.shreenidhi.microfin.ledger.domain.InstallmentStatus.PAID
                   and i.dueDate < :today and i.amountDue > i.paidAmount then 1 else 0 end), 0) as overdueInstalments,
               coalesce(max(case when i.dueDate > :today and i.paidAmount > 0.00 then 1 else 0 end), 0) as hasFuturePaidFlag
          FROM #{#entityName} i
         WHERE i.loanId in :loanIds
         GROUP BY i.loanId
        """)
    List<LoanInstallmentAggregate> aggregateDuesByLoanIdIn(
        @Param("loanIds") Collection<Long> loanIds,
        @Param("today") LocalDate today);

    /** Aggregated per-loan instalment dues and advance-payment flag (T-20 rule 6). */
    interface LoanInstallmentAggregate {
        Long getLoanId();

        BigDecimal getTodayEmiDue();

        BigDecimal getOverdueEarlierDue();

        BigDecimal getInstalmentOutstanding();

        LocalDate getNextDueDate();

        Long getOverdueInstalments();

        Integer getHasFuturePaidFlag();
    }
}
