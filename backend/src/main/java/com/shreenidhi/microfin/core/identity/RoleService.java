package com.shreenidhi.microfin.core.identity;

import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.error.RuleViolation;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.auth.RevokeReason;
import com.shreenidhi.microfin.core.identity.RoleGrantChecks.PermissionMeta;
import com.shreenidhi.microfin.core.identity.api.GrantRequest;
import com.shreenidhi.microfin.core.identity.api.GrantView;
import com.shreenidhi.microfin.core.identity.api.RoleCreateRequest;
import com.shreenidhi.microfin.core.identity.api.RoleDetail;
import com.shreenidhi.microfin.core.identity.api.RoleSummary;
import com.shreenidhi.microfin.core.identity.api.RoleUpdateRequest;
import com.shreenidhi.microfin.core.identity.domain.Permission;
import com.shreenidhi.microfin.core.identity.domain.PermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.Role;
import com.shreenidhi.microfin.core.identity.domain.RolePermission;
import com.shreenidhi.microfin.core.identity.domain.RolePermissionRepository;
import com.shreenidhi.microfin.core.identity.domain.RolePermissionRepository.GrantRow;
import com.shreenidhi.microfin.core.identity.domain.RoleRepository;
import com.shreenidhi.microfin.core.identity.domain.RoleRepository.RoleSummaryRow;
import com.shreenidhi.microfin.core.identity.domain.UserRoleRepository;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Manages RBAC roles, their permission grants, and holder session revocation
 * (T-24 rules 3–10, 22, 24–25).
 */
@Service
@RequiredArgsConstructor
public class RoleService {

    private final RoleRepository roleRepository;
    private final PermissionRepository permissionRepository;
    private final RolePermissionRepository rolePermissionRepository;
    private final UserRoleRepository userRoleRepository;
    private final RoleRules roleRules;
    private final RoleGrantGuard roleGrantGuard;
    private final AdminGuard adminGuard;
    private final AuditLogService auditLogService;
    private final AfterCommitRevoker afterCommitRevoker;

    @Transactional(readOnly = true)
    public List<RoleSummary> list() {
        return roleRepository.findAllWithCounts().stream()
                .map(RoleService::toSummary)
                .toList();
    }

    @Transactional(readOnly = true)
    public RoleDetail get(Long id) {
        Role role = roleRepository.findById(id)
                .orElseThrow(() -> new NotFoundException("Role", id));
        return toDetail(role, rolePermissionRepository.findRoleGrantRows(id));
    }

    @Transactional
    public RoleDetail create(RoleCreateRequest req) {
        String code = req.code().trim();
        String name = req.name().trim();
        String description = UserAdminRules.normaliseOptionalText(req.description());

        List<RuleViolation> violations = new ArrayList<>();
        if (name.length() < 2) {
            violations.add(new RuleViolation("name", "SIZE", "Name must be between 2 and 80 characters"));
        }

        List<Permission> allPermissions = permissionRepository.findAll();
        Map<String, PermissionMeta> metaMap = RoleGrantChecks.toMetaMap(allPermissions);
        Map<String, Permission> permByCode = allPermissions.stream()
                .collect(Collectors.toMap(Permission::getCode, p -> p));

        violations.addAll(RoleGrantChecks.validate(req.appliesTo(), req.grants(), metaMap));
        Map<String, DataScope> wantedMap = toWantedMap(req.grants(), metaMap);
        violations.addAll(
                roleGrantGuard.checkCanGrant(CurrentUsers.require().userId(), validWantedOnly(wantedMap, metaMap)));
        if (!violations.isEmpty()) {
            throw new FieldValidationException(toFieldErrors(violations));
        }

        if (roleRepository.existsByCode(code)) {
            throw new ConflictException("ROLE_CODE_TAKEN", "Role code already exists: " + code);
        }
        if (roleRepository.existsByNameAndLoanType(name, req.appliesTo())) {
            throw new ConflictException("ROLE_NAME_TAKEN",
                    "Role name already exists for loan type: " + req.appliesTo());
        }

        BigDecimal waiveLimit = normaliseLimit(req.penaltyWaiveLimit());

        Role role = new Role();
        role.setCode(code);
        role.setName(name);
        role.setDescription(description);
        role.setLoanType(req.appliesTo());
        role.setSingleBranch(Boolean.TRUE.equals(req.singleBranch()));
        role.setPenaltyWaiveLimit(waiveLimit);
        role.setSystemRole(false);
        role.setActive(true);
        Role saved = saveAndFlushRole(role);

        List<RolePermission> grantEntities = new ArrayList<>(wantedMap.size());
        for (Map.Entry<String, DataScope> entry : wantedMap.entrySet()) {
            Permission perm = permByCode.get(entry.getKey());
            RolePermission rp = new RolePermission();
            rp.setRoleId(saved.getId());
            rp.setPermissionId(perm.getId());
            rp.setScope(entry.getValue());
            grantEntities.add(rp);
        }
        rolePermissionRepository.saveAll(grantEntities);

        Map<String, Object> auditAfter = new LinkedHashMap<>();
        auditAfter.put("code", saved.getCode());
        auditAfter.put("name", saved.getName());
        auditAfter.put("appliesTo", saved.getLoanType());
        auditAfter.put("singleBranch", saved.isSingleBranch());
        auditAfter.put("penaltyWaiveLimit", saved.getPenaltyWaiveLimit());
        auditAfter.put("grants", wantedMap);
        auditLogService
                .record(new AuditEvent("sn_core", "roles", saved.getId(), AuditAction.INSERT, null, auditAfter, null));

        return toDetail(saved, rolePermissionRepository.findRoleGrantRows(saved.getId()));
    }

    @Transactional
    public RoleDetail update(Long id, RoleUpdateRequest req) {
        Role role = roleRepository.findForUpdateById(id)
                .orElseThrow(() -> new NotFoundException("Role", id));
        if (role.isSystemRole()) {
            throw new ForbiddenException("SYSTEM_ROLE_LOCKED", "System roles cannot be modified: " + role.getCode());
        }

        String name = req.name().trim();
        String description = UserAdminRules.normaliseOptionalText(req.description());

        List<RuleViolation> violations = new ArrayList<>();
        if (name.length() < 2) {
            violations.add(new RuleViolation("name", "SIZE", "Name must be between 2 and 80 characters"));
        }

        List<Permission> allPermissions = permissionRepository.findAll();
        Map<String, PermissionMeta> metaMap = RoleGrantChecks.toMetaMap(allPermissions);
        Map<String, Permission> permByCode = allPermissions.stream()
                .collect(Collectors.toMap(Permission::getCode, p -> p));
        Map<Long, Permission> permById = allPermissions.stream()
                .collect(Collectors.toMap(Permission::getId, p -> p));

        violations.addAll(RoleGrantChecks.validate(req.appliesTo(), req.grants(), metaMap));

        List<RolePermission> existingLinks = rolePermissionRepository.findByRoleId(id);
        Map<String, DataScope> storedMap = new LinkedHashMap<>();
        Map<String, RolePermission> existingByCode = new LinkedHashMap<>();
        for (RolePermission rp : existingLinks) {
            Permission p = permById.get(rp.getPermissionId());
            if (p != null) {
                DataScope effective = p.isScopeApplies() ? rp.getScope() : DataScope.ALL;
                storedMap.put(p.getCode(), effective);
                existingByCode.put(p.getCode(), rp);
            }
        }

        Map<String, DataScope> wantedMap = toWantedMap(req.grants(), metaMap);
        GrantDiff diff = GrantDiff.of(storedMap, wantedMap);

        Map<String, DataScope> addedOrWidened = new LinkedHashMap<>();
        for (String code : diff.added()) {
            if (metaMap.containsKey(code)) {
                addedOrWidened.put(code, wantedMap.get(code));
            }
        }
        for (Map.Entry<String, DataScope[]> entry : diff.scopeChanged().entrySet()) {
            DataScope before = entry.getValue()[0];
            DataScope after = entry.getValue()[1];
            if (DataScope.widest(before, after) == after) {
                addedOrWidened.put(entry.getKey(), after);
            }
        }
        violations.addAll(roleGrantGuard.checkCanGrant(CurrentUsers.require().userId(), addedOrWidened));
        if (!violations.isEmpty()) {
            throw new FieldValidationException(toFieldErrors(violations));
        }

        if ((!name.equalsIgnoreCase(role.getName()) || req.appliesTo() != role.getLoanType())
                && roleRepository.existsByNameAndLoanTypeAndIdNot(name, req.appliesTo(), id)) {
            throw new ConflictException("ROLE_NAME_TAKEN",
                    "Role name already exists for loan type: " + req.appliesTo());
        }

        applyGrantDiff(id, diff, wantedMap, existingByCode, permByCode);
        rolePermissionRepository.flush();

        if (req.appliesTo() != role.getLoanType()) {
            List<RuleViolation> typeViolations = roleRules.checkLoanTypeChange(id, req.appliesTo());
            if (!typeViolations.isEmpty()) {
                throw new FieldValidationException(toFieldErrors(typeViolations));
            }
        }

        Map<String, Object> beforeFields = new LinkedHashMap<>();
        Map<String, Object> afterFields = new LinkedHashMap<>();
        if (!Objects.equals(role.getName(), name)) {
            beforeFields.put("name", role.getName());
            afterFields.put("name", name);
        }
        if (!Objects.equals(role.getDescription(), description)) {
            beforeFields.put("description", role.getDescription());
            afterFields.put("description", description);
        }
        RoleLoanType oldLoanType = role.getLoanType();
        if (oldLoanType != req.appliesTo()) {
            beforeFields.put("appliesTo", oldLoanType);
            afterFields.put("appliesTo", req.appliesTo());
        }
        if (role.isSingleBranch() != Boolean.TRUE.equals(req.singleBranch())) {
            beforeFields.put("singleBranch", role.isSingleBranch());
            afterFields.put("singleBranch", Boolean.TRUE.equals(req.singleBranch()));
        }
        BigDecimal waiveLimit = normaliseLimit(req.penaltyWaiveLimit());
        if (!Objects.equals(role.getPenaltyWaiveLimit(), waiveLimit)) {
            beforeFields.put("penaltyWaiveLimit", role.getPenaltyWaiveLimit());
            afterFields.put("penaltyWaiveLimit", waiveLimit);
        }

        role.setName(name);
        role.setDescription(description);
        role.setLoanType(req.appliesTo());
        role.setSingleBranch(Boolean.TRUE.equals(req.singleBranch()));
        role.setPenaltyWaiveLimit(waiveLimit);
        Role saved = saveAndFlushRole(role);

        if (!beforeFields.isEmpty()) {
            auditLogService.record(new AuditEvent(
                    "sn_core", "roles", id, AuditAction.UPDATE, beforeFields, afterFields, null));
        }
        if (!diff.isEmpty()) {
            auditLogService.record(new AuditEvent(
                    "sn_core", "roles", id, AuditAction.PERMISSION,
                    Map.of("grants", storedMap), Map.of("grants", wantedMap), null));
        }

        boolean loanTypeNarrowed = oldLoanType == RoleLoanType.BOTH && req.appliesTo() != RoleLoanType.BOTH;
        if (diff.narrows() || loanTypeNarrowed) {
            afterCommitRevoker.revokeAfterCommit(userRoleRepository.findHoldersActive(id), RevokeReason.ACCESS_CHANGED);
        }

        return toDetail(saved, rolePermissionRepository.findRoleGrantRows(id));
    }

    @Transactional
    public RoleDetail deactivate(Long id) {
        Role role = roleRepository.findForUpdateById(id)
                .orElseThrow(() -> new NotFoundException("Role", id));
        if (role.isSystemRole()) {
            throw new ForbiddenException("SYSTEM_ROLE_LOCKED", "System roles cannot be deactivated: " + role.getCode());
        }
        if (!role.isActive()) {
            return toDetail(role, rolePermissionRepository.findRoleGrantRows(id));
        }
        adminGuard.lockAdminLinks();
        if (adminGuard.hasNoActiveAdmin()) {
            throw new RuleViolationException("LAST_ADMIN", "At least one active administrator must remain");
        }

        role.setActive(false);
        Role saved = roleRepository.saveAndFlush(role);
        auditLogService.record(new AuditEvent(
                "sn_core", "roles", id, AuditAction.UPDATE,
                Map.of("active", true), Map.of("active", false), null));
        afterCommitRevoker.revokeAfterCommit(userRoleRepository.findHoldersActive(id), RevokeReason.ACCESS_CHANGED);
        return toDetail(saved, rolePermissionRepository.findRoleGrantRows(id));
    }

    @Transactional
    public RoleDetail activate(Long id) {
        Role role = roleRepository.findForUpdateById(id)
                .orElseThrow(() -> new NotFoundException("Role", id));
        if (role.isSystemRole()) {
            throw new ForbiddenException("SYSTEM_ROLE_LOCKED", "System roles cannot be modified: " + role.getCode());
        }
        if (role.isActive()) {
            return toDetail(role, rolePermissionRepository.findRoleGrantRows(id));
        }
        role.setActive(true);
        Role saved = roleRepository.saveAndFlush(role);
        auditLogService.record(new AuditEvent(
                "sn_core", "roles", id, AuditAction.UPDATE,
                Map.of("active", false), Map.of("active", true), null));
        return toDetail(saved, rolePermissionRepository.findRoleGrantRows(id));
    }

    private void applyGrantDiff(
            Long roleId,
            GrantDiff diff,
            Map<String, DataScope> wantedMap,
            Map<String, RolePermission> existingByCode,
            Map<String, Permission> permByCode) {
        if (!diff.removed().isEmpty()) {
            List<RolePermission> toDelete = diff.removed().stream()
                    .map(existingByCode::get)
                    .filter(Objects::nonNull)
                    .toList();
            rolePermissionRepository.deleteAll(toDelete);
        }
        List<RolePermission> toSave = new ArrayList<>();
        for (String code : diff.scopeChanged().keySet()) {
            RolePermission rp = existingByCode.get(code);
            if (rp != null) {
                rp.setScope(wantedMap.get(code));
                toSave.add(rp);
            }
        }
        for (String code : diff.added()) {
            Permission perm = permByCode.get(code);
            if (perm != null) {
                RolePermission rp = new RolePermission();
                rp.setRoleId(roleId);
                rp.setPermissionId(perm.getId());
                rp.setScope(wantedMap.get(code));
                toSave.add(rp);
            }
        }
        if (!toSave.isEmpty()) {
            rolePermissionRepository.saveAll(toSave);
        }
    }

    private Role saveAndFlushRole(Role role) {
        try {
            return roleRepository.saveAndFlush(role);
        } catch (DataIntegrityViolationException ex) {
            String msg = ex.getMostSpecificCause() != null ? ex.getMostSpecificCause().getMessage() : "";
            if (msg != null && msg.contains("uk_roles_code")) {
                throw new ConflictException("ROLE_CODE_TAKEN", "Role code already exists");
            }
            if (msg != null && msg.contains("uk_roles_name_type")) {
                throw new ConflictException("ROLE_NAME_TAKEN", "Role name already exists for this loan type");
            }
            throw ex;
        }
    }

    private static Map<String, DataScope> toWantedMap(List<GrantRequest> requests,
            Map<String, PermissionMeta> metaMap) {
        Map<String, DataScope> map = new LinkedHashMap<>();
        if (requests == null) {
            return map;
        }
        for (GrantRequest req : requests) {
            String code = req.code() == null ? "" : req.code().trim();
            if (!code.isEmpty() && !map.containsKey(code)) {
                PermissionMeta meta = metaMap.get(code);
                DataScope scope = req.dataScope() == null ? DataScope.ALL : req.dataScope();
                if (meta != null && !meta.scopeApplies()) {
                    scope = DataScope.ALL;
                }
                map.put(code, scope);
            }
        }
        return map;
    }

    private static Map<String, DataScope> validWantedOnly(
            Map<String, DataScope> wantedMap,
            Map<String, PermissionMeta> metaMap) {
        Map<String, DataScope> filtered = new LinkedHashMap<>();
        wantedMap.forEach((code, scope) -> {
            if (metaMap.containsKey(code)
                    && !com.shreenidhi.microfin.core.auth.AccountPermissions.IMPLICIT.contains(code)) {
                filtered.put(code, scope);
            }
        });
        return filtered;
    }

    private static BigDecimal normaliseLimit(BigDecimal limit) {
        return limit == null ? null : Money.scale(limit);
    }

    private static RoleSummary toSummary(RoleSummaryRow row) {
        return new RoleSummary(
                row.getId(),
                row.getCode(),
                row.getName(),
                row.getLoanType(),
                row.isSystemRole(),
                row.isSingleBranch(),
                row.getPenaltyWaiveLimit(),
                row.isActive(),
                row.getActiveUserCount(),
                Math.toIntExact(row.getGrantCount()));
    }

    private static RoleDetail toDetail(Role role, List<GrantRow> rows) {
        List<GrantView> grants = rows.stream()
                .map(r -> new GrantView(r.getCode(), r.isScopeApplies() ? r.getScope() : DataScope.ALL))
                .toList();
        return new RoleDetail(
                role.getId(),
                role.getCode(),
                role.getName(),
                role.getDescription(),
                role.getLoanType(),
                role.isSystemRole(),
                role.isSingleBranch(),
                role.getPenaltyWaiveLimit(),
                role.isActive(),
                grants,
                toOffset(role.getUpdatedAt()));
    }

    private static OffsetDateTime toOffset(LocalDateTime dt) {
        return dt == null ? null : dt.atZone(AppTime.IST).toOffsetDateTime();
    }

    private static List<FieldValidationError> toFieldErrors(List<RuleViolation> violations) {
        return violations.stream()
                .map(v -> new FieldValidationError(v.field(), v.code(), v.detail()))
                .toList();
    }
}