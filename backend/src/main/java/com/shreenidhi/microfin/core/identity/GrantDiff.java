package com.shreenidhi.microfin.core.identity;

import com.shreenidhi.microfin.common.security.DataScope;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/** Difference between a role's stored permission grants and the desired permission grants on save. */
public record GrantDiff(
    Set<String> added,
    Set<String> removed,
    Map<String, DataScope[]> scopeChanged
) {

    public GrantDiff {
        added = added == null ? Set.of() : Collections.unmodifiableSet(new LinkedHashSet<>(added));
        removed = removed == null ? Set.of() : Collections.unmodifiableSet(new LinkedHashSet<>(removed));
        scopeChanged = scopeChanged == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(scopeChanged));
    }

    public static GrantDiff of(Map<String, DataScope> stored, Map<String, DataScope> wanted) {
        Map<String, DataScope> safeStored = stored == null ? Map.of() : stored;
        Map<String, DataScope> safeWanted = wanted == null ? Map.of() : wanted;

        Set<String> added = new LinkedHashSet<>();
        Set<String> removed = new LinkedHashSet<>();
        Map<String, DataScope[]> scopeChanged = new LinkedHashMap<>();

        for (String code : safeStored.keySet()) {
            if (!safeWanted.containsKey(code)) {
                removed.add(code);
            } else {
                DataScope before = safeStored.get(code);
                DataScope after = safeWanted.get(code);
                if (before != after) {
                    scopeChanged.put(code, new DataScope[] {before, after});
                }
            }
        }
        for (String code : safeWanted.keySet()) {
            if (!safeStored.containsKey(code)) {
                added.add(code);
            }
        }
        return new GrantDiff(added, removed, scopeChanged);
    }

    public boolean isEmpty() {
        return added.isEmpty() && removed.isEmpty() && scopeChanged.isEmpty();
    }

    /** Returns true when any existing permission was removed or its scope was narrowed. */
    public boolean narrows() {
        if (!removed.isEmpty()) {
            return true;
        }
        for (DataScope[] pair : scopeChanged.values()) {
            DataScope before = pair[0];
            DataScope after = pair[1];
            if (DataScope.widest(before, after) != after) {
                return true;
            }
        }
        return false;
    }
}

