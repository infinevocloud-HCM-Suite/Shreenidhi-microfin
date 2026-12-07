package com.shreenidhi.microfin.ledger.domain;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.NoRepositoryBean;

/** Shared repository contract for {@code loan_receipt} across both loan schemas. */
@NoRepositoryBean
public interface LoanReceiptRepository<T extends LoanReceiptBase> extends JpaRepository<T, Long> {

    Optional<T> findByRequestId(String requestId);

    Optional<T> findByReceiptNumber(String receiptNumber);

    List<T> findByLoanIdOrderByReceiptDateAscIdAsc(Long loanId);
}
