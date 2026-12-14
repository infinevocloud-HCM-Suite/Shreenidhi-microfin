package com.shreenidhi.microfin.core.masters;

import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.masters.domain.ActiveChildCount;
import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/** Shared validation, query, audit, and conflict-mapping helpers for location master services. */
final class LocationSupport {

    static final int PAGE_SIZE_MIN = 10;
    static final int PAGE_SIZE_MAX = 100;
    static final int SEARCH_MAX_LENGTH = 60;
    private static final int MYSQL_DUPLICATE_KEY = 1062;

    private LocationSupport() {
    }

    record ValidatedPage(String q, Pageable pageable) {
    }

    static ValidatedPage validatePageQuery(String rawQ, int page, int size, Sort sort) {
        List<FieldValidationError> errors = new ArrayList<>();
        if (page < 0) {
            errors.add(new FieldValidationError("page", "MIN", "Page must be >= 0"));
        }
        if (size < PAGE_SIZE_MIN || size > PAGE_SIZE_MAX) {
            errors.add(new FieldValidationError("size", "RANGE", "Page size must be between 10 and 100"));
        }
        String q = rawQ == null ? null : rawQ.trim();
        if (q != null && q.isEmpty()) {
            q = null;
        }
        if (q != null && q.length() > SEARCH_MAX_LENGTH) {
            errors.add(new FieldValidationError("q", "SIZE", "Search text must be at most 60 characters"));
        }
        if (!errors.isEmpty()) {
            throw new FieldValidationException(errors);
        }
        return new ValidatedPage(q, PageRequest.of(page, size, sort));
    }

    static Map<Long, Long> toCountMap(List<ActiveChildCount> rows) {
        Map<Long, Long> counts = new HashMap<>();
        for (ActiveChildCount row : rows) {
            counts.put(row.getParentId(), row.getTotal());
        }
        return counts;
    }

    static OffsetDateTime toOffset(LocalDateTime dt) {
        return dt == null ? null : dt.atZone(AppTime.IST).toOffsetDateTime();
    }

    static Predicate likeContains(CriteriaBuilder cb, Expression<String> path, String q) {
        String escaped = q.toLowerCase(Locale.ROOT)
            .replace("\\", "\\\\")
            .replace("%", "\\%")
            .replace("_", "\\_");
        return cb.like(cb.lower(path), "%" + escaped + "%", '\\');
    }

    static <T> T saveWithConflictMapping(Supplier<T> saver, Map<String, ConflictException> byConstraintName) {
        try {
            return saver.get();
        } catch (DataIntegrityViolationException ex) {
            if (isDuplicateKey(ex)) {
                String msg = ex.getMostSpecificCause() != null ? ex.getMostSpecificCause().getMessage() : "";
                if (msg != null) {
                    for (Map.Entry<String, ConflictException> entry : byConstraintName.entrySet()) {
                        if (msg.contains(entry.getKey())) {
                            throw entry.getValue();
                        }
                    }
                }
            }
            throw ex;
        }
    }

    private static boolean isDuplicateKey(DataIntegrityViolationException ex) {
        Throwable cur = ex;
        while (cur != null) {
            if (cur instanceof SQLException sqlEx) {
                if (sqlEx.getErrorCode() == MYSQL_DUPLICATE_KEY || "23000".equals(sqlEx.getSQLState())) {
                    return true;
                }
            }
            cur = cur.getCause();
        }
        String msg = ex.getMostSpecificCause() != null ? ex.getMostSpecificCause().getMessage() : null;
        return msg != null && msg.contains("Duplicate entry");
    }
}
