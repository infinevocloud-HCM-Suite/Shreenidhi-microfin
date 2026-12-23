package com.shreenidhi.microfin.business.customers;

import com.shreenidhi.microfin.business.agents.domain.AgentLoanAssignment;
import com.shreenidhi.microfin.business.agents.domain.AgentLoanAssignmentRepository;
import com.shreenidhi.microfin.business.customers.api.CustomerApplicationRow;
import com.shreenidhi.microfin.business.customers.api.CustomerFileResponse;
import com.shreenidhi.microfin.business.customers.api.CustomerGuaranteeRow;
import com.shreenidhi.microfin.business.customers.api.CustomerListRow;
import com.shreenidhi.microfin.business.customers.api.CustomerLoanRow;
import com.shreenidhi.microfin.business.customers.api.CustomerLookupResponse;
import com.shreenidhi.microfin.business.customers.api.CustomerProfileResponse;
import com.shreenidhi.microfin.business.customers.api.CustomerResponse;
import com.shreenidhi.microfin.business.customers.domain.Customer;
import com.shreenidhi.microfin.business.customers.domain.CustomerRepository;
import com.shreenidhi.microfin.business.customers.domain.CustomerStatus;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.identity.IdentityRules;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.security.DataScopes;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.security.ScopeSpecifications;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.pipeline.PipelinePermissions;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import com.shreenidhi.microfin.ledger.posting.PostingService;
import com.shreenidhi.microfin.ledger.posting.api.DuesResponse;
import java.time.Clock;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only query service for business customer list, detail, lookup, and profile. */
@Service
@RequiredArgsConstructor
public class CustomerQueryService {

    private static final int MAX_PAGE_SIZE = 100;

    private final CustomerRepository customerRepository;
    private final BusinessLoanAccountRepository loanAccountRepository;
    private final AgentLoanAssignmentRepository assignmentRepository;
    private final CustomerApplicationsPort customerApplicationsPort;
    private final BranchReadService branchReadService;
    private final StaffReadService staffReadService;
    private final PostingService postingService;
    private final CustomerService customerService;
    private final CustomerFileService customerFileService;
    private final CustomerMapper mapper;
    private final Clock clock;

    /** Parses the list's {@code status} filter; an unknown value is 400 {@code INVALID_FILTER} (spec §7). */
    public static Set<CustomerStatus> parseStatuses(Set<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return Set.of();
        }
        Set<CustomerStatus> parsed = new HashSet<>();
        for (String value : raw) {
            try {
                parsed.add(CustomerStatus.valueOf(value.trim().toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException ex) {
                throw new RuleViolationException("INVALID_FILTER", "Unsupported status filter");
            }
        }
        return parsed;
    }

    @Transactional(readOnly = true)
    public Page<CustomerListRow> list(
        String q,
        Long branchId,
        Set<CustomerStatus> statuses,
        Boolean needsReview,
        int page,
        int size,
        String sort
    ) {
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new RuleViolationException("INVALID_PAGE_SIZE",
                "Page size must be between 1 and " + MAX_PAGE_SIZE);
        }

        String trimmedQ = q == null ? null : q.trim();
        if (trimmedQ != null && !trimmedQ.isEmpty() && trimmedQ.length() < 2) {
            throw new RuleViolationException("INVALID_FILTER", "Search query must be at least 2 characters");
        }

        ScopeFilter scope = DataScopes.filter(CustomerPermissions.VIEW);
        if (branchId != null) {
            scope.assertBranch(branchId);
            scope = scope.narrowToBranch(branchId);
        }

        LocalDate today = AppTime.today(clock);
        Specification<Customer> spec = ScopeSpecifications.of(scope, "branchId", f -> CustomerScope.own(f, today));
        if (statuses != null && !statuses.isEmpty()) {
            spec = spec.and((root, query, cb) -> root.get("status").in(statuses));
        }
        if (needsReview != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("needsReview"), needsReview));
        }
        if (trimmedQ != null && !trimmedQ.isEmpty()) {
            spec = spec.and(searchSpec(trimmedQ));
        }

        Sort sortSpec = resolveSort(sort);
        Page<Customer> customerPage = customerRepository.findAll(spec, PageRequest.of(Math.max(0, page), size, sortSpec));
        if (customerPage.isEmpty()) {
            return customerPage.map(c -> null);
        }

        List<Long> customerIds = customerPage.getContent().stream().map(Customer::getId).toList();
        Set<Long> branchIds = new HashSet<>();
        customerPage.getContent().forEach(c -> branchIds.add(c.getBranchId()));

        Map<Long, Long> activeLoanCounts = new HashMap<>();
        for (Object[] row : loanAccountRepository.countGroupedByBorrowerIdInAndStatusIn(
                customerIds, CustomerReadService.ACTIVE_LOAN_STATUSES)) {
            activeLoanCounts.put((Long) row[0], (Long) row[1]);
        }
        Map<Long, String> branchNames = branchReadService.namesOf(branchIds);
        boolean fullId = mapper.canViewFullId();

        return customerPage.map(c -> mapper.toListRow(
            c,
            branchNames,
            activeLoanCounts.getOrDefault(c.getId(), 0L),
            fullId
        ));
    }

    @Transactional(readOnly = true)
    public CustomerResponse get(Long id) {
        return mapper.toResponse(customerService.loadInViewScope(id));
    }

    @Transactional(readOnly = true)
    public CustomerLookupResponse lookup(String aadhaar, String phone) {
        boolean hasAadhaar = aadhaar != null && !aadhaar.isBlank();
        boolean hasPhone = phone != null && !phone.isBlank();
        if (hasAadhaar == hasPhone) {
            throw new RuleViolationException("INVALID_FILTER",
                "Provide exactly one of aadhaar or phone");
        }

        Optional<Customer> found;
        if (hasAadhaar) {
            String norm = IdentityRules.normalizeAadhaar(aadhaar);
            if (!IdentityRules.isValidAadhaar(norm)) {
                throw new RuleViolationException("INVALID_AADHAAR",
                    "Check the Aadhaar number; it is not valid");
            }
            found = customerRepository.findByAadhaarNumber(norm);
        } else {
            String norm = IdentityRules.normalizePhone(phone);
            if (!IdentityRules.isValidPhone(norm)) {
                throw new RuleViolationException("INVALID_PHONE",
                    "Phone must be 10 digits starting with 6-9");
            }
            found = customerRepository.findByPhoneOrderByNeedsReviewAscIdDesc(norm).stream().findFirst();
        }

        if (found.isEmpty()) {
            return CustomerLookupResponse.notFound();
        }

        Customer c = found.get();
        boolean inScope = CurrentUsers.require().hasAction(CustomerPermissions.VIEW)
            && customerRepository.findOne(
                CustomerScope.viewSpec(AppTime.today(clock)).and((root, query, cb) -> cb.equal(root.get("id"), c.getId()))
            ).isPresent();

        if (!inScope) {
            String branchName = branchReadService.nameOf(c.getBranchId()).orElse("");
            return CustomerLookupResponse.outOfScope(c.getCustomerNumber(), branchName);
        }

        long activeLoans = loanAccountRepository.countByBorrowerIdAndStatusIn(
            c.getId(), CustomerReadService.ACTIVE_LOAN_STATUSES);
        long totalLoans = loanAccountRepository.countByBorrowerId(c.getId());
        return CustomerLookupResponse.inScope(mapper.toSummary(c, activeLoans, totalLoans));
    }

    @Transactional(readOnly = true)
    public CustomerProfileResponse profile(Long id) {
        Customer customer = customerService.loadInViewScope(id);
        CustomerResponse customerDto = mapper.toResponse(customer);
        List<CustomerFileResponse> files = customerFileService.list(id, false);
        boolean canViewApps = CurrentUsers.require().hasAction(PipelinePermissions.PIPELINE_APPLICATION_VIEW);
        List<CustomerApplicationRow> applications = canViewApps
            ? customerApplicationsPort.applicationsOf(id)
            : List.of();
        List<CustomerGuaranteeRow> guarantees = canViewApps && customer.getAadhaarNumber() != null
            ? customerApplicationsPort.guaranteesOf(customer.getAadhaarNumber())
            : List.of();

        List<BusinessLoanAccount> loans = loanAccountRepository.findByBorrowerIdOrderByDisbursedOnDescIdDesc(id);
        if (loans.isEmpty()) {
            return new CustomerProfileResponse(customerDto, files, List.of(), applications, guarantees);
        }

        List<Long> loanIds = loans.stream().map(BusinessLoanAccount::getId).toList();
        Map<Long, AgentLoanAssignment> openByLoan = new HashMap<>();
        Set<Long> userIds = new HashSet<>();
        Set<Long> branchIds = new HashSet<>();
        for (AgentLoanAssignment a : assignmentRepository.findOpenByLoanIdIn(loanIds)) {
            openByLoan.put(a.getLoanId(), a);
            userIds.add(a.getAgentUserId());
        }
        loans.forEach(l -> branchIds.add(l.getBranchId()));

        Map<Long, String> agentNames = staffReadService.displayNames(userIds);
        Map<Long, String> branchNames = branchReadService.namesOf(branchIds);
        LocalDate today = AppTime.today(clock);

        List<CustomerLoanRow> loanRows = loans.stream().map(loan -> {
            AgentLoanAssignment open = openByLoan.get(loan.getId());
            DuesResponse dues = postingService.dues(LoanType.BUSINESS, loan.getId(), today, null, false);
            return new CustomerLoanRow(
                loan.getId(),
                loan.getLoanNumber(),
                branchNames.getOrDefault(loan.getBranchId(), ""),
                loan.getStatus(),
                loan.getPrincipal(),
                loan.getDisbursedOn(),
                loan.getEndDate(),
                open == null ? null : agentNames.get(open.getAgentUserId()),
                dues.totalDue(),
                dues.instalmentOutstanding()
            );
        }).toList();

        return new CustomerProfileResponse(customerDto, files, loanRows, applications, guarantees);
    }

    private static Specification<Customer> searchSpec(String q) {
        String aadhaarNorm = IdentityRules.normalizeAadhaar(q);
        if (aadhaarNorm != null && aadhaarNorm.matches("^[0-9]{12}$")) {
            return (root, query, cb) -> cb.equal(root.get("aadhaarNumber"), aadhaarNorm);
        }
        String phoneNorm = IdentityRules.normalizePhone(q);
        if (phoneNorm != null && phoneNorm.matches("^[0-9]{10}$")) {
            return (root, query, cb) -> cb.equal(root.get("phone"), phoneNorm);
        }
        if (q.contains("/")) {
            String prefix = escapeLike(q.toUpperCase(Locale.ROOT)) + "%";
            return (root, query, cb) -> cb.like(root.get("customerNumber"), prefix, '\\');
        }
        String contains = "%" + escapeLike(q.toLowerCase(Locale.ROOT)) + "%";
        return (root, query, cb) -> cb.like(cb.lower(root.get("name")), contains, '\\');
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static Sort resolveSort(String sort) {
        if (sort == null || sort.isBlank() || "name".equals(sort)) {
            return Sort.by(Sort.Order.asc("name"), Sort.Order.asc("id"));
        }
        return switch (sort) {
            case "customerNumber" -> Sort.by(Sort.Order.asc("customerNumber"), Sort.Order.asc("id"));
            case "createdAt" -> Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));
            default -> throw new RuleViolationException("INVALID_FILTER", "Unsupported sort field: " + sort);
        };
    }
}
