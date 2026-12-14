package com.shreenidhi.microfin.ledger.posting;

import com.shreenidhi.microfin.common.LoanType;
import java.time.LocalDate;
import org.springframework.context.annotation.Fallback;
import org.springframework.stereotype.Component;

/** Default fail-closed {@link LoanOwnership} until T-36 registers the real assignment-backed bean. */
@Component
@Fallback
public class NoLoanOwnership implements LoanOwnership {

    @Override
    public boolean holds(LoanType loanType, Long loanId, Long userId, LocalDate on) {
        return false;
    }
}
