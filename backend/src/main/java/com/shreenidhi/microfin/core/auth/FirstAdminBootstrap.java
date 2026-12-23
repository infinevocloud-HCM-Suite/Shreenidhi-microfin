package com.shreenidhi.microfin.core.auth;

import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.auth.AuthProperties.BootstrapAdmin;
import com.shreenidhi.microfin.core.auth.PasswordPolicy.PolicyViolation;
import com.shreenidhi.microfin.core.identity.domain.Role;
import com.shreenidhi.microfin.core.identity.domain.RoleRepository;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserLogin;
import com.shreenidhi.microfin.core.identity.domain.UserLoginRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRole;
import com.shreenidhi.microfin.core.identity.domain.UserRoleRepository;
import java.sql.SQLIntegrityConstraintViolationException;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Bootstraps the first administrator from environment settings when no active system admin exists (T-01 rule 18).
 */
@Slf4j
@Component
// T-30 rule 19: the Flyway migration job only migrates; it must not write users (and its sn_migrate
// datasource user is not meant for application writes).
@org.springframework.context.annotation.Profile("!migrate")
@RequiredArgsConstructor
public class FirstAdminBootstrap implements ApplicationRunner {

    private final AuthProperties authProperties;
    private final PasswordPolicy passwordPolicy;
    private final PasswordEncoder passwordEncoder;
    private final UserLoginRepository userLoginRepository;
    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final UserRoleRepository userRoleRepository;
    private final AuditLogService auditLogService;
    private final TransactionTemplate transactionTemplate;

    @Override
    public void run(ApplicationArguments args) {
        try {
            JobActor.set(SystemUser.ID);
            transactionTemplate.executeWithoutResult(status -> runInTx());
        } catch (DataIntegrityViolationException ex) {
            if (isDuplicateKeyError(ex)) {
                log.info("bootstrap admin created by another instance");
                return;
            }
            throw ex;
        } finally {
            JobActor.clear();
        }
    }

    static boolean isDuplicateKeyError(Throwable ex) {
        for (Throwable cur = ex; cur != null; cur = cur.getCause()) {
            if (cur instanceof SQLIntegrityConstraintViolationException sqlEx && sqlEx.getErrorCode() == 1062) {
                return true;
            }
        }
        return false;
    }

    private void runInTx() {
        if (userRoleRepository.existsActiveSystemAdmin()) {
            log.info("administrator present");
            return;
        }

        BootstrapAdmin cfg = authProperties.getBootstrapAdmin();
        String username = cfg.getUsername() == null ? "" : cfg.getUsername().trim();
        String password = cfg.getPassword() == null ? "" : cfg.getPassword();
        if (username.isEmpty() || password.isBlank()) {
            log.warn("no administrator and no bootstrap settings: nobody can log in");
            return;
        }

        String email = cfg.getEmail() == null || cfg.getEmail().isBlank() ? null : cfg.getEmail().trim();
        if (userLoginRepository.findByUsername(username).isPresent()
            || (email != null && userLoginRepository.findByEmail(email).isPresent())) {
            log.warn("bootstrap admin skipped: username '{}' is already taken", username);
            return;
        }

        List<PolicyViolation> violations = passwordPolicy.check(password, username, email, null);
        if (!violations.isEmpty()) {
            String codes = violations.stream().map(PolicyViolation::code).collect(Collectors.joining(", "));
            throw new IllegalStateException("Bootstrap admin password failed policy: " + codes);
        }

        UserLogin login = new UserLogin();
        login.setUsername(username);
        login.setEmail(email);
        login.setPasswordHash(passwordEncoder.encode(password));
        login.setMustResetPassword(true);
        login.setActive(true);
        login = userLoginRepository.save(login);

        String displayName = cfg.getName() == null || cfg.getName().isBlank() ? "Administrator" : cfg.getName().trim();
        User user = new User();
        user.setLoginId(login.getId());
        user.setFirstName(displayName);
        user.setActive(true);
        user = userRepository.save(user);

        List<Role> systemRoles = roleRepository.findAllBySystemRoleTrueAndActiveTrue();
        for (Role role : systemRoles) {
            UserRole ur = new UserRole();
            ur.setUserId(user.getId());
            ur.setRoleId(role.getId());
            userRoleRepository.save(ur);
        }

        List<String> roleCodes = systemRoles.stream().map(Role::getCode).sorted().toList();
        auditLogService.record(new AuditEvent(
            "sn_core",
            "users",
            user.getId(),
            AuditAction.INSERT,
            null,
            Map.of("username", username, "roles", roleCodes),
            "first admin from environment"
        ));
    }
}
