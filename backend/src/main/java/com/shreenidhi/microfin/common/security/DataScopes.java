package com.shreenidhi.microfin.common.security;

import com.shreenidhi.microfin.common.error.ForbiddenException;
import java.util.Collection;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Resolves a {@link ScopeFilter} from the authenticated {@link CurrentUser} for a scoped permission code. */
public final class DataScopes {

    private static volatile Map<String, PermissionCatalogueScanner.PermissionSpec> registry;

    private DataScopes() {
    }

    public static void register(Collection<PermissionCatalogueScanner.PermissionSpec> specs) {
        Map<String, PermissionCatalogueScanner.PermissionSpec> map = new ConcurrentHashMap<>();
        for (PermissionCatalogueScanner.PermissionSpec spec : specs) {
            map.put(spec.code(), spec);
        }
        registry = Map.copyOf(map);
    }

    static void clearRegistry() {
        registry = null;
    }

    public static ScopeFilter filter(String code) {
        CurrentUser user = CurrentUsers.require();
        PermissionCatalogueScanner.PermissionSpec spec = catalogue().get(code);
        if (spec != null && !spec.scopeApplies()) {
            throw new IllegalArgumentException("Data scope does not apply to permission: " + code);
        }
        DataScope scope = user.scopeOf(code)
            .orElseThrow(() -> new ForbiddenException("Missing permission: " + code));
        return new ScopeFilter(code, scope, user.userId(), user.branchIds());
    }

    /** Returns whether the permission catalogue marks {@code code} as branch-scoped ({@code scopeApplies = true}). */
    public static boolean isBranchScoped(String code) {
        if (code == null) {
            return false;
        }
        PermissionCatalogueScanner.PermissionSpec spec = catalogue().get(code);
        return spec != null && spec.scopeApplies();
    }

    private static Map<String, PermissionCatalogueScanner.PermissionSpec> catalogue() {
        Map<String, PermissionCatalogueScanner.PermissionSpec> current = registry;
        if (current == null) {
            register(PermissionCatalogueScanner.scanMainPackage("com.shreenidhi.microfin"));
            current = registry;
        }
        return current;
    }
}

