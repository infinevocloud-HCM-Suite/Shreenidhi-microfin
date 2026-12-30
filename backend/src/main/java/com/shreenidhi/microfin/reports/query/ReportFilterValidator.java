package com.shreenidhi.microfin.reports.query;

import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

/** Pure filter normalization and validation for the four core reports (T-26 rules 6–9 and §10). */
public final class ReportFilterValidator {

    public static final int DEFAULT_PAGE = 0;
    public static final int DEFAULT_SIZE = 20;
    public static final int MAX_SIZE = 100;
    public static final int MAX_SPAN_DAYS = 366;
    public static final int MIN_SEARCH_CHARS = 2;

    private ReportFilterValidator() {
    }

    public static DateRange validateLoanReportRange(LocalDate from, LocalDate to, LocalDate today) {
        if (from == null || to == null) {
            throw new RuleViolationException("INVALID_FILTER", "from and to dates are required");
        }
        validateDateRange(from, to, today);
        return new DateRange(from, to);
    }

    public static DateRange validateEfficiencyRange(LocalDate from, LocalDate to, LocalDate today) {
        LocalDate effectiveTo = to != null ? to : today;
        LocalDate effectiveFrom = from != null ? from : effectiveTo.withDayOfMonth(1);
        validateDateRange(effectiveFrom, effectiveTo, today);
        return new DateRange(effectiveFrom, effectiveTo);
    }

    /** Validates dashboard collection/pipeline period filters (T-22 rule 4). */
    public static DateRange validatePeriod(LocalDate from, LocalDate to, LocalDate today) {
        if (from == null && to == null) {
            return new DateRange(today, today);
        }
        if (from == null || to == null) {
            throw new RuleViolationException("VALIDATION_FAILED", "from and to dates must both be provided");
        }
        try {
            return validateEfficiencyRange(from, to, today);
        } catch (RuleViolationException ex) {
            throw new RuleViolationException("VALIDATION_FAILED", ex.getMessage());
        }
    }

    public static LocalDate validateAsOf(LocalDate asOf, LocalDate today) {
        LocalDate effective = asOf != null ? asOf : today;
        if (effective.isAfter(today)) {
            throw new RuleViolationException("INVALID_FILTER", "asOf cannot be after today (" + today + ")");
        }
        return effective;
    }

    public static DateRange validatePeriodDueRange(LocalDate from, LocalDate to, LocalDate today) {
        LocalDate effectiveFrom = from != null ? from : today;
        LocalDate effectiveTo = to != null ? to : effectiveFrom.plusDays(6);
        if (effectiveFrom.isAfter(effectiveTo)) {
            throw new RuleViolationException("INVALID_FILTER", "from date cannot be after to date");
        }
        long spanDays = ChronoUnit.DAYS.between(effectiveFrom, effectiveTo) + 1;
        if (spanDays > MAX_SPAN_DAYS) {
            throw new RuleViolationException("INVALID_FILTER", "Date span cannot exceed " + MAX_SPAN_DAYS + " days");
        }
        return new DateRange(effectiveFrom, effectiveTo);
    }

    public static PeriodDueStatus parsePeriodDueStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return PeriodDueStatus.ALL;
        }
        try {
            return PeriodDueStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new RuleViolationException("INVALID_FILTER", "Unsupported period due status: " + raw);
        }
    }

    public static OverdueBounds validateOverdueBounds(
        Integer minDaysOverdue,
        Integer maxDaysOverdue,
        BigDecimal minOverdueAmount
    ) {
        int minDays = minDaysOverdue != null ? minDaysOverdue : 1;
        if (minDays < 1) {
            throw new RuleViolationException("INVALID_FILTER", "minDaysOverdue must be >= 1");
        }
        if (maxDaysOverdue != null && maxDaysOverdue < minDays) {
            throw new RuleViolationException("INVALID_FILTER", "maxDaysOverdue must be >= minDaysOverdue");
        }
        if (minOverdueAmount != null && minOverdueAmount.compareTo(BigDecimal.ZERO) < 0) {
            throw new RuleViolationException("INVALID_FILTER", "minOverdueAmount must be >= 0");
        }
        return new OverdueBounds(minDays, maxDaysOverdue, minOverdueAmount);
    }

    public static PageSpec validatePage(Integer page, Integer size) {
        int p = page != null ? page : DEFAULT_PAGE;
        int s = size != null ? size : DEFAULT_SIZE;
        if (p < 0) {
            throw new RuleViolationException("INVALID_FILTER", "page must be >= 0");
        }
        if (s < 1 || s > MAX_SIZE) {
            throw new RuleViolationException("INVALID_FILTER", "size must be between 1 and " + MAX_SIZE);
        }
        return new PageSpec(p, s);
    }

    public static LoanStatus parseStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return LoanStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new RuleViolationException("INVALID_FILTER", "Unsupported loan status: " + raw);
        }
    }

    public static String normalizeSearch(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        if (trimmed.length() < MIN_SEARCH_CHARS) {
            throw new RuleViolationException(
                "INVALID_FILTER",
                "Search query q must have at least " + MIN_SEARCH_CHARS + " characters");
        }
        return trimmed;
    }

    private static void validateDateRange(LocalDate from, LocalDate to, LocalDate today) {
        if (from.isAfter(to)) {
            throw new RuleViolationException("INVALID_FILTER", "from date cannot be after to date");
        }
        if (to.isAfter(today)) {
            throw new RuleViolationException("INVALID_FILTER", "to date cannot be after today (" + today + ")");
        }
        long spanDays = ChronoUnit.DAYS.between(from, to) + 1;
        if (spanDays > MAX_SPAN_DAYS) {
            throw new RuleViolationException("INVALID_FILTER", "Date span cannot exceed " + MAX_SPAN_DAYS + " days");
        }
    }

    public record DateRange(LocalDate from, LocalDate to) {
    }

    public record OverdueBounds(int minDaysOverdue, Integer maxDaysOverdue, BigDecimal minOverdueAmount) {
    }

    public record PageSpec(int page, int size) {
    }

    public enum PeriodDueStatus {
        ALL,
        UNPAID,
        OVERDUE,
        PAID
    }
}
