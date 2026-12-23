package com.shreenidhi.microfin.ledger.domain;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.NoRepositoryBean;

/** Shared repository contract for {@code loan_installment} across both loan schemas. */
@NoRepositoryBean
public interface LoanInstallmentRepository<T extends LoanInstallmentBase> extends JpaRepository<T, Long> {

    List<T> findByLoanIdOrderBySeqNo(Long loanId);

    List<T> findByLoanIdAndStatusNotOrderBySeqNo(Long loanId, InstallmentStatus status);

    List<T> findByLoanIdInOrderByLoanIdAscSeqNoAsc(Collection<Long> loanIds);

    List<T> findByLoanIdInAndStatusNotOrderByLoanIdAscSeqNoAsc(Collection<Long> loanIds, InstallmentStatus status);

    boolean existsByLoanId(Long loanId);
}
