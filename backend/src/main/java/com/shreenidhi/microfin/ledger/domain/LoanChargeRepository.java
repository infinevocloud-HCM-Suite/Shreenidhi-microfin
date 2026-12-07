package com.shreenidhi.microfin.ledger.domain;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.NoRepositoryBean;

/** Shared repository contract for {@code loan_charge} across both loan schemas. */
@NoRepositoryBean
public interface LoanChargeRepository<T extends LoanChargeBase> extends JpaRepository<T, Long> {

    List<T> findByLoanIdOrderByChargedOnAscIdAsc(Long loanId);
}
