package com.shreenidhi.microfin.business.customers;

import com.shreenidhi.microfin.business.customers.api.CustomerFileSummary;
import com.shreenidhi.microfin.business.customers.api.CustomerSummary;
import com.shreenidhi.microfin.business.customers.domain.Customer;
import com.shreenidhi.microfin.business.customers.domain.CustomerRepository;
import com.shreenidhi.microfin.business.customers.domain.CustomerStatus;
import com.shreenidhi.microfin.common.identity.IdentityRules;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import java.util.Collection;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only customer service exposed to downstream business modules (T-34, T-46, reports). */
@Service
@RequiredArgsConstructor
public class CustomerReadService {

    public static final Set<LoanStatus> ACTIVE_LOAN_STATUSES = EnumSet.of(
        LoanStatus.ACTIVE, LoanStatus.OVERDUE, LoanStatus.NPA);

    private final CustomerRepository customerRepository;
    private final BusinessLoanAccountRepository loanAccountRepository;
    private final CustomerFileService customerFileService;
    private final CustomerMapper mapper;

    /** Internal locked snapshot with unmasked Aadhaar for eligibility & self-guarantee checks (spec §2 rules 1, 11). */
    public record ApplicantSnapshot(
        Long id,
        String name,
        String phone,
        String aadhaarNumber,
        Long branchId,
        CustomerStatus status,
        boolean needsReview
    ) {
    }

    @Transactional
    public Optional<ApplicantSnapshot> lock(Long id) {
        if (id == null) {
            return Optional.empty();
        }
        return customerRepository.findByIdForUpdate(id).map(c -> new ApplicantSnapshot(
            c.getId(),
            c.getName(),
            c.getPhone(),
            c.getAadhaarNumber(),
            c.getBranchId(),
            c.getStatus(),
            c.isNeedsReview()
        ));
    }

    @Transactional(readOnly = true)
    public Optional<Long> findIdByAadhaar(String aadhaar) {
        String normalized = IdentityRules.normalizeAadhaar(aadhaar);
        if (normalized == null) {
            return Optional.empty();
        }
        return customerRepository.findByAadhaarNumber(normalized).map(Customer::getId);
    }

    @Transactional(readOnly = true)
    public List<CustomerFileSummary> activeFilesOf(Long customerId) {
        if (customerId == null) {
            return List.of();
        }
        return customerFileService.listActiveSummaries(customerId);
    }

    @Transactional(readOnly = true)
    public Optional<CustomerSummary> find(Long id) {
        if (id == null) {
            return Optional.empty();
        }
        return customerRepository.findById(id).map(c -> mapper.toSummary(
            c,
            loanAccountRepository.countByBorrowerIdAndStatusIn(c.getId(), ACTIVE_LOAN_STATUSES),
            loanAccountRepository.countByBorrowerId(c.getId())
        ));
    }

    @Transactional(readOnly = true)
    public Map<Long, String> namesOf(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return Collections.emptyMap();
        }
        return customerRepository.findAllByIdIn(ids).stream()
            .collect(Collectors.toMap(Customer::getId, Customer::getName, (a, b) -> a));
    }

    @Transactional(readOnly = true)
    public boolean canApply(Long id) {
        if (id == null) {
            return false;
        }
        return customerRepository.findById(id)
            .map(c -> c.getStatus() == CustomerStatus.ACTIVE)
            .orElse(false);
    }

    @Transactional(readOnly = true)
    public boolean isBlacklistedAadhaar(String aadhaar) {
        String normalized = IdentityRules.normalizeAadhaar(aadhaar);
        if (normalized == null) {
            return false;
        }
        return customerRepository.findByAadhaarNumber(normalized)
            .map(c -> c.getStatus() == CustomerStatus.BLACKLISTED)
            .orElse(false);
    }
}
