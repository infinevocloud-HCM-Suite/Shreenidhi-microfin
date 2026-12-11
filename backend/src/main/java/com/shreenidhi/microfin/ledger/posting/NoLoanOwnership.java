package com.shreenidhi.microfin.ledger.posting;

import com.shreenidhi.microfin.common.LoanType;
import java.time.LocalDate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.stereotype.Component;

/** Default fail-closed {@link LoanOwnership} until T-36 registers the real assignment-backed bean. */
@Component
@ConditionalOnMissingBean(LoanOwnership.class)
public class NoLoanOwnership implements LoanOwnership {

    @Override
    public boolean holds(LoanType loanType, Long loanId, Long userId, LocalDate on) {
        return false;
    }
}
