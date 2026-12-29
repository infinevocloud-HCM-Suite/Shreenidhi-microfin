package com.shreenidhi.microfin.ledger.domain.group;

import com.shreenidhi.microfin.ledger.domain.LoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link GroupLoanAccount}. */
public interface GroupLoanAccountRepository extends LoanAccountRepository<GroupLoanAccount> {

    List<GroupLoanAccount> findByBorrowerIdOrderByDisbursedOnDescIdDesc(Long borrowerId);

    long countByBorrowerId(Long borrowerId);

    long countByBorrowerIdAndStatusIn(Long borrowerId, Collection<LoanStatus> statuses);

    @Query("SELECT a.borrowerId, COUNT(a) FROM GroupLoanAccount a WHERE a.borrowerId IN :borrowerIds AND a.status IN :statuses GROUP BY a.borrowerId")
    List<Object[]> countGroupedByBorrowerIdInAndStatusIn(
        @Param("borrowerIds") Collection<Long> borrowerIds,
        @Param("statuses") Collection<LoanStatus> statuses);
}
