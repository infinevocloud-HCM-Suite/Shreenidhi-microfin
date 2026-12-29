package com.shreenidhi.microfin.ledger.posting;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort.BorrowerSummary;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Loan-type-specific source for borrower display names and summaries. */
public interface BorrowerNameSource {

    LoanType supports();

    Optional<String> nameOf(Long borrowerId);

    Map<Long, String> namesOf(Collection<Long> borrowerIds);

    Map<Long, BorrowerSummary> detailsOf(Collection<Long> borrowerIds);

    Set<Long> matchingIds(String q);
}
