package com.shreenidhi.microfin.common.security;

import jakarta.persistence.criteria.Path;
import jakarta.persistence.criteria.Root;
import java.util.function.Function;
import org.springframework.data.jpa.domain.Specification;

/** Builds JPA {@link Specification} predicates enforcing {@link ScopeFilter} branch and own constraints. */
public final class ScopeSpecifications {

    private ScopeSpecifications() {
    }

    public static <T> Specification<T> of(
        ScopeFilter filter,
        String branchAttributePath,
        Function<ScopeFilter, Specification<T>> own
    ) {
        if (filter == null) {
            throw new IllegalArgumentException("ScopeFilter is required");
        }
        if (filter.isAll()) {
            return Specification.unrestricted();
        }
        if (branchAttributePath == null || branchAttributePath.isBlank()) {
            throw new IllegalArgumentException("branchAttributePath is required");
        }
        Specification<T> branchSpec = (root, query, cb) -> resolvePath(root, branchAttributePath).in(filter.branchParam());
        if (filter.isBranch()) {
            return branchSpec;
        }
        if (own == null) {
            throw new IllegalStateException("OWN scope requires an own-predicate for " + filter.code());
        }
        Specification<T> ownSpec = own.apply(filter);
        if (ownSpec == null) {
            throw new IllegalStateException("OWN predicate returned null for " + filter.code());
        }
        return ownSpec.and(branchSpec);
    }

    private static Path<Object> resolvePath(Root<?> root, String attributePath) {
        Path<Object> current = root.get(attributePath.contains(".")
            ? attributePath.substring(0, attributePath.indexOf('.'))
            : attributePath);
        int dot = attributePath.indexOf('.');
        while (dot >= 0) {
            int nextDot = attributePath.indexOf('.', dot + 1);
            String segment = nextDot >= 0
                ? attributePath.substring(dot + 1, nextDot)
                : attributePath.substring(dot + 1);
            current = current.get(segment);
            dot = nextDot;
        }
        return current;
    }
}

