package com.shreenidhi.microfin.ledger.domain;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.NoRepositoryBean;
import org.springframework.data.repository.query.Param;

/** Shared repository contract for {@code receipt_reversal_request} across both loan schemas. */
@NoRepositoryBean
public interface ReversalRequestRepository<T extends ReversalRequestBase> extends JpaRepository<T, Long> {

    @Query("select r.loanId from #{#entityName} r where r.id = :id")
    Optional<Long> findLoanIdById(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from #{#entityName} r where r.id = :id")
    Optional<T> lockById(@Param("id") Long id);

    Optional<T> findFirstByReceiptIdAndStatus(Long receiptId, ReversalStatus status);

    Page<T> search(
        ReversalStatus status,
        Collection<Long> branchIds,
        Long requestedBy,
        Pageable pageable);
}
