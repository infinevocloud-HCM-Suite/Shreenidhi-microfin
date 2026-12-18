package com.shreenidhi.microfin.business.customers;

import com.shreenidhi.microfin.business.customers.domain.Customer;
import com.shreenidhi.microfin.business.customers.domain.CustomerRepository;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort;
import java.util.Collection;
import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Resolves business customer display names for ledger, receipts, and agent assignment screens. */
@Component
@RequiredArgsConstructor
public class CustomerBorrowerNamePort implements BorrowerNamePort {

    private final CustomerRepository customerRepository;

    @Override
    @Transactional(readOnly = true)
    public Optional<String> nameOf(LoanType loanType, Long borrowerId) {
        if (loanType != LoanType.BUSINESS || borrowerId == null) {
            return Optional.empty();
        }
        return customerRepository.findById(borrowerId).map(Customer::getName);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, String> namesOf(LoanType loanType, Collection<Long> borrowerIds) {
        if (loanType != LoanType.BUSINESS || borrowerIds == null || borrowerIds.isEmpty()) {
            return Collections.emptyMap();
        }
        return customerRepository.findAllByIdIn(borrowerIds).stream()
            .collect(Collectors.toMap(Customer::getId, Customer::getName, (a, b) -> a));
    }
}
