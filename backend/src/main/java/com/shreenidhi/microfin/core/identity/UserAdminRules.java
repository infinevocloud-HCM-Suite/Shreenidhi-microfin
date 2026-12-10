package com.shreenidhi.microfin.core.identity;

import com.shreenidhi.microfin.common.error.RuleViolation;
import com.shreenidhi.microfin.core.identity.domain.Role;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Pure validation and normalisation helpers for staff user create/edit rules (T-24 rules 11–15, 23).
 */
public final class UserAdminRules {

    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[a-z0-9][a-z0-9._-]{2,59}$");
    private static final Pattern PHONE_PATTERN = Pattern.compile("^[6-9][0-9]{9}$");
    private static final Pattern EMPLOYEE_CODE_PATTERN = Pattern.compile("^[A-Za-z0-9/-]{1,20}$");
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    private UserAdminRules() {
    }

    /** Outcome of resolving the single primary branch from a user's selected branches. */
    public record PrimaryBranchResult(Long primaryBranchId, List<RuleViolation> violations) {
    }

    public static String normaliseUsername(String raw) {
        return raw == null ? null : raw.trim().toLowerCase(Locale.ROOT);
    }

    public static List<RuleViolation> validateUsername(String raw) {
        String normalised = normaliseUsername(raw);
        if (normalised == null || normalised.isEmpty()) {
            return List.of(new RuleViolation("username", "REQUIRED", "Username is required"));
        }
        if (!USERNAME_PATTERN.matcher(normalised).matches()) {
            return List.of(new RuleViolation(
                "username",
                "INVALID_FORMAT",
                "Username must be 3-60 characters of letters, digits, dots, underscores, or hyphens"));
        }
        return List.of();
    }

    public static String normaliseEmail(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim().toLowerCase(Locale.ROOT);
        return trimmed.isEmpty() ? null : trimmed;
    }

    public static List<RuleViolation> validateEmail(String normalisedEmail) {
        if (normalisedEmail == null) {
            return List.of();
        }
        if (normalisedEmail.length() > 120 || !EMAIL_PATTERN.matcher(normalisedEmail).matches()) {
            return List.of(new RuleViolation("email", "INVALID_FORMAT", "Email address is invalid"));
        }
        return List.of();
    }

    public static String normalisePhone(String raw) {
        if (raw == null) {
            return null;
        }
        String digits = raw.replaceAll("\\D", "");
        return digits.isEmpty() ? null : digits;
    }

    public static List<RuleViolation> validatePhone(String normalisedPhone, String rawPhone) {
        if (rawPhone == null || rawPhone.trim().isEmpty()) {
            return List.of();
        }
        if (normalisedPhone == null || !PHONE_PATTERN.matcher(normalisedPhone).matches()) {
            return List.of(new RuleViolation(
                "phone", "INVALID_FORMAT", "Phone must be a 10-digit Indian mobile number starting 6-9"));
        }
        return List.of();
    }

    public static String normaliseOptionalText(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public static List<RuleViolation> validateEmployeeCode(String normalised) {
        if (normalised == null) {
            return List.of();
        }
        if (!EMPLOYEE_CODE_PATTERN.matcher(normalised).matches()) {
            return List.of(new RuleViolation(
                "employeeCode",
                "INVALID_FORMAT",
                "Employee code may contain only letters, digits, hyphens, and slashes (max 20)"));
        }
        return List.of();
    }

    /** Resolves and validates the primary branch per T-24 rule 14. */
    public static PrimaryBranchResult resolvePrimaryBranch(Set<Long> branchIds, Long requestedPrimary) {
        Set<Long> safeBranches = branchIds == null ? Set.of() : branchIds;
        if (safeBranches.isEmpty()) {
            if (requestedPrimary != null) {
                return new PrimaryBranchResult(null, List.of(new RuleViolation(
                    "primaryBranchId", "PRIMARY_BRANCH_INVALID", "Primary branch must be null when no branch is assigned")));
            }
            return new PrimaryBranchResult(null, List.of());
        }
        if (requestedPrimary == null) {
            if (safeBranches.size() == 1) {
                return new PrimaryBranchResult(safeBranches.iterator().next(), List.of());
            }
            return new PrimaryBranchResult(null, List.of(new RuleViolation(
                "primaryBranchId", "PRIMARY_BRANCH_REQUIRED", "Select a primary branch when multiple branches are assigned")));
        }
        if (!safeBranches.contains(requestedPrimary)) {
            return new PrimaryBranchResult(null, List.of(new RuleViolation(
                "primaryBranchId", "PRIMARY_BRANCH_INVALID", "Primary branch must be one of the assigned branches")));
        }
        return new PrimaryBranchResult(requestedPrimary, List.of());
    }

    /** Enforces {@code roles.single_branch}: when every active role is single-branch, at most one branch is allowed. */
    public static List<RuleViolation> checkSingleBranch(Collection<Role> activeRoles, Set<Long> branchIds) {
        if (activeRoles == null || activeRoles.isEmpty() || branchIds == null || branchIds.size() <= 1) {
            return List.of();
        }
        boolean allSingleBranch = activeRoles.stream().allMatch(Role::isSingleBranch);
        if (allSingleBranch) {
            return List.of(new RuleViolation(
                "branchIds",
                "SINGLE_BRANCH_ONLY",
                "Users holding only single-branch roles can be assigned to at most one branch"));
        }
        return List.of();
    }

    /** Refuses changing the caller's own roles or branch links (T-24 rule 23). */
    public static List<RuleViolation> checkOwnAccessChange(
        Long callerId,
        Long targetId,
        Set<Long> storedRoleIds,
        Set<Long> wantedRoleIds,
        Set<Long> storedBranchIds,
        Set<Long> wantedBranchIds
    ) {
        if (!Objects.equals(callerId, targetId)) {
            return List.of();
        }
        List<RuleViolation> violations = new ArrayList<>();
        if (!Objects.equals(storedRoleIds, wantedRoleIds)) {
            violations.add(new RuleViolation(
                "roleIds", "OWN_ACCESS_CHANGE", "You cannot change your own roles"));
        }
        if (!Objects.equals(storedBranchIds, wantedBranchIds)) {
            violations.add(new RuleViolation(
                "branchIds", "OWN_ACCESS_CHANGE", "You cannot change your own branch assignments"));
        }
        return List.copyOf(violations);
    }
}

