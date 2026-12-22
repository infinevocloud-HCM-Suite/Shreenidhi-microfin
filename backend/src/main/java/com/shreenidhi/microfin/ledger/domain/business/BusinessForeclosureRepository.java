package com.shreenidhi.microfin.ledger.domain.business;

import com.shreenidhi.microfin.ledger.domain.ForeclosureRepository;
import com.shreenidhi.microfin.ledger.domain.ForeclosureStatus;
import java.util.Collection;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Business-loan repository for {@code sn_business.foreclosure}. */
public interface BusinessForeclosureRepository extends ForeclosureRepository<BusinessForeclosure> {

    @Override
    @Query("select f from BusinessForeclosure f"
        + " join BusinessLoanAccount l on l.id = f.loanId"
        + " where f.status in :statuses"
        + " and (:branchIds is null or l.branchId in :branchIds)"
        + " and (:requestedBy is null or f.requestedBy = :requestedBy)"
        + " and (:loanIds is null or f.loanId in :loanIds)")
    Page<BusinessForeclosure> search(
        @Param("statuses") Collection<ForeclosureStatus> statuses,
        @Param("branchIds") Collection<Long> branchIds,
        @Param("requestedBy") Long requestedBy,
        @Param("loanIds") Collection<Long> loanIds,
        Pageable pageable);
}
