package com.shreenidhi.microfin.core.masters;

import static com.shreenidhi.microfin.core.masters.LocationSupport.likeContains;
import static com.shreenidhi.microfin.core.masters.LocationSupport.saveWithConflictMapping;
import static com.shreenidhi.microfin.core.masters.LocationSupport.toCountMap;
import static com.shreenidhi.microfin.core.masters.LocationSupport.toOffset;
import static com.shreenidhi.microfin.core.masters.LocationSupport.validatePageQuery;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.error.RuleViolation;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.auth.RevokeReason;
import com.shreenidhi.microfin.core.identity.AfterCommitRevoker;
import com.shreenidhi.microfin.core.identity.domain.UserBranchRepository;
import com.shreenidhi.microfin.core.masters.LocationSupport.ValidatedPage;
import com.shreenidhi.microfin.core.masters.api.BranchListQuery;
import com.shreenidhi.microfin.core.masters.api.BranchRequest;
import com.shreenidhi.microfin.core.masters.api.BranchUpdateRequest;
import com.shreenidhi.microfin.core.masters.api.BranchView;
import com.shreenidhi.microfin.core.masters.domain.Branch;
import com.shreenidhi.microfin.core.masters.domain.BranchRepository;
import com.shreenidhi.microfin.core.masters.domain.Region;
import com.shreenidhi.microfin.core.masters.domain.RegionRepository;
import com.shreenidhi.microfin.core.masters.domain.State;
import com.shreenidhi.microfin.core.numbers.domain.NumberSequenceRepository;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Service managing branch masters, type narrowing, session revocation, and module stats (T-23 rules 2–23). */
@Slf4j
@Service
@RequiredArgsConstructor
public class BranchService {

    private static final Sort DEFAULT_SORT = Sort.by(Sort.Order.asc("name"), Sort.Order.asc("id"));

    private final BranchRepository branchRepository;
    private final RegionRepository regionRepository;
    private final UserBranchRepository userBranchRepository;
    private final NumberSequenceRepository numberSequenceRepository;
    private final AuditLogService auditLogService;
    private final AfterCommitRevoker afterCommitRevoker;
    private final List<BranchChangeGuard> branchChangeGuards;
    private final List<BranchStatsContributor> branchStatsContributors;

    @Transactional(readOnly = true)
    public Page<BranchView> page(BranchListQuery query) {
        ValidatedPage vp = validatePageQuery(query.q(), query.page(), query.size(), DEFAULT_SORT);
        Specification<Branch> spec = buildSpec(
            vp.q(), query.stateId(), query.regionId(), query.branchType(), query.active());
        Page<Branch> page = branchRepository.findAll(spec, vp.pageable());
        List<Long> ids = page.getContent().stream().map(Branch::getId).toList();
        Map<Long, Long> userCounts = ids.isEmpty()
            ? Map.of()
            : toCountMap(userBranchRepository.countActiveUsersByBranchIds(ids));
        Map<Long, Long> openLoans = ids.isEmpty() ? null : computeOpenLoans(ids);
        return page.map(b -> toView(
            b,
            b.getRegion(),
            b.getRegion().getState(),
            userCounts.getOrDefault(b.getId(), 0L),
            openLoans == null ? null : openLoans.getOrDefault(b.getId(), 0L)));
    }

    @Transactional(readOnly = true)
    public BranchView get(Long id) {
        Branch branch = branchRepository.findByIdWithParents(id)
            .orElseThrow(() -> new NotFoundException("Branch", id));
        return toSingleView(branch, branch.getRegion(), branch.getRegion().getState());
    }

    @Transactional
    public BranchView create(BranchRequest req) {
        List<FieldValidationError> errors = new ArrayList<>();
        String code = LocationRules.collect(() -> LocationRules.normaliseCode(req.code()), errors);
        String name = LocationRules.collect(() -> LocationRules.normaliseName(req.name()), errors);
        String address = LocationRules.collect(() -> LocationRules.normaliseAddress(req.address()), errors);
        String phone = LocationRules.collect(() -> LocationRules.normalisePhone(req.phone()), errors);
        String receiptPrefix = LocationRules.collect(() -> LocationRules.normalisePrefix(req.receiptPrefix()), errors);
        if (!errors.isEmpty()) {
            throw new FieldValidationException(errors);
        }

        // Lock the parent so a concurrent region deactivate cannot leave this branch under an inactive region.
        regionRepository.lockById(req.regionId());
        Region region = regionRepository.findByIdWithState(req.regionId())
            .orElseThrow(() -> new NotFoundException("Region", req.regionId()));
        if (!region.isActive()) {
            throw parentInactiveException();
        }

        if (branchRepository.existsByCodeIgnoreCase(code)) {
            throw new ConflictException("BRANCH_CODE_TAKEN", "Branch code already exists: " + code);
        }
        if (branchRepository.existsByRegionIdAndNameAndLoanType(region.getId(), name, req.branchType())) {
            throw new ConflictException("BRANCH_NAME_TAKEN", "Branch name already exists in region for type");
        }
        if (receiptPrefix != null && branchRepository.existsByReceiptPrefix(receiptPrefix)) {
            throw new ConflictException("RECEIPT_PREFIX_TAKEN", "Receipt prefix already exists: " + receiptPrefix);
        }

        Branch branch = new Branch();
        branch.setRegionId(region.getId());
        branch.setCode(code);
        branch.setName(name);
        branch.setLoanType(req.branchType());
        branch.setAddress(address);
        branch.setPhone(phone);
        branch.setReceiptPrefix(receiptPrefix);
        branch.setActive(true);
        Branch saved = saveBranch(branch);

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("code", saved.getCode());
        after.put("name", saved.getName());
        after.put("regionId", saved.getRegionId());
        after.put("branchType", saved.getLoanType());
        after.put("address", saved.getAddress());
        after.put("phone", saved.getPhone());
        after.put("receiptPrefix", saved.getReceiptPrefix());
        after.put("active", saved.isActive());
        auditLogService.record(new AuditEvent("sn_core", "branch", saved.getId(), AuditAction.INSERT, null, after, null));

        Map<Long, Long> openLoans = computeOpenLoans(List.of(saved.getId()));
        return toView(
            saved,
            region,
            region.getState(),
            0L,
            openLoans == null ? null : openLoans.getOrDefault(saved.getId(), 0L));
    }

    @Transactional
    public BranchView update(Long id, BranchUpdateRequest req) {
        Branch branch = branchRepository.lockById(id)
            .orElseThrow(() -> new NotFoundException("Branch", id));

        List<FieldValidationError> errors = new ArrayList<>();
        String name = LocationRules.collect(() -> LocationRules.normaliseName(req.name()), errors);
        String address = LocationRules.collect(() -> LocationRules.normaliseAddress(req.address()), errors);
        String phone = LocationRules.collect(() -> LocationRules.normalisePhone(req.phone()), errors);
        String receiptPrefix = LocationRules.collect(() -> LocationRules.normalisePrefix(req.receiptPrefix()), errors);
        if (!errors.isEmpty()) {
            throw new FieldValidationException(errors);
        }

        boolean regionChanged = !Objects.equals(branch.getRegionId(), req.regionId());
        if (regionChanged) {
            regionRepository.lockById(req.regionId());
        }
        Region targetRegion = regionRepository.findByIdWithState(req.regionId())
            .orElseThrow(() -> new NotFoundException("Region", req.regionId()));
        if (regionChanged && !targetRegion.isActive()) {
            throw parentInactiveException();
        }

        validateBranchTypeNarrowing(id, branch.getLoanType(), req.branchType());

        if (branchRepository.existsByRegionIdAndNameAndLoanTypeAndIdNot(req.regionId(), name, req.branchType(), id)) {
            throw new ConflictException("BRANCH_NAME_TAKEN", "Branch name already exists in region for type");
        }
        if (receiptPrefix != null && branchRepository.existsByReceiptPrefixAndIdNot(receiptPrefix, id)) {
            throw new ConflictException("RECEIPT_PREFIX_TAKEN", "Receipt prefix already exists: " + receiptPrefix);
        }

        Map<String, Object> before = new LinkedHashMap<>();
        Map<String, Object> after = new LinkedHashMap<>();
        recordIfChanged(before, after, "name", branch.getName(), name);
        recordIfChanged(before, after, "regionId", branch.getRegionId(), req.regionId());
        recordIfChanged(before, after, "branchType", branch.getLoanType(), req.branchType());
        recordIfChanged(before, after, "address", branch.getAddress(), address);
        recordIfChanged(before, after, "phone", branch.getPhone(), phone);
        recordIfChanged(before, after, "receiptPrefix", branch.getReceiptPrefix(), receiptPrefix);

        Branch saved = branch;
        if (!after.isEmpty()) {
            branch.setName(name);
            branch.setRegionId(req.regionId());
            branch.setLoanType(req.branchType());
            branch.setAddress(address);
            branch.setPhone(phone);
            branch.setReceiptPrefix(receiptPrefix);
            saved = saveBranch(branch);
            auditLogService.record(new AuditEvent(
                "sn_core", "branch", saved.getId(), AuditAction.UPDATE, before, after, null));
        }

        return toSingleView(saved, targetRegion, targetRegion.getState());
    }

    @Transactional
    public BranchView deactivate(Long id) {
        Branch branch = branchRepository.lockById(id)
            .orElseThrow(() -> new NotFoundException("Branch", id));
        Region region = regionRepository.findByIdWithState(branch.getRegionId())
            .orElseThrow(() -> new NotFoundException("Region", branch.getRegionId()));
        if (!branch.isActive()) {
            return toSingleView(branch, region, region.getState());
        }

        List<RuleViolation> violations = new ArrayList<>();
        for (BranchChangeGuard guard : branchChangeGuards) {
            violations.addAll(nullToEmpty(guard.beforeDeactivate(id)));
        }
        if (!violations.isEmpty()) {
            RuleViolation first = violations.getFirst();
            List<FieldValidationError> fieldErrors = violations.stream()
                .map(v -> new FieldValidationError(
                    v.field() == null || v.field().isBlank() ? "branch" : v.field(),
                    v.code(),
                    v.detail()))
                .toList();
            throw new RuleViolationException(first.code(), first.detail(), fieldErrors);
        }

        List<Long> loginIds = userBranchRepository.findActiveLoginIdsByBranchId(id);
        branch.setActive(false);
        Branch saved = branchRepository.saveAndFlush(branch);
        auditLogService.record(new AuditEvent(
            "sn_core", "branch", saved.getId(), AuditAction.UPDATE,
            Map.of("active", true), Map.of("active", false), null));
        afterCommitRevoker.revokeAfterCommit(loginIds, RevokeReason.ACCESS_CHANGED);

        return toSingleView(saved, region, region.getState());
    }

    @Transactional
    public BranchView activate(Long id) {
        Branch branch = branchRepository.lockById(id)
            .orElseThrow(() -> new NotFoundException("Branch", id));
        regionRepository.lockById(branch.getRegionId());
        Region region = regionRepository.findByIdWithState(branch.getRegionId())
            .orElseThrow(() -> new NotFoundException("Region", branch.getRegionId()));
        Branch saved = branch;
        if (!branch.isActive()) {
            if (!region.isActive()) {
                throw parentInactiveException();
            }
            branch.setActive(true);
            saved = branchRepository.saveAndFlush(branch);
            auditLogService.record(new AuditEvent(
                "sn_core", "branch", saved.getId(), AuditAction.UPDATE,
                Map.of("active", false), Map.of("active", true), null));
        }
        return toSingleView(saved, region, region.getState());
    }

    private void validateBranchTypeNarrowing(Long branchId, RoleLoanType current, RoleLoanType next) {
        List<LoanType> removed = LocationRules.removedTypes(current, next);
        if (removed.isEmpty()) {
            return;
        }
        List<FieldValidationError> violations = new ArrayList<>();
        for (LoanType removedType : removed) {
            if (numberSequenceRepository.existsByBranchIdAndLoanType(branchId, removedType)) {
                violations.add(new FieldValidationError(
                    "branchType",
                    "BRANCH_TYPE_IN_USE",
                    "Branch already has issued " + removedType + " numbers"));
            }
            for (BranchChangeGuard guard : branchChangeGuards) {
                for (RuleViolation rv : nullToEmpty(guard.beforeLoanTypeRemoved(branchId, removedType))) {
                    String field = rv.field() == null || rv.field().isBlank() ? "branchType" : rv.field();
                    violations.add(new FieldValidationError(field, rv.code(), rv.detail()));
                }
            }
        }
        EnumSet<RoleLoanType> allowedRoleTypes = EnumSet.of(next, RoleLoanType.BOTH);
        long incompatibleUsers = userBranchRepository.countActiveUsersWithoutRoleType(branchId, allowedRoleTypes);
        if (incompatibleUsers > 0) {
            violations.add(new FieldValidationError(
                "branchType",
                "BRANCH_TYPE_USERS",
                incompatibleUsers + " active users have no role compatible with " + next));
        }
        if (!violations.isEmpty()) {
            throw new FieldValidationException(violations);
        }
    }

    private Branch saveBranch(Branch branch) {
        return saveWithConflictMapping(
            () -> branchRepository.saveAndFlush(branch),
            Map.of(
                "uk_branch_code", new ConflictException("BRANCH_CODE_TAKEN", "Branch code already exists"),
                "uk_branch_region_name_type",
                new ConflictException("BRANCH_NAME_TAKEN", "Branch name already exists in region for type"),
                "uk_branch_receipt_prefix",
                new ConflictException("RECEIPT_PREFIX_TAKEN", "Receipt prefix already exists")
            ));
    }

    private Map<Long, Long> computeOpenLoans(Collection<Long> branchIds) {
        if (branchStatsContributors.isEmpty()) {
            return null;
        }
        Map<Long, Long> totals = new HashMap<>();
        boolean anyAnswered = false;
        for (BranchStatsContributor contributor : branchStatsContributors) {
            try {
                Map<Long, Long> part = contributor.openLoans(branchIds);
                anyAnswered = true;
                if (part != null) {
                    part.forEach((branchId, count) -> {
                        if (branchId != null && count != null) {
                            totals.merge(branchId, count, Long::sum);
                        }
                    });
                }
            } catch (RuntimeException ex) {
                log.warn("BranchStatsContributor {} failed for branchIds={}: {}",
                    contributor.getClass().getSimpleName(), branchIds, ex.getMessage());
            }
        }
        return anyAnswered ? totals : null;
    }

    private BranchView toSingleView(Branch branch, Region region, State state) {
        long activeUsers = toCountMap(userBranchRepository.countActiveUsersByBranchIds(List.of(branch.getId())))
            .getOrDefault(branch.getId(), 0L);
        Map<Long, Long> openLoans = computeOpenLoans(List.of(branch.getId()));
        return toView(
            branch,
            region,
            state,
            activeUsers,
            openLoans == null ? null : openLoans.getOrDefault(branch.getId(), 0L));
    }

    private static void recordIfChanged(
        Map<String, Object> before,
        Map<String, Object> after,
        String key,
        Object oldValue,
        Object newValue
    ) {
        if (!Objects.equals(oldValue, newValue)) {
            before.put(key, oldValue);
            after.put(key, newValue);
        }
    }

    private static RuleViolationException parentInactiveException() {
        String msg = "Parent region is inactive";
        return new RuleViolationException(
            "PARENT_INACTIVE",
            msg,
            List.of(new FieldValidationError("regionId", "PARENT_INACTIVE", msg)));
    }

    private static Specification<Branch> buildSpec(
        String q,
        Long stateId,
        Long regionId,
        RoleLoanType branchType,
        Boolean active
    ) {
        return (root, query, cb) -> {
            if (query != null && query.getResultType() != Long.class && query.getResultType() != long.class) {
                var regionFetch = root.fetch("region", JoinType.INNER);
                regionFetch.fetch("state", JoinType.INNER);
            }
            List<Predicate> predicates = new ArrayList<>();
            if (q != null) {
                predicates.add(cb.or(
                    likeContains(cb, root.get("code"), q),
                    likeContains(cb, root.get("name"), q),
                    cb.and(
                        cb.isNotNull(root.get("receiptPrefix")),
                        likeContains(cb, root.get("receiptPrefix"), q))));
            }
            if (stateId != null) {
                predicates.add(cb.equal(root.get("region").get("stateId"), stateId));
            }
            if (regionId != null) {
                predicates.add(cb.equal(root.get("regionId"), regionId));
            }
            if (branchType != null) {
                predicates.add(cb.equal(root.get("loanType"), branchType));
            }
            if (active != null) {
                predicates.add(cb.equal(root.get("active"), active));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private static BranchView toView(
        Branch branch,
        Region region,
        State state,
        long activeUsers,
        Long openLoans
    ) {
        return new BranchView(
            branch.getId(),
            branch.getCode(),
            branch.getName(),
            branch.getLoanType(),
            branch.getRegionId(),
            region.getName(),
            region.getStateId(),
            state.getName(),
            region.isActive(),
            branch.getAddress(),
            branch.getPhone(),
            branch.getReceiptPrefix(),
            branch.isActive(),
            activeUsers,
            openLoans,
            toOffset(branch.getCreatedAt()),
            toOffset(branch.getUpdatedAt()));
    }

    /** A guard bean that answers {@code null} means "no violations" (rule 21). */
    private static List<RuleViolation> nullToEmpty(List<RuleViolation> violations) {
        return violations == null ? List.of() : violations;
    }
}
