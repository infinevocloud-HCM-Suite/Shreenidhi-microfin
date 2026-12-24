package com.shreenidhi.microfin.group.members;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.identity.IdentityRules;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.security.DataScopes;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.security.ScopeSpecifications;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.group.members.api.MemberFileResponse;
import com.shreenidhi.microfin.group.members.api.MemberListRow;
import com.shreenidhi.microfin.group.members.api.MemberLoanRow;
import com.shreenidhi.microfin.group.members.api.MemberLookupMatch;
import com.shreenidhi.microfin.group.members.api.MemberLookupResponse;
import com.shreenidhi.microfin.group.members.api.MemberProfileResponse;
import com.shreenidhi.microfin.group.members.api.MemberResponse;
import com.shreenidhi.microfin.group.members.domain.Member;
import com.shreenidhi.microfin.group.members.domain.MemberRepository;
import com.shreenidhi.microfin.group.members.domain.MemberStatus;
import com.shreenidhi.microfin.group.members.domain.Nominee;
import com.shreenidhi.microfin.group.members.domain.NomineeRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccount;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccountRepository;
import com.shreenidhi.microfin.ledger.posting.PostingService;
import com.shreenidhi.microfin.ledger.posting.api.DuesResponse;
import java.time.Clock;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only query service for group member list, detail, lookup, and profile. */
@Service
@RequiredArgsConstructor
public class MemberQueryService {

    private static final int MAX_PAGE_SIZE = 100;

    private final MemberRepository memberRepository;
    private final NomineeRepository nomineeRepository;
    private final GroupLoanAccountRepository loanAccountRepository;
    private final BranchReadService branchReadService;
    private final PostingService postingService;
    private final MemberService memberService;
    private final MemberFileService memberFileService;
    private final MemberMapper mapper;
    private final Clock clock;

    /** Parses the list's {@code status} filter; an unknown value is 400 {@code INVALID_FILTER}. */
    public static Set<MemberStatus> parseStatuses(Set<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return Set.of();
        }
        Set<MemberStatus> parsed = new HashSet<>();
        for (String value : raw) {
            try {
                parsed.add(MemberStatus.valueOf(value.trim().toUpperCase(Locale.ROOT)));
            } catch (IllegalArgumentException ex) {
                throw new RuleViolationException("INVALID_FILTER", "Unsupported status filter");
            }
        }
        return parsed;
    }

    @Transactional(readOnly = true)
    public Page<MemberListRow> list(
        String q,
        Long branchId,
        Set<MemberStatus> statuses,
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

        ScopeFilter scope = DataScopes.filter(MemberPermissions.VIEW);
        if (branchId != null) {
            scope.assertBranch(branchId);
            scope = scope.narrowToBranch(branchId);
        }

        Specification<Member> spec = ScopeSpecifications.of(scope, "branchId", MemberScope::own);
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
        Page<Member> memberPage = memberRepository.findAll(spec, PageRequest.of(Math.max(0, page), size, sortSpec));
        if (memberPage.isEmpty()) {
            return memberPage.map(m -> null);
        }

        List<Long> memberIds = memberPage.getContent().stream().map(Member::getId).toList();
        Set<Long> branchIds = new HashSet<>();
        memberPage.getContent().forEach(m -> branchIds.add(m.getBranchId()));

        Map<Long, Long> activeLoanCounts = new HashMap<>();
        for (Object[] row : loanAccountRepository.countGroupedByBorrowerIdInAndStatusIn(
                memberIds, MemberReadService.ACTIVE_LOAN_STATUSES)) {
            activeLoanCounts.put((Long) row[0], (Long) row[1]);
        }
        Map<Long, String> branchNames = branchReadService.namesOf(branchIds);
        boolean fullId = mapper.canViewFullId();

        return memberPage.map(m -> mapper.toListRow(
            m,
            branchNames,
            activeLoanCounts.getOrDefault(m.getId(), 0L),
            fullId
        ));
    }

    @Transactional(readOnly = true)
    public MemberResponse get(Long id) {
        Member member = memberService.loadInViewScope(id);
        Nominee nominee = nomineeRepository.findByMemberId(id).orElse(null);
        return mapper.toResponse(member, nominee);
    }

    @Transactional(readOnly = true)
    public MemberProfileResponse profile(Long id) {
        Member member = memberService.loadInViewScope(id);
        Nominee nominee = nomineeRepository.findByMemberId(id).orElse(null);
        MemberResponse memberResponse = mapper.toResponse(member, nominee);
        List<MemberFileResponse> files = memberFileService.list(id, false);

        List<GroupLoanAccount> loans = loanAccountRepository.findByBorrowerIdOrderByDisbursedOnDescIdDesc(id);
        if (loans.isEmpty()) {
            return new MemberProfileResponse(memberResponse, files, List.of());
        }

        Set<Long> branchIds = new HashSet<>();
        loans.forEach(l -> branchIds.add(l.getBranchId()));
        Map<Long, String> branchNames = branchReadService.namesOf(branchIds);

        LocalDate today = AppTime.today(clock);
        List<MemberLoanRow> loanRows = loans.stream().map(loan -> {
            DuesResponse dues = postingService.dues(LoanType.GROUP, loan.getId(), today, null, false);
            return new MemberLoanRow(
                loan.getId(),
                loan.getLoanNumber(),
                branchNames.get(loan.getBranchId()),
                loan.getStatus(),
                loan.getPrincipal(),
                loan.getDisbursedOn(),
                loan.getEndDate(),
                dues.totalDue(),
                dues.instalmentOutstanding()
            );
        }).toList();

        return new MemberProfileResponse(memberResponse, files, loanRows);
    }

    @Transactional(readOnly = true)
    public MemberLookupResponse lookup(String rawAadhaar, String rawPhone) {
        boolean hasAadhaar = rawAadhaar != null && !rawAadhaar.isBlank();
        boolean hasPhone = rawPhone != null && !rawPhone.isBlank();
        if (hasAadhaar == hasPhone) {
            throw new RuleViolationException("INVALID_FILTER",
                "Provide exactly one of aadhaar or phone");
        }

        List<Member> hits;
        if (hasAadhaar) {
            String aadhaar = IdentityRules.normalizeAadhaar(rawAadhaar);
            if (!IdentityRules.isValidAadhaar(aadhaar)) {
                throw new RuleViolationException("INVALID_AADHAAR",
                    "Check the Aadhaar number; it is not valid");
            }
            hits = memberRepository.findByAadhaarNumber(aadhaar).map(List::of).orElse(List.of());
        } else {
            String phone = IdentityRules.normalizePhone(rawPhone);
            if (!IdentityRules.isValidPhone(phone)) {
                throw new RuleViolationException("INVALID_PHONE",
                    "Phone must be 10 digits starting with 6-9");
            }
            hits = memberRepository.findTop5ByPhoneOrderByNeedsReviewAscIdDesc(phone);
        }

        if (hits.isEmpty()) {
            return new MemberLookupResponse(false, List.of());
        }

        boolean hasView = CurrentUsers.require().hasAction(MemberPermissions.VIEW);
        ScopeFilter viewScope = hasView ? DataScopes.filter(MemberPermissions.VIEW) : null;
        boolean fullId = mapper.canViewFullId();

        List<MemberLookupMatch> matches = hits.stream().map(m -> {
            String branchName = branchReadService.nameOf(m.getBranchId()).orElse("");
            boolean inScope = viewScope != null && memberRepository.findOne(
                ScopeSpecifications.<Member>of(viewScope, "branchId", MemberScope::own)
                    .and((root, query, cb) -> cb.equal(root.get("id"), m.getId()))
            ).isPresent();
            if (!inScope) {
                return new MemberLookupMatch(false, null, m.getMemberNumber(), branchName);
            }
            long activeLoans = loanAccountRepository.countByBorrowerIdAndStatusIn(
                m.getId(), MemberReadService.ACTIVE_LOAN_STATUSES);
            long totalLoans = loanAccountRepository.countByBorrowerId(m.getId());
            return new MemberLookupMatch(
                true,
                mapper.toSummary(m, branchName, activeLoans, totalLoans, fullId),
                m.getMemberNumber(),
                branchName
            );
        }).toList();

        return new MemberLookupResponse(true, matches);
    }

    private static Specification<Member> searchSpec(String q) {
        String digits = q.replaceAll("[\\s-]+", "");
        if (digits.matches("^[0-9]{12}$")) {
            return (root, query, cb) -> cb.equal(root.get("aadhaarNumber"), digits);
        }
        String phone = IdentityRules.normalizePhone(q);
        if (IdentityRules.isValidPhone(phone)) {
            return (root, query, cb) -> cb.equal(root.get("phone"), phone);
        }
        if (q.contains("/")) {
            String escaped = escapeLike(q.toUpperCase(Locale.ROOT));
            return (root, query, cb) -> cb.like(cb.upper(root.get("memberNumber")), escaped + "%", '\\');
        }
        String escaped = escapeLike(q.toLowerCase(Locale.ROOT));
        return (root, query, cb) -> cb.or(
            cb.like(cb.lower(root.get("firstName")), "%" + escaped + "%", '\\'),
            cb.like(cb.lower(cb.coalesce(root.get("lastName"), "")), "%" + escaped + "%", '\\')
        );
    }

    private static String escapeLike(String raw) {
        return raw.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static Sort resolveSort(String sort) {
        if (sort == null || sort.isBlank() || "firstName".equals(sort) || "name".equals(sort)) {
            return Sort.by(Sort.Order.asc("firstName"), Sort.Order.asc("lastName"), Sort.Order.asc("id"));
        }
        return switch (sort) {
            case "memberNumber" -> Sort.by(Sort.Order.asc("memberNumber"), Sort.Order.asc("id"));
            case "createdAt" -> Sort.by(Sort.Order.desc("createdAt"), Sort.Order.desc("id"));
            default -> throw new RuleViolationException("INVALID_FILTER", "Unsupported sort field: " + sort);
        };
    }
}
