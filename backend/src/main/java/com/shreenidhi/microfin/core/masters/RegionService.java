package com.shreenidhi.microfin.core.masters;

import static com.shreenidhi.microfin.core.masters.LocationSupport.likeContains;
import static com.shreenidhi.microfin.core.masters.LocationSupport.saveWithConflictMapping;
import static com.shreenidhi.microfin.core.masters.LocationSupport.toCountMap;
import static com.shreenidhi.microfin.core.masters.LocationSupport.toOffset;
import static com.shreenidhi.microfin.core.masters.LocationSupport.validatePageQuery;

import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.masters.LocationSupport.ValidatedPage;
import com.shreenidhi.microfin.core.masters.api.RegionListQuery;
import com.shreenidhi.microfin.core.masters.api.RegionRequest;
import com.shreenidhi.microfin.core.masters.api.RegionUpdateRequest;
import com.shreenidhi.microfin.core.masters.api.RegionView;
import com.shreenidhi.microfin.core.masters.domain.BranchRepository;
import com.shreenidhi.microfin.core.masters.domain.Region;
import com.shreenidhi.microfin.core.masters.domain.RegionRepository;
import com.shreenidhi.microfin.core.masters.domain.State;
import com.shreenidhi.microfin.core.masters.domain.StateRepository;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Service managing geographic region masters (T-23 rules 2–8, 17, 19–20). */
@Service
@RequiredArgsConstructor
public class RegionService {

    private static final Sort DEFAULT_SORT = Sort.by(
        Sort.Order.asc("state.name"),
        Sort.Order.asc("name"),
        Sort.Order.asc("id"));

    private final RegionRepository regionRepository;
    private final StateRepository stateRepository;
    private final BranchRepository branchRepository;
    private final AuditLogService auditLogService;

    @Transactional(readOnly = true)
    public Page<RegionView> page(RegionListQuery query) {
        ValidatedPage vp = validatePageQuery(query.q(), query.page(), query.size(), DEFAULT_SORT);
        Specification<Region> spec = buildSpec(vp.q(), query.stateId(), query.active());
        Page<Region> page = regionRepository.findAll(spec, vp.pageable());
        List<Long> ids = page.getContent().stream().map(Region::getId).toList();
        Map<Long, Long> counts = ids.isEmpty() ? Map.of() : toCountMap(branchRepository.countActiveByRegionIds(ids));
        return page.map(r -> toView(r, r.getState(), counts.getOrDefault(r.getId(), 0L)));
    }

    @Transactional(readOnly = true)
    public RegionView get(Long id) {
        Region region = regionRepository.findByIdWithState(id)
            .orElseThrow(() -> new NotFoundException("Region", id));
        long activeBranches = toCountMap(branchRepository.countActiveByRegionIds(List.of(id)))
            .getOrDefault(id, 0L);
        return toView(region, region.getState(), activeBranches);
    }

    @Transactional
    public RegionView create(RegionRequest req) {
        List<FieldValidationError> errors = new ArrayList<>();
        String code = LocationRules.collect(() -> LocationRules.normaliseCode(req.code()), errors);
        String name = LocationRules.collect(() -> LocationRules.normaliseName(req.name()), errors);
        if (!errors.isEmpty()) {
            throw new FieldValidationException(errors);
        }

        // Lock the parent so a concurrent state deactivate cannot leave this region under an inactive state.
        State state = stateRepository.lockById(req.stateId())
            .orElseThrow(() -> new NotFoundException("State", req.stateId()));
        if (!state.isActive()) {
            throw parentInactiveException();
        }

        if (regionRepository.existsByCodeIgnoreCase(code)) {
            throw new ConflictException("REGION_CODE_TAKEN", "Region code already exists: " + code);
        }
        if (regionRepository.existsByStateIdAndName(state.getId(), name)) {
            throw new ConflictException("REGION_NAME_TAKEN", "Region name already exists in state: " + name);
        }

        Region region = new Region();
        region.setStateId(state.getId());
        region.setCode(code);
        region.setName(name);
        region.setActive(true);
        Region saved = saveRegion(region);

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("code", saved.getCode());
        after.put("name", saved.getName());
        after.put("stateId", saved.getStateId());
        after.put("active", saved.isActive());
        auditLogService.record(new AuditEvent("sn_core", "region", saved.getId(), AuditAction.INSERT, null, after, null));
        return toView(saved, state, 0L);
    }

    @Transactional
    public RegionView update(Long id, RegionUpdateRequest req) {
        Region region = regionRepository.lockById(id)
            .orElseThrow(() -> new NotFoundException("Region", id));
        String name = LocationRules.normaliseName(req.name());

        boolean stateChanged = !Objects.equals(region.getStateId(), req.stateId());
        State targetState = (stateChanged ? stateRepository.lockById(req.stateId()) : stateRepository.findById(req.stateId()))
            .orElseThrow(() -> new NotFoundException("State", req.stateId()));
        if (stateChanged && !targetState.isActive()) {
            throw parentInactiveException();
        }

        if (regionRepository.existsByStateIdAndNameAndIdNot(req.stateId(), name, id)) {
            throw new ConflictException("REGION_NAME_TAKEN", "Region name already exists in state: " + name);
        }

        Map<String, Object> before = new LinkedHashMap<>();
        Map<String, Object> after = new LinkedHashMap<>();
        if (!Objects.equals(region.getName(), name)) {
            before.put("name", region.getName());
            after.put("name", name);
            region.setName(name);
        }
        if (stateChanged) {
            before.put("stateId", region.getStateId());
            after.put("stateId", req.stateId());
            region.setStateId(req.stateId());
        }

        Region saved = region;
        if (!after.isEmpty()) {
            saved = saveRegion(region);
            auditLogService.record(new AuditEvent(
                "sn_core", "region", saved.getId(), AuditAction.UPDATE, before, after, null));
        }

        long activeBranches = toCountMap(branchRepository.countActiveByRegionIds(List.of(id)))
            .getOrDefault(id, 0L);
        return toView(saved, targetState, activeBranches);
    }

    @Transactional
    public RegionView deactivate(Long id) {
        Region region = regionRepository.lockById(id)
            .orElseThrow(() -> new NotFoundException("Region", id));
        State state = stateRepository.findById(region.getStateId())
            .orElseThrow(() -> new NotFoundException("State", region.getStateId()));
        if (!region.isActive()) {
            return toView(region, state, 0L);
        }
        if (branchRepository.existsByRegionIdAndActiveTrue(id)) {
            long count = toCountMap(branchRepository.countActiveByRegionIds(List.of(id)))
                .getOrDefault(id, 1L);
            throw new RuleViolationException("HAS_ACTIVE_CHILDREN", count + " active branches");
        }
        region.setActive(false);
        Region saved = regionRepository.saveAndFlush(region);
        auditLogService.record(new AuditEvent(
            "sn_core", "region", saved.getId(), AuditAction.UPDATE,
            Map.of("active", true), Map.of("active", false), null));
        return toView(saved, state, 0L);
    }

    @Transactional
    public RegionView activate(Long id) {
        Region region = regionRepository.lockById(id)
            .orElseThrow(() -> new NotFoundException("Region", id));
        State state = stateRepository.lockById(region.getStateId())
            .orElseThrow(() -> new NotFoundException("State", region.getStateId()));
        Region saved = region;
        if (!region.isActive()) {
            if (!state.isActive()) {
                throw parentInactiveException();
            }
            region.setActive(true);
            saved = regionRepository.saveAndFlush(region);
            auditLogService.record(new AuditEvent(
                "sn_core", "region", saved.getId(), AuditAction.UPDATE,
                Map.of("active", false), Map.of("active", true), null));
        }
        long activeBranches = toCountMap(branchRepository.countActiveByRegionIds(List.of(id)))
            .getOrDefault(id, 0L);
        return toView(saved, state, activeBranches);
    }

    private Region saveRegion(Region region) {
        return saveWithConflictMapping(
            () -> regionRepository.saveAndFlush(region),
            Map.of(
                "uk_region_code", new ConflictException("REGION_CODE_TAKEN", "Region code already exists"),
                "uk_region_state_name", new ConflictException("REGION_NAME_TAKEN", "Region name already exists in state")
            ));
    }

    private static RuleViolationException parentInactiveException() {
        String msg = "Parent state is inactive";
        return new RuleViolationException(
            "PARENT_INACTIVE",
            msg,
            List.of(new FieldValidationError("stateId", "PARENT_INACTIVE", msg)));
    }

    private static Specification<Region> buildSpec(String q, Long stateId, Boolean active) {
        return (root, query, cb) -> {
            if (query != null && query.getResultType() != Long.class && query.getResultType() != long.class) {
                root.fetch("state", JoinType.INNER);
            }
            List<Predicate> predicates = new ArrayList<>();
            if (q != null) {
                predicates.add(cb.or(
                    likeContains(cb, root.get("code"), q),
                    likeContains(cb, root.get("name"), q)));
            }
            if (stateId != null) {
                predicates.add(cb.equal(root.get("stateId"), stateId));
            }
            if (active != null) {
                predicates.add(cb.equal(root.get("active"), active));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private static RegionView toView(Region region, State state, long activeBranches) {
        return new RegionView(
            region.getId(),
            region.getCode(),
            region.getName(),
            region.getStateId(),
            state.getName(),
            state.isActive(),
            region.isActive(),
            activeBranches,
            toOffset(region.getCreatedAt()),
            toOffset(region.getUpdatedAt()));
    }
}
