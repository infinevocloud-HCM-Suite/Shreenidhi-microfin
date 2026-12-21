package com.shreenidhi.microfin.ledger.domain.business;

import com.shreenidhi.microfin.ledger.domain.ReversalRequestRepository;
import com.shreenidhi.microfin.ledger.domain.ReversalStatus;
import java.util.Collection;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Business-loan repository for {@code sn_business.receipt_reversal_request}. */
public interface BusinessReversalRequestRepository extends ReversalRequestRepository<BusinessReversalRequest> {

    @Override
    @Query("select r from BusinessReversalRequest r"
        + " join BusinessLoanAccount l on l.id = r.loanId"
        + " where (:status is null or r.status = :status)"
        + " and (:requestedBy is null or r.requestedBy = :requestedBy)"
        + " and (:branchIds is null or l.branchId in :branchIds)")
    Page<BusinessReversalRequest> search(
        @Param("status") ReversalStatus status,
        @Param("branchIds") Collection<Long> branchIds,
        @Param("requestedBy") Long requestedBy,
        Pageable pageable);
}
