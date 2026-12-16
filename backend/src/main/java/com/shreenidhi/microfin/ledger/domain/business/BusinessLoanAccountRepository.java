package com.shreenidhi.microfin.ledger.domain.business;

import com.shreenidhi.microfin.ledger.domain.LoanAccountRepository;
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
}
