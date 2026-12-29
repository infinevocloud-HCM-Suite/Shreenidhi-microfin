package com.shreenidhi.microfin.business.applications;

import com.shreenidhi.microfin.business.applications.TeleAttemptCounter.SubjectState;
import com.shreenidhi.microfin.business.applications.api.TeleAttemptInput;
import com.shreenidhi.microfin.business.applications.domain.TeleAction;
import com.shreenidhi.microfin.business.applications.domain.TeleCallResult;
import com.shreenidhi.microfin.business.applications.domain.TelePerson;
import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Evaluates the tele-verification action matrix and attempt field rules (T-52 rules 6, 8, 10).
 */
@Component
public class TeleActionMatrix {

    private static final int MIN_REMARKS = 5;
    private static final int MAX_REMARKS = 500;

    public Map<TelePerson, SubjectState> evaluate(
        TeleAction action,
        List<TeleAttemptInput> attempts,
        Map<TelePerson, SubjectState> initialSubjects,
        long maxAttempts,
        LocalDate today,
        String remarks,
        String toStage
    ) {
        if (action == null) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("action", "VALIDATION_FAILED", "action is required")));
        }

        List<TeleAttemptInput> safeAttempts = attempts == null ? List.of() : attempts;
        validateAttemptInputs(safeAttempts, initialSubjects, today);

        Map<TelePerson, SubjectState> updated = new EnumMap<>(TelePerson.class);
        updated.putAll(initialSubjects);
        for (TeleAttemptInput attempt : safeAttempts) {
            SubjectState current = updated.get(attempt.person());
            updated.put(attempt.person(), current.withNewAttempt(attempt.result()));
        }

        switch (action) {
            case LOG_ATTEMPT -> validateLogAttempt(safeAttempts, updated, maxAttempts);
            case COMPLETE -> validateComplete(safeAttempts, updated);
            case REJECT -> validateReject(updated, maxAttempts, remarks);
            case SEND_BACK -> validateSendBack(safeAttempts, remarks, toStage);
        }
        return updated;
    }

    private static void validateAttemptInputs(
        List<TeleAttemptInput> attempts,
        Map<TelePerson, SubjectState> subjects,
        LocalDate today
    ) {
        Set<TelePerson> seen = new HashSet<>();
        for (int i = 0; i < attempts.size(); i++) {
            TeleAttemptInput a = attempts.get(i);
            if (a.person() == null || a.result() == null) {
                throw new FieldValidationException(List.of(
                    new FieldValidationError("attempts[" + i + "]", "VALIDATION_FAILED",
                        "person and result are required")));
            }
            if (!subjects.containsKey(a.person())) {
                throw new FieldValidationException(List.of(
                    new FieldValidationError("attempts[" + i + "].person", "VALIDATION_FAILED",
                        "Subject " + a.person() + " is not active on this application")));
            }
            if (!seen.add(a.person())) {
                throw new FieldValidationException(List.of(
                    new FieldValidationError("attempts[" + i + "].person", "VALIDATION_FAILED",
                        "Duplicate person " + a.person() + " in attempts")));
            }
            if (a.result() == TeleCallResult.UNREACHABLE || a.result() == TeleCallResult.CALL_BACK) {
                if (a.nextCallOn() == null || a.nextCallOn().isBefore(today)) {
                    throw new FieldValidationException(List.of(
                        new FieldValidationError("nextCallOn", "VALIDATION_FAILED",
                            "nextCallOn is required and must be on or after " + today)));
                }
            }
            if (a.remarks() != null && a.remarks().trim().length() > MAX_REMARKS) {
                throw new FieldValidationException(List.of(
                    new FieldValidationError("attempts[" + i + "].remarks", "VALIDATION_FAILED",
                        "remarks must be at most " + MAX_REMARKS + " characters")));
            }
        }
    }

    private static void validateLogAttempt(
        List<TeleAttemptInput> attempts,
        Map<TelePerson, SubjectState> updated,
        long maxAttempts
    ) {
        if (attempts.isEmpty()) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("attempts", "VALIDATION_FAILED",
                    "attempts must not be empty for LOG_ATTEMPT")));
        }
        // Rule 10 order: any NOT_VERIFIED / REFUSED entry is refused before the per-entry max check.
        for (TeleAttemptInput a : attempts) {
            if (a.result() == TeleCallResult.NOT_VERIFIED || a.result() == TeleCallResult.REFUSED) {
                throw new RuleViolationException(
                    "TELE_USE_REJECT_ACTION",
                    "Result " + a.result() + " must be submitted with action REJECT");
            }
        }
        for (TeleAttemptInput a : attempts) {
            if (a.result() == TeleCallResult.UNREACHABLE || a.result() == TeleCallResult.CALL_BACK) {
                SubjectState after = updated.get(a.person());
                if (after.failedCount() > maxAttempts) {
                    throw new RuleViolationException(
                        "TELE_MAX_ATTEMPTS_REACHED",
                        "Maximum failed attempts (" + maxAttempts + ") reached for " + a.person());
                }
            }
        }
    }

    private static void validateComplete(
        List<TeleAttemptInput> attempts,
        Map<TelePerson, SubjectState> updated
    ) {
        for (TeleAttemptInput a : attempts) {
            if (a.result() != TeleCallResult.VERIFIED) {
                throw new RuleViolationException(
                    "TELE_NOT_ALL_VERIFIED",
                    "COMPLETE only accepts VERIFIED entries (found " + a.result() + " for " + a.person() + ")");
            }
        }
        List<String> notVerified = new ArrayList<>();
        for (SubjectState s : updated.values()) {
            if (!TeleCallResult.VERIFIED.name().equals(s.status())) {
                notVerified.add(s.person().name() + " (" + s.status() + ")");
            }
        }
        if (!notVerified.isEmpty()) {
            throw new RuleViolationException(
                "TELE_NOT_ALL_VERIFIED",
                "All active subjects must be VERIFIED; pending: " + String.join(", ", notVerified));
        }
    }

    private static void validateReject(
        Map<TelePerson, SubjectState> updated,
        long maxAttempts,
        String remarks
    ) {
        requireRemarks(remarks);

        boolean allVerified = updated.values().stream()
            .allMatch(s -> TeleCallResult.VERIFIED.name().equals(s.status()));
        if (allVerified) {
            throw new RuleViolationException(
                "TELE_CANNOT_REJECT_ALL_VERIFIED",
                "Cannot reject tele-verification when all active subjects are VERIFIED");
        }

        boolean eligible = updated.values().stream().anyMatch(s ->
            TeleCallResult.NOT_VERIFIED.name().equals(s.status())
                || TeleCallResult.REFUSED.name().equals(s.status())
                || (s.failedCount() >= maxAttempts && !TeleCallResult.VERIFIED.name().equals(s.status())));
        if (!eligible) {
            throw new RuleViolationException(
                "TELE_REJECT_NOT_ALLOWED",
                "Reject requires at least one subject with NOT_VERIFIED/REFUSED or max failed attempts reached");
        }
    }

    private static void validateSendBack(
        List<TeleAttemptInput> attempts,
        String remarks,
        String toStage
    ) {
        if (!attempts.isEmpty()) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("attempts", "VALIDATION_FAILED",
                    "attempts must be empty when sending back")));
        }
        requireRemarks(remarks);
        if (toStage == null || toStage.isBlank()) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("toStage", "VALIDATION_FAILED", "toStage is required")));
        }
    }

    private static void requireRemarks(String raw) {
        String trimmed = raw == null ? null : raw.trim();
        if (trimmed == null || trimmed.length() < MIN_REMARKS || trimmed.length() > MAX_REMARKS) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("remarks", "VALIDATION_FAILED",
                    "remarks must be between " + MIN_REMARKS + " and " + MAX_REMARKS + " characters")));
        }
    }
}
