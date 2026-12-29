package com.shreenidhi.microfin.common.security.token;

import com.shreenidhi.microfin.common.security.DataScope;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Implicit account action grants derived from {@link TokenStage}.
 * Mirrored from {@code AccountPermissions} because {@code common} cannot depend on {@code core}.
 */
public final class ImplicitGrants {

    public static final String ACCOUNT_VIEW = "account.view";
    public static final String ACCOUNT_PASSWORD_CHANGE = "account.password.change";
    public static final String ACCOUNT_WORKSPACE_PICK = "account.workspace.pick";
    public static final String ACCOUNT_LOGOUT = "account.logout";
    public static final String ACCOUNT_MENU_VIEW = "account.menu.view";
    public static final String ACCOUNT_BRANCHES = "account.branches";
    public static final String ACCOUNT_FILE_VIEW = "account.file.view";
    public static final String ACCOUNT_LANGUAGE_CHANGE = "account.language.change";

    public static final Set<String> PWD_CODES = Set.of(
        ACCOUNT_VIEW,
        ACCOUNT_PASSWORD_CHANGE,
        ACCOUNT_LOGOUT
    );

    public static final Set<String> WS_CODES = Set.of(
        ACCOUNT_VIEW,
        ACCOUNT_PASSWORD_CHANGE,
        ACCOUNT_WORKSPACE_PICK,
        ACCOUNT_LOGOUT
    );

    public static final Set<String> ALL_CODES = Set.of(
        ACCOUNT_VIEW,
        ACCOUNT_PASSWORD_CHANGE,
        ACCOUNT_WORKSPACE_PICK,
        ACCOUNT_LOGOUT,
        ACCOUNT_MENU_VIEW,
        ACCOUNT_BRANCHES,
        ACCOUNT_FILE_VIEW,
        ACCOUNT_LANGUAGE_CHANGE
    );

    private ImplicitGrants() {
    }

    public static Map<String, DataScope> forStage(TokenStage stage) {
        if (stage == null) {
            throw new IllegalArgumentException("TokenStage is required");
        }
        Set<String> codes = switch (stage) {
            case PWD -> PWD_CODES;
            case WS -> WS_CODES;
            case FULL -> ALL_CODES;
        };
        Map<String, DataScope> grants = new LinkedHashMap<>();
        codes.stream().sorted().forEach(code -> grants.put(code, DataScope.ALL));
        return Collections.unmodifiableMap(grants);
    }
}
