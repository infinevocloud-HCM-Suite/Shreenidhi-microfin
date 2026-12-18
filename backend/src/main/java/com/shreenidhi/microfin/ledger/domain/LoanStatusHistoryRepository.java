package com.shreenidhi.microfin.ledger.domain;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.NoRepositoryBean;

/** Shared repository contract for {@code loan_status_history} across both loan schemas. */
@NoRepositoryBean
public interface LoanStatusHistoryRepository<T extends LoanStatusHistoryBase> extends JpaRepository<T, Long> {

    List<T> findByLoanIdOrderByChangedAtAsc(Long loanId);

    List<T> findByLoanIdOrderByChangedAtDescIdDesc(Long loanId);
}
