package com.shreenidhi.microfin.core.identity;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.error.RuleViolation;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.security.DataScopes;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.text.Mask;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.auth.RevokeReason;
import com.shreenidhi.microfin.core.auth.TemporaryPasswords;
import com.shreenidhi.microfin.core.identity.UserAdminRules.PrimaryBranchResult;
import com.shreenidhi.microfin.core.identity.api.BranchRef;
import com.shreenidhi.microfin.core.identity.api.RoleRef;
import com.shreenidhi.microfin.core.identity.api.UserCreateRequest;
import com.shreenidhi.microfin.core.identity.api.UserCreated;
import com.shreenidhi.microfin.core.identity.api.UserDetail;
import com.shreenidhi.microfin.core.identity.api.UserEditView;
import com.shreenidhi.microfin.core.identity.api.UserFormOptions;
import com.shreenidhi.microfin.core.identity.api.UserListQuery;
import com.shreenidhi.microfin.core.identity.api.UserSummary;
import com.shreenidhi.microfin.core.identity.api.UserUpdateRequest;
import com.shreenidhi.microfin.core.identity.domain.Role;
import com.shreenidhi.microfin.core.identity.domain.RoleRepository;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserBranch;
import com.shreenidhi.microfin.core.identity.domain.UserBranchRepository;
import com.shreenidhi.microfin.core.identity.domain.UserBranchRepository.UserBranchDetailRow;
import com.shreenidhi.microfin.core.identity.domain.UserLogin;
import com.shreenidhi.microfin.core.identity.domain.UserLoginRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRole;
import com.shreenidhi.microfin.core.identity.domain.UserRoleRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRoleRepository.UserRoleDetailRow;
import com.shreenidhi.microfin.core.masters.domain.Branch;
import com.shreenidhi.microfin.core.masters.domain.BranchRepository;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Staff user lifecycle service with branch scoping, privilege guards, audit logging, and post-commit
 * session revocation (T-24 rules 11–27).
 */
@Service
@RequiredArgsConstructor
public class UserAdminService {

    private final UserRepository userRepository;
    private final UserLoginRepository userLoginRepository;
    private final UserRoleRepository userRoleRepository;
    private final UserBranchRepository userBranchRepository;
    private final RoleRepository roleRepository;
    private final BranchRepository branchRepository;
    private final UserAccessRules userAccessRules;
    private final RoleGrantGuard roleGrantGuard;
    private final AdminGuard adminGuard;
    private final UserScope userScope;
    private final List<UserAccessChangeGuard> accessChangeGuards;
    private final TemporaryPasswords temporaryPasswords;
    private final PasswordEncoder passwordEncoder;
    private final AuditLogService auditLogService;
    private final AfterCommitRevoker afterCommitRevoker;

    @Transactional(readOnly = true)
    public Page<UserSummary> page(UserListQuery query) {
        List<FieldValidationError> queryErrors = new ArrayList<>();
        if (query.page() < 0) {
            queryErrors.add(new FieldValidationError("page", "MIN", "Page must be >= 0"));
        }
        if (query.size() < 10 || query.size() > 100) {
            queryErrors.add(new FieldValidationError("size", "SIZE", "Page size must be between 10 and 100"));
        }
        String qTrimmed = query.q() == null ? null : query.q().trim();
        if (qTrimmed != null && !qTrimmed.isEmpty() && (qTrimmed.length() < 2 || qTrimmed.length() > 60)) {
            queryErrors.add(new FieldValidationError("q", "SIZE", "Search term must be 2 to 60 characters"));
        }
        if (!queryErrors.isEmpty()) {
            throw new FieldValidationException(queryErrors);
        }

        ScopeFilter scope = DataScopes.filter(CorePermissions.USER_VIEW);
        if (query.branchId() != null) {
            scope = scope.narrowToBranch(query.branchId());
        }
        Specification<User> spec = userScope.visible(scope);
        if (query.active() != null) {
            spec = spec.and((root, cq, cb) -> cb.equal(root.get("active"), query.active()));
        }
        if (query.roleId() != null) {
            Long roleId = query.roleId();
            spec = spec.and((root, cq, cb) -> {
                Subquery<Long> sub = cq.subquery(Long.class);
                Root<UserRole> ur = sub.from(UserRole.class);
                sub.select(ur.get("id")).where(
                    cb.equal(ur.get("userId"), root.get("id")),
                    cb.equal(ur.get("roleId"), roleId));
                return cb.exists(sub);
            });
        }
        if (qTrimmed != null && !qTrimmed.isEmpty()) {
            String pattern = "%" + escapeLike(qTrimmed.toLowerCase(Locale.ROOT)) + "%";
            spec = spec.and((root, cq, cb) -> {
                Subquery<Long> loginSub = cq.subquery(Long.class);
                Root<UserLogin> ul = loginSub.from(UserLogin.class);
                loginSub.select(ul.get("id")).where(
                    cb.equal(ul.get("id"), root.get("loginId")),
                    cb.or(
                        cb.like(cb.lower(ul.get("username")), pattern, '\\'),
                        cb.like(cb.lower(cb.coalesce(ul.get("email"), "")), pattern, '\\')
                    )
                );
                return cb.or(
                    cb.like(cb.lower(root.get("firstName")), pattern, '\\'),
                    cb.like(cb.lower(cb.coalesce(root.get("lastName"), "")), pattern, '\\'),
                    cb.like(cb.lower(cb.coalesce(root.get("employeeCode"), "")), pattern, '\\'),
                    cb.exists(loginSub)
                );
            });
        }

        Sort sort = Sort.by(Sort.Order.asc("firstName"), Sort.Order.asc("lastName"), Sort.Order.asc("id"));
        Page<User> usersPage = userRepository.findAll(spec, PageRequest.of(query.page(), query.size(), sort));
        if (usersPage.isEmpty()) {
            return usersPage.map(u -> null);
        }

        List<Long> userIds = usersPage.getContent().stream().map(User::getId).toList();
        List<Long> loginIds = usersPage.getContent().stream().map(User::getLoginId).distinct().toList();

        Map<Long, UserLogin> loginsById = userLoginRepository.findAllByIdIn(loginIds).stream()
            .collect(Collectors.toMap(UserLogin::getId, ul -> ul));
        Map<Long, List<UserRoleDetailRow>> rolesByUser = userRoleRepository.findRoleDetailsByUserIdIn(userIds).stream()
            .collect(Collectors.groupingBy(UserRoleDetailRow::getUserId));
        Map<Long, List<UserBranchDetailRow>> branchesByUser = userBranchRepository
            .findBranchDetailsByUserIdIn(userIds).stream()
            .collect(Collectors.groupingBy(UserBranchDetailRow::getUserId));

        return usersPage.map(user -> {
            UserLogin login = loginsById.get(user.getLoginId());
            List<String> roleNames = rolesByUser.getOrDefault(user.getId(), List.of()).stream()
                .map(UserRoleDetailRow::getName)
                .toList();
            String primaryBranchName = branchesByUser.getOrDefault(user.getId(), List.of()).stream()
                .filter(UserBranchDetailRow::isPrimaryBranch)
                .map(UserBranchDetailRow::getName)
                .findFirst()
                .orElse(null);
            return new UserSummary(
                user.getId(),
                login != null ? login.getUsername() : "",
                formatDisplayName(user),
                user.getEmployeeCode(),
                user.getDesignation(),
                roleNames,
                primaryBranchName,
                user.isActive(),
                toOffset(login != null ? login.getLastLoginAt() : null)
            );
        });
    }

    @Transactional(readOnly = true)
    public UserDetail get(Long id) {
        User user = requireVisibleNonSystemUser(id, CorePermissions.USER_VIEW);
        UserLogin login = userLoginRepository.findById(user.getLoginId())
            .orElseThrow(() -> new NotFoundException("User", id));
        return toUserDetail(user, login);
    }

    @Transactional(readOnly = true)
    public UserEditView getForEdit(Long id) {
        User user = requireVisibleNonSystemUser(id, CorePermissions.USER_EDIT);
        UserLogin login = userLoginRepository.findById(user.getLoginId())
            .orElseThrow(() -> new NotFoundException("User", id));
        UserDetail detail = toUserDetail(user, login);
        return new UserEditView(
            detail.id(),
            detail.username(),
            detail.email(),
            login.getPhone(),
            detail.firstName(),
            detail.lastName(),
            detail.employeeCode(),
            detail.designation(),
            detail.active(),
            detail.mustResetPassword(),
            detail.lockedUntil(),
            detail.lastLoginAt(),
            detail.roles(),
            detail.branches(),
            detail.primaryBranchId(),
            detail.workspaces()
        );
    }

    @Transactional(readOnly = true)
    public UserFormOptions formOptions() {
        ScopeFilter filter = DataScopes.filter(CorePermissions.USER_EDIT);
        List<RoleRef> roles = roleRepository.findAllByActiveTrueOrderByNameAscCodeAsc().stream()
            .map(r -> new RoleRef(r.getId(), r.getCode(), r.getName(), r.getLoanType(), r.isActive()))
            .toList();
        List<BranchRef> branches = branchRepository.findAllByActiveTrueOrderByCodeAsc().stream()
            .filter(b -> filter.allowsBranch(b.getId()))
            .map(b -> new BranchRef(b.getId(), b.getCode(), b.getName(), b.getLoanType(), b.isActive(), false))
            .toList();
        return new UserFormOptions(roles, branches);
    }

    @Transactional
    public UserCreated create(UserCreateRequest req) {
        Set<Long> branchIds = new LinkedHashSet<>(req.branchIds());
        ScopeFilter editScope = DataScopes.filter(CorePermissions.USER_EDIT);
        assertBranchesWithinEditScope(editScope, branchIds);

        String username = UserAdminRules.normaliseUsername(req.username());
        String email = UserAdminRules.normaliseEmail(req.email());
        String phone = UserAdminRules.normalisePhone(req.phone());
        String firstName = req.firstName().trim();
        String lastName = UserAdminRules.normaliseOptionalText(req.lastName());
        String employeeCode = UserAdminRules.normaliseOptionalText(req.employeeCode());
        String designation = UserAdminRules.normaliseOptionalText(req.designation());
        Set<Long> roleIds = new LinkedHashSet<>(req.roleIds());

        List<RuleViolation> violations = new ArrayList<>();
        violations.addAll(UserAdminRules.validateUsername(req.username()));
        if (firstName.isEmpty() || firstName.length() > 60) {
            violations.add(new RuleViolation("firstName", "SIZE", "First name must be 1 to 60 characters"));
        }
        violations.addAll(UserAdminRules.validateEmail(email));
        violations.addAll(UserAdminRules.validatePhone(phone, req.phone()));
        violations.addAll(UserAdminRules.validateEmployeeCode(employeeCode));
        violations.addAll(userAccessRules.check(roleIds, branchIds));

        PrimaryBranchResult primaryResult = UserAdminRules.resolvePrimaryBranch(branchIds, req.primaryBranchId());
        violations.addAll(primaryResult.violations());

        List<Role> activeRoles = roleRepository.findAllByIdIn(roleIds).stream().filter(Role::isActive).toList();
        violations.addAll(UserAdminRules.checkSingleBranch(activeRoles, branchIds));
        violations.addAll(roleGrantGuard.checkCanGiveRoles(CurrentUsers.require().userId(), roleIds));

        if (!violations.isEmpty()) {
            throw new FieldValidationException(toFieldErrors(violations));
        }

        if (userLoginRepository.existsByUsername(username)) {
            throw new ConflictException("USERNAME_TAKEN", "Username already exists");
        }
        if (email != null && userLoginRepository.existsByEmail(email)) {
            throw new ConflictException("EMAIL_TAKEN", "Email already exists");
        }
        if (phone != null && userLoginRepository.existsByPhone(phone)) {
            throw new ConflictException("PHONE_TAKEN", "Phone already exists");
        }
        if (employeeCode != null && userRepository.existsByEmployeeCode(employeeCode)) {
            throw new ConflictException("EMPLOYEE_CODE_TAKEN", "Employee code already exists");
        }

        String temporaryPassword = temporaryPasswords.generate();
        UserLogin login = new UserLogin();
        login.setUsername(username);
        login.setEmail(email);
        login.setPhone(phone);
        login.setPasswordHash(passwordEncoder.encode(temporaryPassword));
        login.setMustResetPassword(true);
        login.setActive(true);
        UserLogin savedLogin = saveAndFlushLogin(login);

        User user = new User();
        user.setLoginId(savedLogin.getId());
        user.setFirstName(firstName);
        user.setLastName(lastName);
        user.setEmployeeCode(employeeCode);
        user.setDesignation(designation);
        user.setActive(true);
        User savedUser = saveAndFlushUser(user);

        List<UserRole> userRoles = roleIds.stream().sorted().map(rid -> {
            UserRole ur = new UserRole();
            ur.setUserId(savedUser.getId());
            ur.setRoleId(rid);
            return ur;
        }).toList();
        userRoleRepository.saveAll(userRoles);

        Long primaryId = primaryResult.primaryBranchId();
        List<UserBranch> userBranches = branchIds.stream().sorted().map(bid -> {
            UserBranch ub = new UserBranch();
            ub.setUserId(savedUser.getId());
            ub.setBranchId(bid);
            ub.setPrimaryBranch(Objects.equals(bid, primaryId));
            return ub;
        }).toList();
        userBranchRepository.saveAll(userBranches);

        Map<String, Object> auditAfter = new LinkedHashMap<>();
        auditAfter.put("username", savedLogin.getUsername());
        auditAfter.put("email", savedLogin.getEmail());
        auditAfter.put("phone", savedLogin.getPhone());
        auditAfter.put("firstName", savedUser.getFirstName());
        auditAfter.put("lastName", savedUser.getLastName());
        auditAfter.put("employeeCode", savedUser.getEmployeeCode());
        auditAfter.put("designation", savedUser.getDesignation());
        auditAfter.put("roleIds", roleIds.stream().sorted().toList());
        auditAfter.put("branchIds", branchIds.stream().sorted().toList());
        auditAfter.put("primaryBranchId", primaryId);
        auditLogService.record(new AuditEvent(
            "sn_core", "users", savedUser.getId(), AuditAction.INSERT, null, auditAfter, null));

        return new UserCreated(toUserDetail(savedUser, savedLogin), temporaryPassword);
    }

    @Transactional
    public UserDetail update(Long id, UserUpdateRequest req) {
        if (id == null || id.equals(SystemUser.ID)) {
            throw new NotFoundException("User", id);
        }
        User user = userRepository.lockById(id)
            .orElseThrow(() -> new NotFoundException("User", id));
        userScope.assertVisible(CorePermissions.USER_EDIT, id);

        Set<Long> wantedBranchIds = new LinkedHashSet<>(req.branchIds());
        ScopeFilter editScope = DataScopes.filter(CorePermissions.USER_EDIT);
        assertBranchesWithinEditScope(editScope, wantedBranchIds);

        UserLogin login = userLoginRepository.findForUpdateById(user.getLoginId())
            .orElseThrow(() -> new NotFoundException("User", id));

        String email = UserAdminRules.normaliseEmail(req.email());
        String phone = UserAdminRules.normalisePhone(req.phone());
        String firstName = req.firstName().trim();
        String lastName = UserAdminRules.normaliseOptionalText(req.lastName());
        String employeeCode = UserAdminRules.normaliseOptionalText(req.employeeCode());
        String designation = UserAdminRules.normaliseOptionalText(req.designation());
        Set<Long> wantedRoleIds = new LinkedHashSet<>(req.roleIds());

        List<UserRole> storedRoleRows = userRoleRepository.findByUserId(id);
        Set<Long> storedRoleIds = storedRoleRows.stream().map(UserRole::getRoleId)
            .collect(Collectors.toCollection(LinkedHashSet::new));
        List<UserBranch> storedBranchRows = userBranchRepository.findByUserId(id);
        Set<Long> storedBranchIds = storedBranchRows.stream().map(UserBranch::getBranchId)
            .collect(Collectors.toCollection(LinkedHashSet::new));
        Long storedPrimaryId = storedBranchRows.stream()
            .filter(UserBranch::isPrimaryBranch)
            .map(UserBranch::getBranchId)
            .findFirst()
            .orElse(null);

        Long callerId = CurrentUsers.require().userId();
        List<RuleViolation> violations = new ArrayList<>();
        violations.addAll(UserAdminRules.checkOwnAccessChange(
            callerId, id, storedRoleIds, wantedRoleIds, storedBranchIds, wantedBranchIds));

        if (firstName.isEmpty() || firstName.length() > 60) {
            violations.add(new RuleViolation("firstName", "SIZE", "First name must be 1 to 60 characters"));
        }
        violations.addAll(UserAdminRules.validateEmail(email));
        violations.addAll(UserAdminRules.validatePhone(phone, req.phone()));
        violations.addAll(UserAdminRules.validateEmployeeCode(employeeCode));

        PrimaryBranchResult primaryResult = UserAdminRules.resolvePrimaryBranch(wantedBranchIds, req.primaryBranchId());
        violations.addAll(primaryResult.violations());

        if (user.isActive()) {
            violations.addAll(userAccessRules.check(wantedRoleIds, wantedBranchIds));
            List<Role> activeRoles = roleRepository.findAllByIdIn(wantedRoleIds).stream()
                .filter(Role::isActive).toList();
            violations.addAll(UserAdminRules.checkSingleBranch(activeRoles, wantedBranchIds));

            Set<Long> addedRoles = wantedRoleIds.stream()
                .filter(rid -> !storedRoleIds.contains(rid))
                .collect(Collectors.toCollection(LinkedHashSet::new));
            violations.addAll(roleGrantGuard.checkCanGiveRoles(callerId, addedRoles));

            adminGuard.lockAdminLinks();
            if (adminGuard.leavesNoAdmin(id, wantedRoleIds, true)) {
                violations.add(new RuleViolation(
                    "roleIds", "LAST_ADMIN", "At least one active administrator must remain"));
            }
        }

        if (!violations.isEmpty()) {
            throw new FieldValidationException(toFieldErrors(violations));
        }

        Set<Long> removedBranches = storedBranchIds.stream()
            .filter(bid -> !wantedBranchIds.contains(bid))
            .collect(Collectors.toCollection(LinkedHashSet::new));
        List<RuleViolation> guardViolations = new ArrayList<>();
        for (Long removedBranchId : removedBranches.stream().sorted().toList()) {
            for (UserAccessChangeGuard guard : accessChangeGuards) {
                guardViolations.addAll(guard.beforeBranchRemoved(id, removedBranchId));
            }
        }
        if (!guardViolations.isEmpty()) {
            throw new FieldValidationException(toFieldErrors(guardViolations));
        }

        if (email != null && userLoginRepository.existsByEmailAndIdNot(email, login.getId())) {
            throw new ConflictException("EMAIL_TAKEN", "Email already exists");
        }
        if (phone != null && userLoginRepository.existsByPhoneAndIdNot(phone, login.getId())) {
            throw new ConflictException("PHONE_TAKEN", "Phone already exists");
        }
        if (employeeCode != null && userRepository.existsByEmployeeCodeAndIdNot(employeeCode, id)) {
            throw new ConflictException("EMPLOYEE_CODE_TAKEN", "Employee code already exists");
        }

        Map<String, Object> before = new LinkedHashMap<>();
        Map<String, Object> after = new LinkedHashMap<>();
        boolean emailChanged = !Objects.equals(login.getEmail(), email);
        if (emailChanged) {
            before.put("email", login.getEmail());
            after.put("email", email);
        }
        if (!Objects.equals(login.getPhone(), phone)) {
            before.put("phone", login.getPhone());
            after.put("phone", phone);
        }
        if (!Objects.equals(user.getFirstName(), firstName)) {
            before.put("firstName", user.getFirstName());
            after.put("firstName", firstName);
        }
        if (!Objects.equals(user.getLastName(), lastName)) {
            before.put("lastName", user.getLastName());
            after.put("lastName", lastName);
        }
        if (!Objects.equals(user.getEmployeeCode(), employeeCode)) {
            before.put("employeeCode", user.getEmployeeCode());
            after.put("employeeCode", employeeCode);
        }
        if (!Objects.equals(user.getDesignation(), designation)) {
            before.put("designation", user.getDesignation());
            after.put("designation", designation);
        }

        boolean rolesChanged = !storedRoleIds.equals(wantedRoleIds);
        if (rolesChanged) {
            before.put("roleIds", storedRoleIds.stream().sorted().toList());
            after.put("roleIds", wantedRoleIds.stream().sorted().toList());
        }
        boolean branchSetChanged = !storedBranchIds.equals(wantedBranchIds);
        if (branchSetChanged) {
            before.put("branchIds", storedBranchIds.stream().sorted().toList());
            after.put("branchIds", wantedBranchIds.stream().sorted().toList());
        }
        Long resolvedPrimaryId = primaryResult.primaryBranchId();
        boolean primaryChanged = !Objects.equals(storedPrimaryId, resolvedPrimaryId);
        if (primaryChanged) {
            before.put("primaryBranchId", storedPrimaryId);
            after.put("primaryBranchId", resolvedPrimaryId);
        }

        login.setEmail(email);
        login.setPhone(phone);
        UserLogin savedLogin = saveAndFlushLogin(login);

        user.setFirstName(firstName);
        user.setLastName(lastName);
        user.setEmployeeCode(employeeCode);
        user.setDesignation(designation);
        User savedUser = saveAndFlushUser(user);

        if (rolesChanged) {
            applyRoleDiff(id, storedRoleRows, wantedRoleIds);
        }
        if (branchSetChanged || primaryChanged) {
            applyBranchDiff(id, storedBranchRows, wantedBranchIds, resolvedPrimaryId);
        }

        if (!before.isEmpty()) {
            auditLogService.record(new AuditEvent(
                "sn_core", "users", id, AuditAction.UPDATE, before, after, null));
        }
        if (rolesChanged || branchSetChanged || emailChanged) {
            afterCommitRevoker.revokeAfterCommit(List.of(savedLogin.getId()), RevokeReason.ACCESS_CHANGED);
        }

        return toUserDetail(savedUser, savedLogin);
    }

    @Transactional
    public UserDetail deactivate(Long id, String reason) {
        if (id == null || id.equals(SystemUser.ID)) {
            throw new NotFoundException("User", id);
        }
        User user = userRepository.lockById(id)
            .orElseThrow(() -> new NotFoundException("User", id));
        userScope.assertVisible(CorePermissions.USER_DEACTIVATE, id);

        if (id.equals(CurrentUsers.require().userId())) {
            throw new RuleViolationException("DEACTIVATE_SELF", "You cannot deactivate your own account");
        }
        UserLogin login = userLoginRepository.findForUpdateById(user.getLoginId())
            .orElseThrow(() -> new NotFoundException("User", id));

        if (!user.isActive() && !login.isActive()) {
            return toUserDetail(user, login);
        }

        String trimmedReason = reason == null ? "" : reason.trim();
        if (trimmedReason.length() < 3 || trimmedReason.length() > 500) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("reason", "SIZE", "Reason must be 3 to 500 characters")));
        }

        Set<Long> storedRoleIds = userRoleRepository.findByUserId(id).stream()
            .map(UserRole::getRoleId).collect(Collectors.toSet());
        adminGuard.lockAdminLinks();
        if (adminGuard.leavesNoAdmin(id, storedRoleIds, false)) {
            throw new RuleViolationException("LAST_ADMIN", "At least one active administrator must remain");
        }

        List<RuleViolation> guardViolations = new ArrayList<>();
        for (UserAccessChangeGuard guard : accessChangeGuards) {
            guardViolations.addAll(guard.beforeDeactivate(id));
        }
        if (!guardViolations.isEmpty()) {
            throw new RuleViolationException(
                guardViolations.getFirst().code(),
                guardViolations.getFirst().detail(),
                toFieldErrors(guardViolations));
        }

        boolean prevUserActive = user.isActive();
        user.setActive(false);
        login.setActive(false);
        userLoginRepository.saveAndFlush(login);
        User savedUser = userRepository.saveAndFlush(user);

        auditLogService.record(new AuditEvent(
            "sn_core", "users", id, AuditAction.UPDATE,
            Map.of("active", prevUserActive), Map.of("active", false), trimmedReason));
        afterCommitRevoker.revokeAfterCommit(List.of(login.getId()), RevokeReason.DEACTIVATED);

        return toUserDetail(savedUser, login);
    }

    @Transactional
    public UserDetail activate(Long id) {
        if (id == null || id.equals(SystemUser.ID)) {
            throw new NotFoundException("User", id);
        }
        User user = userRepository.lockById(id)
            .orElseThrow(() -> new NotFoundException("User", id));
        userScope.assertVisible(CorePermissions.USER_DEACTIVATE, id);

        UserLogin login = userLoginRepository.findForUpdateById(user.getLoginId())
            .orElseThrow(() -> new NotFoundException("User", id));

        if (user.isActive() && login.isActive()) {
            return toUserDetail(user, login);
        }

        Set<Long> roleIds = userRoleRepository.findByUserId(id).stream()
            .map(UserRole::getRoleId).collect(Collectors.toCollection(LinkedHashSet::new));
        List<UserBranch> branches = userBranchRepository.findByUserId(id);
        Set<Long> branchIds = branches.stream()
            .map(UserBranch::getBranchId).collect(Collectors.toCollection(LinkedHashSet::new));
        Long primaryId = branches.stream()
            .filter(UserBranch::isPrimaryBranch)
            .map(UserBranch::getBranchId)
            .findFirst()
            .orElse(null);

        List<RuleViolation> violations = new ArrayList<>();
        violations.addAll(userAccessRules.check(roleIds, branchIds));
        violations.addAll(UserAdminRules.resolvePrimaryBranch(branchIds, primaryId).violations());
        List<Role> activeRoles = roleRepository.findAllByIdIn(roleIds).stream().filter(Role::isActive).toList();
        violations.addAll(UserAdminRules.checkSingleBranch(activeRoles, branchIds));
        if (!violations.isEmpty()) {
            throw new FieldValidationException(toFieldErrors(violations));
        }

        user.setActive(true);
        login.setActive(true);
        userLoginRepository.saveAndFlush(login);
        User savedUser = userRepository.saveAndFlush(user);

        auditLogService.record(new AuditEvent(
            "sn_core", "users", id, AuditAction.UPDATE,
            Map.of("active", false), Map.of("active", true), null));
        return toUserDetail(savedUser, login);
    }

    private User requireVisibleNonSystemUser(Long id, String permissionCode) {
        if (id == null || id.equals(SystemUser.ID)) {
            throw new NotFoundException("User", id);
        }
        User user = userRepository.findById(id)
            .orElseThrow(() -> new NotFoundException("User", id));
        userScope.assertVisible(permissionCode, id);
        return user;
    }

    private static void assertBranchesWithinEditScope(ScopeFilter editScope, Set<Long> branchIds) {
        if (editScope.isAll()) {
            return;
        }
        for (Long branchId : branchIds) {
            if (!editScope.allowsBranch(branchId)) {
                throw new ForbiddenException("Access denied outside branch scope");
            }
        }
    }

    private void applyRoleDiff(Long userId, List<UserRole> storedRows, Set<Long> wantedRoleIds) {
        List<UserRole> toDelete = storedRows.stream()
            .filter(r -> !wantedRoleIds.contains(r.getRoleId()))
            .toList();
        if (!toDelete.isEmpty()) {
            userRoleRepository.deleteAll(toDelete);
        }
        Set<Long> storedIds = storedRows.stream().map(UserRole::getRoleId).collect(Collectors.toSet());
        List<UserRole> toAdd = wantedRoleIds.stream()
            .filter(rid -> !storedIds.contains(rid))
            .sorted()
            .map(rid -> {
                UserRole ur = new UserRole();
                ur.setUserId(userId);
                ur.setRoleId(rid);
                return ur;
            }).toList();
        if (!toAdd.isEmpty()) {
            userRoleRepository.saveAll(toAdd);
        }
    }

    private void applyBranchDiff(
        Long userId,
        List<UserBranch> storedRows,
        Set<Long> wantedBranchIds,
        Long primaryBranchId
    ) {
        List<UserBranch> toDelete = storedRows.stream()
            .filter(b -> !wantedBranchIds.contains(b.getBranchId()))
            .toList();
        if (!toDelete.isEmpty()) {
            userBranchRepository.deleteAll(toDelete);
        }
        Map<Long, UserBranch> storedByBranch = storedRows.stream()
            .collect(Collectors.toMap(UserBranch::getBranchId, b -> b));
        List<UserBranch> toSave = new ArrayList<>();
        for (Long branchId : wantedBranchIds.stream().sorted().toList()) {
            boolean shouldBePrimary = Objects.equals(branchId, primaryBranchId);
            UserBranch existing = storedByBranch.get(branchId);
            if (existing != null) {
                if (existing.isPrimaryBranch() != shouldBePrimary) {
                    existing.setPrimaryBranch(shouldBePrimary);
                    toSave.add(existing);
                }
            } else {
                UserBranch created = new UserBranch();
                created.setUserId(userId);
                created.setBranchId(branchId);
                created.setPrimaryBranch(shouldBePrimary);
                toSave.add(created);
            }
        }
        if (!toSave.isEmpty()) {
            userBranchRepository.saveAll(toSave);
        }
    }

    private UserLogin saveAndFlushLogin(UserLogin login) {
        try {
            return userLoginRepository.saveAndFlush(login);
        } catch (DataIntegrityViolationException ex) {
            String msg = ex.getMostSpecificCause() != null ? ex.getMostSpecificCause().getMessage() : "";
            if (msg != null && msg.contains("uk_user_login_username")) {
                throw new ConflictException("USERNAME_TAKEN", "Username already exists");
            }
            if (msg != null && msg.contains("uk_user_login_email")) {
                throw new ConflictException("EMAIL_TAKEN", "Email already exists");
            }
            if (msg != null && msg.contains("uk_user_login_phone")) {
                throw new ConflictException("PHONE_TAKEN", "Phone already exists");
            }
            throw ex;
        }
    }

    private User saveAndFlushUser(User user) {
        try {
            return userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException ex) {
            String msg = ex.getMostSpecificCause() != null ? ex.getMostSpecificCause().getMessage() : "";
            if (msg != null && msg.contains("uk_users_employee_code")) {
                throw new ConflictException("EMPLOYEE_CODE_TAKEN", "Employee code already exists");
            }
            throw ex;
        }
    }

    private UserDetail toUserDetail(User user, UserLogin login) {
        List<UserRoleDetailRow> roleRows = userRoleRepository.findRoleDetailsByUserIdIn(List.of(user.getId()));
        List<RoleRef> roles = roleRows.stream()
            .map(r -> new RoleRef(r.getRoleId(), r.getCode(), r.getName(), r.getLoanType(), r.isActive()))
            .toList();

        List<UserBranchDetailRow> branchRows = userBranchRepository.findBranchDetailsByUserIdIn(List.of(user.getId()));
        List<BranchRef> branches = branchRows.stream()
            .map(b -> new BranchRef(
                b.getBranchId(), b.getCode(), b.getName(), b.getLoanType(), b.isActive(), b.isPrimaryBranch()))
            .toList();
        Long primaryBranchId = branches.stream()
            .filter(BranchRef::primary)
            .map(BranchRef::id)
            .findFirst()
            .orElse(null);

        EnumSet<LoanType> workspaces = EnumSet.noneOf(LoanType.class);
        for (RoleRef role : roles) {
            if (!role.active()) {
                continue;
            }
            if (role.appliesTo() == RoleLoanType.BUSINESS) {
                workspaces.add(LoanType.BUSINESS);
            } else if (role.appliesTo() == RoleLoanType.GROUP) {
                workspaces.add(LoanType.GROUP);
            } else if (role.appliesTo() == RoleLoanType.BOTH) {
                workspaces.add(LoanType.BUSINESS);
                workspaces.add(LoanType.GROUP);
            }
        }
        List<LoanType> sortedWorkspaces = workspaces.stream()
            .sorted(Comparator.comparing(LoanType::name))
            .toList();

        return new UserDetail(
            user.getId(),
            login.getUsername(),
            login.getEmail(),
            Mask.phone(login.getPhone()),
            user.getFirstName(),
            user.getLastName(),
            user.getEmployeeCode(),
            user.getDesignation(),
            user.isActive(),
            login.isMustResetPassword(),
            toOffset(login.getLockedUntil()),
            toOffset(login.getLastLoginAt()),
            roles,
            branches,
            primaryBranchId,
            sortedWorkspaces
        );
    }

    private static String formatDisplayName(User user) {
        if (user.getLastName() == null || user.getLastName().isBlank()) {
            return user.getFirstName();
        }
        return user.getFirstName() + " " + user.getLastName();
    }

    private static OffsetDateTime toOffset(LocalDateTime dt) {
        return dt == null ? null : dt.atZone(AppTime.IST).toOffsetDateTime();
    }

    private static List<FieldValidationError> toFieldErrors(List<RuleViolation> violations) {
        return violations.stream()
            .map(v -> new FieldValidationError(v.field(), v.code(), v.detail()))
            .toList();
    }

    private static String escapeLike(String input) {
        return input.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}

