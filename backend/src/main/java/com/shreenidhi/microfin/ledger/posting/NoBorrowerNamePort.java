package com.shreenidhi.microfin.ledger.posting;

import com.shreenidhi.microfin.common.LoanType;
import java.util.Optional;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.stereotype.Component;

/** Default empty {@link BorrowerNamePort} until T-33 / T-41 register customer/member implementations. */
@Component
@ConditionalOnMissingBean(BorrowerNamePort.class)
public class NoBorrowerNamePort implements BorrowerNamePort {

    @Override
    public Optional<String> nameOf(LoanType loanType, Long borrowerId) {
        return Optional.empty();
    }
}
