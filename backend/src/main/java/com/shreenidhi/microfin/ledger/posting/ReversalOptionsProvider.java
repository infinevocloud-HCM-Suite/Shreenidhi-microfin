package com.shreenidhi.microfin.ledger.posting;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.ledger.domain.LoanAccountBase;
import com.shreenidhi.microfin.ledger.domain.LoanReceiptBase;
import com.shreenidhi.microfin.ledger.posting.api.ReceiptResponse.ReversalOptions;

/** Supplies reversal eligibility options for a receipt view (implemented by {@code ReversalQueryService}). */
public interface ReversalOptionsProvider {

    ReversalOptions optionsFor(LoanType loanType, LoanReceiptBase receipt, LoanAccountBase loan, CurrentUser user);
}
