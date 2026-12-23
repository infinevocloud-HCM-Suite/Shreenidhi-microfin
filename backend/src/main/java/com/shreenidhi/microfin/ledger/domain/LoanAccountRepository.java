package com.shreenidhi.microfin.ledger.domain;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.NoRepositoryBean;
import org.springframework.data.repository.query.Param;

/** Shared repository contract for {@code loan_account} across both loan schemas. */
@NoRepositoryBean
public interface LoanAccountRepository<T extends LoanAccountBase>
    extends JpaRepository<T, Long>, JpaSpecificationExecutor<T> {

    Optional<T> findByLoanNumber(String loanNumber);

    Optional<T> findByApplicationId(Long applicationId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from #{#entityName} a where a.id = :id")
    Optional<T> lockById(@Param("id") Long id);

    @Query("select a.id from #{#entityName} a where a.status in :statuses order by a.id asc")
    Page<Long> findIdsByStatusInOrderByIdAsc(
        @Param("statuses") Collection<LoanStatus> statuses, Pageable pageable);

    @Query("select a.id from #{#entityName} a where a.status in :statuses and a.id > :afterId order by a.id asc")
    List<Long> findIdsByStatusInAndIdGreaterThanOrderById(
        @Param("statuses") Collection<LoanStatus> statuses,
        @Param("afterId") Long afterId,
        Pageable pageable);
}
