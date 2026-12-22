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
import com.shreenidhi.microfin.core.masters.api.StateListQuery;
import com.shreenidhi.microfin.core.masters.api.StateRequest;
import com.shreenidhi.microfin.core.masters.api.StateUpdateRequest;
import com.shreenidhi.microfin.core.masters.api.StateView;
import com.shreenidhi.microfin.core.masters.domain.RegionRepository;
import com.shreenidhi.microfin.core.masters.domain.State;
import com.shreenidhi.microfin.core.masters.domain.StateRepository;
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

/** Service managing geographic state masters (T-23 rules 2–8, 16, 19–20). */
@Service
@RequiredArgsConstructor
public class StateService {

    private static final Sort DEFAULT_SORT = Sort.by(Sort.Order.asc("name"), Sort.Order.asc("id"));

    private final StateRepository stateRepository;
    private final RegionRepository regionRepository;
    private final AuditLogService auditLogService;

    @Transactional(readOnly = true)
    public Page<StateView> page(StateListQuery query) {
        ValidatedPage vp = validatePageQuery(query.q(), query.page(), query.size(), DEFAULT_SORT);
        Specification<State> spec = buildSpec(vp.q(), query.active());
        Page<State> page = stateRepository.findAll(spec, vp.pageable());
        List<Long> ids = page.getContent().stream().map(State::getId).toList();
        Map<Long, Long> counts = ids.isEmpty() ? Map.of() : toCountMap(regionRepository.countActiveByStateIds(ids));
        return page.map(s -> toView(s, counts.getOrDefault(s.getId(), 0L)));
    }

    @Transactional(readOnly = true)
    public StateView get(Long id) {
        State state = stateRepository.findById(id)
            .orElseThrow(() -> new NotFoundException("State", id));
        long activeRegions = toCountMap(regionRepository.countActiveByStateIds(List.of(id)))
            .getOrDefault(id, 0L);
        return toView(state, activeRegions);
    }

    @Transactional
    public StateView create(StateRequest req) {
        List<FieldValidationError> errors = new ArrayList<>();
        String code = LocationRules.collect(() -> LocationRules.normaliseCode(req.code()), errors);
        String name = LocationRules.collect(() -> LocationRules.normaliseName(req.name()), errors);
        if (!errors.isEmpty()) {
            throw new FieldValidationException(errors);
        }

        if (stateRepository.existsByCodeIgnoreCase(code)) {
            throw new ConflictException("STATE_CODE_TAKEN", "State code already exists: " + code);
        }
        if (stateRepository.existsByName(name)) {
            throw new ConflictException("STATE_NAME_TAKEN", "State name already exists: " + name);
        }

        State state = new State();
        state.setCode(code);
        state.setName(name);
        state.setActive(true);
        State saved = saveState(state);

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("code", saved.getCode());
        after.put("name", saved.getName());
        after.put("active", saved.isActive());
        auditLogService.record(new AuditEvent("sn_core", "state", saved.getId(), AuditAction.INSERT, null, after, null));
        return toView(saved, 0L);
    }

    @Transactional
    public StateView update(Long id, StateUpdateRequest req) {
        State state = stateRepository.lockById(id)
            .orElseThrow(() -> new NotFoundException("State", id));
        String name = LocationRules.normaliseName(req.name());

        if (stateRepository.existsByNameAndIdNot(name, id)) {
            throw new ConflictException("STATE_NAME_TAKEN", "State name already exists: " + name);
        }

        String oldName = state.getName();
        State saved = state;
        if (!Objects.equals(oldName, name)) {
            state.setName(name);
            saved = saveState(state);
            auditLogService.record(new AuditEvent(
                "sn_core", "state", saved.getId(), AuditAction.UPDATE,
                Map.of("name", oldName), Map.of("name", saved.getName()), null));
        }
        long activeRegions = toCountMap(regionRepository.countActiveByStateIds(List.of(id)))
            .getOrDefault(id, 0L);
        return toView(saved, activeRegions);
    }

    @Transactional
    public StateView deactivate(Long id) {
        State state = stateRepository.lockById(id)
            .orElseThrow(() -> new NotFoundException("State", id));
        if (!state.isActive()) {
            return toView(state, 0L);
        }
        if (regionRepository.existsByStateIdAndActiveTrue(id)) {
            long count = toCountMap(regionRepository.countActiveByStateIds(List.of(id)))
                .getOrDefault(id, 1L);
            throw new RuleViolationException("HAS_ACTIVE_CHILDREN", count + " active regions");
        }
        state.setActive(false);
        State saved = stateRepository.saveAndFlush(state);
        auditLogService.record(new AuditEvent(
            "sn_core", "state", saved.getId(), AuditAction.UPDATE,
            Map.of("active", true), Map.of("active", false), null));
        return toView(saved, 0L);
    }

    @Transactional
    public StateView activate(Long id) {
        State state = stateRepository.lockById(id)
            .orElseThrow(() -> new NotFoundException("State", id));
        if (!state.isActive()) {
            state.setActive(true);
            state = stateRepository.saveAndFlush(state);
            auditLogService.record(new AuditEvent(
                "sn_core", "state", state.getId(), AuditAction.UPDATE,
                Map.of("active", false), Map.of("active", true), null));
        }
        long activeRegions = toCountMap(regionRepository.countActiveByStateIds(List.of(id)))
            .getOrDefault(id, 0L);
        return toView(state, activeRegions);
    }

    private State saveState(State state) {
        return saveWithConflictMapping(
            () -> stateRepository.saveAndFlush(state),
            Map.of(
                "uk_state_code", new ConflictException("STATE_CODE_TAKEN", "State code already exists"),
                "uk_state_name", new ConflictException("STATE_NAME_TAKEN", "State name already exists")
            ));
    }

    private static Specification<State> buildSpec(String q, Boolean active) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (q != null) {
                predicates.add(cb.or(
                    likeContains(cb, root.get("code"), q),
                    likeContains(cb, root.get("name"), q)));
            }
            if (active != null) {
                predicates.add(cb.equal(root.get("active"), active));
            }
            return cb.and(predicates.toArray(Predicate[]::new));
        };
    }

    private static StateView toView(State state, long activeRegions) {
        return new StateView(
            state.getId(),
            state.getCode(),
            state.getName(),
            state.isActive(),
            activeRegions,
            toOffset(state.getCreatedAt()),
            toOffset(state.getUpdatedAt()));
    }
}
