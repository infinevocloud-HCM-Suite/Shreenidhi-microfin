package com.shreenidhi.microfin.ledger.domain;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.NoRepositoryBean;
import org.springframework.data.repository.query.Param;

/** Shared repository contract for {@code loan_charge} across both loan schemas. */
@NoRepositoryBean
public interface LoanChargeRepository<T extends LoanChargeBase> extends JpaRepository<T, Long> {

    List<T> findByLoanIdOrderByChargedOnAscIdAsc(Long loanId);

    List<T> findByLoanIdAndAmountGreaterThanOrderByChargedOnAscIdAsc(Long loanId, BigDecimal zero);

    List<T> findByLoanIdInOrderByLoanIdAscChargedOnAscIdAsc(Collection<Long> loanIds);

    List<T> findByLoanIdInAndAmountGreaterThanOrderByLoanIdAscChargedOnAscIdAsc(
        Collection<Long> loanIds, BigDecimal zero);

    @Query("select c.reversesChargeId from #{#entityName} c where c.loanId = :loanId and c.reversesChargeId is not null")
    List<Long> findReversedChargeIds(@Param("loanId") Long loanId);

    @Query("select c.reversesChargeId from #{#entityName} c"
        + " where c.loanId in :loanIds and c.reversesChargeId is not null")
    List<Long> findReversedChargeIdsByLoanIdIn(@Param("loanIds") Collection<Long> loanIds);

    boolean existsByLoanIdAndChargeTypeAndPeriodKeyAndInstallmentIdIsNull(
        Long loanId, ChargeType chargeType, String periodKey);

    boolean existsByLoanIdAndChargeTypeAndPeriodKeyAndInstallmentId(
        Long loanId, ChargeType chargeType, String periodKey, Long installmentId);
}
