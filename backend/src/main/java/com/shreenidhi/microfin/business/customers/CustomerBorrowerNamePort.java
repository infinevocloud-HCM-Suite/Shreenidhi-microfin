package com.shreenidhi.microfin.business.customers;

import com.shreenidhi.microfin.business.customers.domain.Customer;
import com.shreenidhi.microfin.business.customers.domain.CustomerRepository;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort;
import com.shreenidhi.microfin.ledger.posting.BorrowerNameSource;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Resolves business customer display names for ledger, receipts, and agent assignment screens. */
@Component
@RequiredArgsConstructor
public class CustomerBorrowerNamePort implements BorrowerNamePort, BorrowerNameSource {

    private static final int SEARCH_LIMIT = 500;

    private final CustomerRepository customerRepository;

    @Override
    public LoanType supports() {
        return LoanType.BUSINESS;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<String> nameOf(Long borrowerId) {
        return nameOf(LoanType.BUSINESS, borrowerId);
    }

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
    public Map<Long, String> namesOf(Collection<Long> borrowerIds) {
        return namesOf(LoanType.BUSINESS, borrowerIds);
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

    @Override
    @Transactional(readOnly = true)
    public Map<Long, BorrowerSummary> detailsOf(Collection<Long> borrowerIds) {
        return detailsOf(LoanType.BUSINESS, borrowerIds);
    }

    @Override
    @Transactional(readOnly = true)
    public Map<Long, BorrowerSummary> detailsOf(LoanType loanType, Collection<Long> borrowerIds) {
        if (loanType != LoanType.BUSINESS || borrowerIds == null || borrowerIds.isEmpty()) {
            return Map.of();
        }
        return customerRepository.findAllByIdIn(borrowerIds).stream()
            .collect(Collectors.toMap(
                Customer::getId,
                c -> new BorrowerSummary(c.getId(), c.getCustomerNumber(), c.getName(), c.getPhone()),
                (a, b) -> a));
    }

    @Override
    @Transactional(readOnly = true)
    public Set<Long> matchingIds(String q) {
        return matchingIds(LoanType.BUSINESS, q);
    }

    @Override
    @Transactional(readOnly = true)
    public Set<Long> matchingIds(LoanType loanType, String q) {
        if (loanType != LoanType.BUSINESS || q == null) {
            return Set.of();
        }
        String trimmed = q.trim();
        if (trimmed.isEmpty()) {
            return Set.of();
        }
        boolean digitsOnly = trimmed.chars().allMatch(Character::isDigit);
        String escaped = escapeLike(trimmed);
        PageRequest limit = PageRequest.of(0, SEARCH_LIMIT);
        List<Long> ids;
        if (digitsOnly) {
            if (trimmed.length() < 3) {
                return Set.of();
            }
            ids = customerRepository.findIdsByDigitsQuery(escaped + "%", limit);
        } else {
            ids = customerRepository.findIdsByTextQuery(
                "%" + escaped.toLowerCase(Locale.ROOT) + "%",
                escaped + "%",
                limit);
        }
        return ids.isEmpty() ? Set.of() : new LinkedHashSet<>(ids);
    }

    private static String escapeLike(String raw) {
        return raw.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }
}
