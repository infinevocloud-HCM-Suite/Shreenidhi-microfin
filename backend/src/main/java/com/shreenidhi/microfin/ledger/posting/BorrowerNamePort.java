package com.shreenidhi.microfin.ledger.posting;

import com.shreenidhi.microfin.common.LoanType;
import java.util.Optional;

/** Port resolving borrower display names without importing {@code business} or {@code group} modules. */
public interface BorrowerNamePort {

    Optional<String> nameOf(LoanType loanType, Long borrowerId);
}
