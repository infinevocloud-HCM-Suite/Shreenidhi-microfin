package com.shreenidhi.microfin.core.identity;

import com.shreenidhi.microfin.common.error.RuleViolation;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.stereotype.Component;

/**
 * Inert by default; enabled exclusively inside T-24 I23 to verify {@link UserAccessChangeGuard} wiring
 * without spawning an extra Spring Boot / MySQL Testcontainers context.
 */
@Component
class TestUserAccessChangeGuard implements UserAccessChangeGuard {

    static final AtomicBoolean ENABLED = new AtomicBoolean(false);

    @Override
    public List<RuleViolation> beforeBranchRemoved(Long userId, Long branchId) {
        if (!ENABLED.get()) {
            return List.of();
        }
        return List.of(new RuleViolation("branchIds", "AGENT_HAS_CUSTOMERS", "Has active loans"));
    }

    @Override
    public List<RuleViolation> beforeDeactivate(Long userId) {
        if (!ENABLED.get()) {
            return List.of();
        }
        return List.of(new RuleViolation("user", "AGENT_HAS_CUSTOMERS", "Has active loans"));
    }
}

