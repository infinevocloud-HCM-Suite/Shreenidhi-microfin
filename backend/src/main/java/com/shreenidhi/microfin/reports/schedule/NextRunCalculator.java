package com.shreenidhi.microfin.reports.schedule;

import com.shreenidhi.microfin.common.error.RuleViolationException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/** Computes the next IST execution timestamp strictly after {@code afterNow} for a schedule (T-26 rule 13). */
public final class NextRunCalculator {

    private static final DateTimeFormatter STRICT_TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final Map<String, DayOfWeek> DOW_CODES = Map.of(
        "MON", DayOfWeek.MONDAY,
        "TUE", DayOfWeek.TUESDAY,
        "WED", DayOfWeek.WEDNESDAY,
        "THU", DayOfWeek.THURSDAY,
        "FRI", DayOfWeek.FRIDAY,
        "SAT", DayOfWeek.SATURDAY,
        "SUN", DayOfWeek.SUNDAY);

    private NextRunCalculator() {
    }

    public static LocalTime parseRunTime(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new RuleViolationException("VALIDATION_FAILED", "runTime is required (HH:mm)");
        }
        try {
            return LocalTime.parse(raw.trim(), STRICT_TIME);
        } catch (DateTimeParseException ex) {
            throw new RuleViolationException("VALIDATION_FAILED", "runTime must use HH:mm format: " + raw);
        }
    }

    public static String normalizeDayOfWeek(ScheduleFrequency frequency, String raw) {
        if (frequency != ScheduleFrequency.WEEKLY) {
            return null;
        }
        if (raw == null || raw.isBlank()) {
            throw new RuleViolationException("VALIDATION_FAILED", "dayOfWeek (MON..SUN) is required for WEEKLY");
        }
        String code = raw.trim().toUpperCase(Locale.ROOT);
        if (!DOW_CODES.containsKey(code)) {
            throw new RuleViolationException("VALIDATION_FAILED", "Invalid dayOfWeek: " + raw);
        }
        return code;
    }

    public static Integer normalizeDayOfMonth(ScheduleFrequency frequency, Integer raw) {
        if (frequency != ScheduleFrequency.MONTHLY) {
            return null;
        }
        if (raw == null || raw < 1 || raw > 31) {
            throw new RuleViolationException(
                "VALIDATION_FAILED",
                "dayOfMonth must be between 1 and 31 for MONTHLY");
        }
        return raw;
    }

    public static LocalDateTime nextRunAfter(
        ScheduleFrequency frequency,
        LocalTime runTime,
        String dayOfWeek,
        Integer dayOfMonth,
        LocalDateTime afterNow
    ) {
        Objects.requireNonNull(frequency, "frequency must not be null");
        Objects.requireNonNull(runTime, "runTime must not be null");
        Objects.requireNonNull(afterNow, "afterNow must not be null");

        LocalDate baseDate = afterNow.toLocalDate();
        return switch (frequency) {
            case DAILY -> {
                LocalDateTime candidate = baseDate.atTime(runTime);
                yield candidate.isAfter(afterNow) ? candidate : baseDate.plusDays(1).atTime(runTime);
            }
            case WEEKLY -> {
                DayOfWeek target = DOW_CODES.get(normalizeDayOfWeek(ScheduleFrequency.WEEKLY, dayOfWeek));
                int delta = (target.getValue() - baseDate.getDayOfWeek().getValue() + 7) % 7;
                LocalDateTime candidate = baseDate.plusDays(delta).atTime(runTime);
                yield candidate.isAfter(afterNow) ? candidate : candidate.plusWeeks(1);
            }
            case MONTHLY -> {
                int dom = normalizeDayOfMonth(ScheduleFrequency.MONTHLY, dayOfMonth);
                YearMonth ym = YearMonth.from(baseDate);
                LocalDateTime candidate = ym.atDay(Math.min(dom, ym.lengthOfMonth())).atTime(runTime);
                if (candidate.isAfter(afterNow)) {
                    yield candidate;
                }
                YearMonth nextYm = ym.plusMonths(1);
                yield nextYm.atDay(Math.min(dom, nextYm.lengthOfMonth())).atTime(runTime);
            }
        };
    }
}
