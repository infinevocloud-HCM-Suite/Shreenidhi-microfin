package com.shreenidhi.microfin.ledger.domain;

import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.repository.NoRepositoryBean;

/** Shared repository contract for {@code loan_allocation} across both loan schemas. */
@NoRepositoryBean
public interface LoanAllocationRepository<T extends LoanAllocationBase> extends JpaRepository<T, Long> {

    List<T> findByReceiptId(Long receiptId);

    List<T> findByInstallmentId(Long installmentId);

    List<T> findByChargeIdIn(Collection<Long> chargeIds);

    List<T> findByReceiptIdIn(Collection<Long> receiptIds);
}
