package com.shreenidhi.microfin.common.security;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.UnauthenticatedException;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Encodes and decodes {@link AccessClaims} into compact JWT claim maps ({@code uid, ws, br, pm}). */
public final class AccessClaimsCodec {

    public static final String CLAIM_USER_ID = "uid";
    public static final String CLAIM_WORKSPACE = "ws";
    public static final String CLAIM_BRANCHES = "br";
    public static final String CLAIM_PERMISSIONS = "pm";

    private AccessClaimsCodec() {
    }

    public static Map<String, Object> encode(AccessClaims claims) {
        if (claims == null || claims.userId() == null || claims.workspace() == null) {
            throw new IllegalArgumentException("AccessClaims userId and workspace are required");
        }
        List<Long> sortedBranches = claims.branchIds().stream().sorted().toList();
        Map<String, String> encodedGrants = new LinkedHashMap<>();
        claims.grants().entrySet().stream()
            .sorted(Map.Entry.comparingByKey())
            .forEach(entry -> encodedGrants.put(entry.getKey(), entry.getValue().letter()));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put(CLAIM_USER_ID, claims.userId());
        out.put(CLAIM_WORKSPACE, claims.workspace().name());
        out.put(CLAIM_BRANCHES, sortedBranches);
        out.put(CLAIM_PERMISSIONS, Collections.unmodifiableMap(encodedGrants));
        return Collections.unmodifiableMap(out);
    }

    public static AccessClaims decode(Map<String, ?> raw) {
        if (raw == null) {
            throw new UnauthenticatedException("Missing access claims");
        }
        Long userId = parseUserId(raw.get(CLAIM_USER_ID));
        LoanType workspace = parseWorkspace(raw.get(CLAIM_WORKSPACE));
        Set<Long> branchIds = parseBranches(raw.get(CLAIM_BRANCHES));
        Map<String, DataScope> grants = parseGrants(raw.get(CLAIM_PERMISSIONS));
        return new AccessClaims(userId, workspace, branchIds, grants);
    }

    private static Long parseUserId(Object value) {
        if (value instanceof Integer i) {
            return i.longValue();
        }
        if (value instanceof Long l) {
            return l;
        }
        if (value instanceof Number n && !(value instanceof Double) && !(value instanceof Float)) {
            return n.longValue();
        }
        throw new UnauthenticatedException("Invalid or missing user claim");
    }

    private static LoanType parseWorkspace(Object value) {
        if (!(value instanceof String s) || s.isBlank()) {
            throw new UnauthenticatedException("Invalid or missing workspace claim");
        }
        try {
            return LoanType.valueOf(s);
        } catch (IllegalArgumentException ex) {
            throw new UnauthenticatedException("Unknown workspace claim");
        }
    }

    private static Set<Long> parseBranches(Object value) {
        if (value == null) {
            return Set.of();
        }
        if (!(value instanceof Collection<?> col)) {
            throw new UnauthenticatedException("Invalid branch claim");
        }
        Set<Long> out = new LinkedHashSet<>();
        for (Object item : col) {
            if (item instanceof Integer i) {
                out.add(i.longValue());
            } else if (item instanceof Long l) {
                out.add(l);
            } else if (item instanceof Number n && !(item instanceof Double) && !(item instanceof Float)) {
                out.add(n.longValue());
            } else {
                throw new UnauthenticatedException("Invalid branch id in claim");
            }
        }
        return Set.copyOf(out);
    }

    private static Map<String, DataScope> parseGrants(Object value) {
        if (value == null) {
            return Map.of();
        }
        if (!(value instanceof Map<?, ?> map)) {
            throw new UnauthenticatedException("Invalid permission claim");
        }
        Map<String, DataScope> out = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (!(entry.getKey() instanceof String code) || code.isBlank()
                || !(entry.getValue() instanceof String letter)) {
                throw new UnauthenticatedException("Malformed permission grant claim");
            }
            try {
                out.put(code, DataScope.fromLetter(letter));
            } catch (IllegalArgumentException ex) {
                throw new UnauthenticatedException("Unknown scope letter in claim");
            }
        }
        return Collections.unmodifiableMap(out);
    }
}

