package com.shreenidhi.microfin.ledger.domain;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.NoRepositoryBean;
import org.springframework.data.repository.query.Param;

/** Shared repository contract for {@code foreclosure} across both loan schemas (T-12 §6). */
@NoRepositoryBean
public interface ForeclosureRepository<T extends ForeclosureBase> extends JpaRepository<T, Long> {

    @Query("select f.loanId from #{#entityName} f where f.id = :id")
    Optional<Long> findLoanIdById(@Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select f from #{#entityName} f where f.id = :id")
    Optional<T> lockById(@Param("id") Long id);

    @Query("select f from #{#entityName} f where f.loanId = :loanId and f.status in ('REQUESTED', 'APPROVED')")
    Optional<T> findOpenByLoanId(@Param("loanId") Long loanId);

    List<T> findByLoanIdOrderByIdDesc(Long loanId);

    Optional<T> findByReceiptId(Long receiptId);

    Page<T> search(
        Collection<ForeclosureStatus> statuses,
        Collection<Long> branchIds,
        Long requestedBy,
        Collection<Long> loanIds,
        Pageable pageable);
}
