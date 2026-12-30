package com.shreenidhi.microfin.ledger.collection;

import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.ledger.collection.api.DueLoanStatus;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Validation and query-parameter parsing for Collection screen endpoints (T-20 rules 7, 9, 10). */
public final class CollectionFilterSupport {

    static final int DEFAULT_PAGE_SIZE = 20;
    static final int MAX_PAGE_SIZE = 100;
    private static final int MIN_SEARCH_LENGTH = 2;
    private static final int MIN_DIGIT_SEARCH_LENGTH = 3;
    private static final int MAX_SEARCH_LENGTH = 60;
    private static final long MAX_HISTORY_SPAN_DAYS = 90L;

    static final Set<DueLoanStatus> DEFAULT_DUE_STATUSES = EnumSet.of(
        DueLoanStatus.DUE,
        DueLoanStatus.OVERDUE,
        DueLoanStatus.PARTIAL,
        DueLoanStatus.PAID_TODAY);

    private CollectionFilterSupport() {
    }

    static StatusFilter parseStatuses(List<String> rawStatuses) {
        if (rawStatuses == null || rawStatuses.isEmpty()) {
            return new StatusFilter(DEFAULT_DUE_STATUSES, false);
        }
        EnumSet<DueLoanStatus> parsed = EnumSet.noneOf(DueLoanStatus.class);
        boolean sawToken = false;
        boolean sawAll = false;
        for (String item : rawStatuses) {
            if (item == null || item.isBlank()) {
                continue;
            }
            for (String part : item.split(",")) {
                String token = part.trim().toUpperCase(Locale.ROOT);
                if (token.isEmpty()) {
                    continue;
                }
                sawToken = true;
                if ("ALL".equals(token)) {
                    sawAll = true;
                    parsed.addAll(EnumSet.allOf(DueLoanStatus.class));
                    continue;
                }
                try {
                    parsed.add(DueLoanStatus.valueOf(token));
                } catch (IllegalArgumentException ex) {
                    throw new RuleViolationException("INVALID_FILTER", "Unknown collection status: " + part.trim());
                }
            }
        }
        if (!sawToken) {
            return new StatusFilter(DEFAULT_DUE_STATUSES, false);
        }
        boolean allSelected = sawAll || parsed.size() == DueLoanStatus.values().length;
        return new StatusFilter(Set.copyOf(parsed), allSelected);
    }

    static DuesSort parseDuesSort(String rawSort) {
        if (rawSort == null || rawSort.isBlank()) {
            return DuesSort.TOTAL_DUE_DESC;
        }
        String[] parts = rawSort.split(",");
        if (parts.length != 2) {
            throw new RuleViolationException("INVALID_FILTER", "Unsupported sort: " + rawSort);
        }
        String prop = parts[0].trim();
        String dir = parts[1].trim().toLowerCase(Locale.ROOT);
        if ("totalDue".equals(prop) && "desc".equals(dir)) {
            return DuesSort.TOTAL_DUE_DESC;
        }
        if ("loanNumber".equals(prop) && "asc".equals(dir)) {
            return DuesSort.LOAN_NUMBER_ASC;
        }
        if ("overdueInstalments".equals(prop) && "desc".equals(dir)) {
            return DuesSort.OVERDUE_INSTALMENTS_DESC;
        }
        throw new RuleViolationException("INVALID_FILTER", "Unsupported sort: " + rawSort);
    }

    public static String validateSearchQuery(String rawQ) {
        if (rawQ == null) {
            return null;
        }
        String trimmed = rawQ.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() < MIN_SEARCH_LENGTH || trimmed.length() > MAX_SEARCH_LENGTH) {
            throw new RuleViolationException(
                "INVALID_FILTER", "Search query must be between 2 and 60 characters");
        }
        if (trimmed.chars().allMatch(Character::isDigit) && trimmed.length() < MIN_DIGIT_SEARCH_LENGTH) {
            throw new RuleViolationException(
                "INVALID_FILTER", "Digit search requires at least 3 characters");
        }
        return trimmed;
    }

    public static void validatePageParams(int page, int size) {
        if (page < 0) {
            throw new RuleViolationException("INVALID_FILTER", "Page index must be non-negative");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new RuleViolationException("INVALID_PAGE_SIZE", "Page size must be between 1 and 100");
        }
    }

    static DateWindow validateHistoryDates(LocalDate from, LocalDate to, LocalDate today) {
        LocalDate effectiveTo = to != null ? to : today;
        LocalDate effectiveFrom = from != null ? from : today.minusDays(30);
        if (effectiveFrom.isAfter(effectiveTo)) {
            throw new RuleViolationException("INVALID_FILTER", "from date cannot be after to date");
        }
        if (ChronoUnit.DAYS.between(effectiveFrom, effectiveTo) > MAX_HISTORY_SPAN_DAYS) {
            throw new RuleViolationException(
                "INVALID_FILTER", "History date range cannot exceed 90 days");
        }
        return new DateWindow(effectiveFrom, effectiveTo);
    }

    static PaymentMode parsePaymentMode(String rawMode) {
        if (rawMode == null || rawMode.isBlank()) {
            return null;
        }
        try {
            return PaymentMode.valueOf(rawMode.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new RuleViolationException("INVALID_FILTER", "Unknown payment mode: " + rawMode.trim());
        }
    }

    public static String likeContainsPattern(String q) {
        String escaped = q.toLowerCase(Locale.ROOT)
            .replace("!", "!!")
            .replace("%", "!%")
            .replace("_", "!_");
        return "%" + escaped + "%";
    }

    record StatusFilter(Set<DueLoanStatus> statuses, boolean allSelected) {
    }

    record DateWindow(LocalDate from, LocalDate to) {
    }

    enum DuesSort {
        TOTAL_DUE_DESC,
        LOAN_NUMBER_ASC,
        OVERDUE_INSTALMENTS_DESC
    }
}
