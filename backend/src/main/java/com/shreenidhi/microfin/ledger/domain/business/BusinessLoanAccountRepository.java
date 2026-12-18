package com.shreenidhi.microfin.ledger.domain.business;

import com.shreenidhi.microfin.ledger.domain.LoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link BusinessLoanAccount}. */
public interface BusinessLoanAccountRepository
    extends LoanAccountRepository<BusinessLoanAccount>, JpaSpecificationExecutor<BusinessLoanAccount> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT a FROM BusinessLoanAccount a WHERE a.id IN :ids ORDER BY a.id ASC")
    List<BusinessLoanAccount> lockAllByIdInOrderByIdAsc(@Param("ids") Collection<Long> ids);

    Optional<BusinessLoanAccount> findFirstByBorrowerIdAndBranchIdOrderByDisbursedOnDescIdDesc(
        Long borrowerId, Long branchId);

    List<BusinessLoanAccount> findByBorrowerIdOrderByDisbursedOnDescIdDesc(Long borrowerId);

    long countByBorrowerId(Long borrowerId);

    long countByBorrowerIdAndStatusIn(Long borrowerId, Collection<LoanStatus> statuses);

    @Query("SELECT a.borrowerId, COUNT(a) FROM BusinessLoanAccount a WHERE a.borrowerId IN :borrowerIds AND a.status IN :statuses GROUP BY a.borrowerId")
    List<Object[]> countGroupedByBorrowerIdInAndStatusIn(
        @Param("borrowerIds") Collection<Long> borrowerIds,
        @Param("statuses") Collection<LoanStatus> statuses);
}
