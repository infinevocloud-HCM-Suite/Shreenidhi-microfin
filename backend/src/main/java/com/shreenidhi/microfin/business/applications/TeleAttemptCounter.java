package com.shreenidhi.microfin.business.applications;

import com.shreenidhi.microfin.business.applications.domain.TeleCallResult;
import com.shreenidhi.microfin.business.applications.domain.TelePerson;
import com.shreenidhi.microfin.business.applications.domain.TeleVerification;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * Computes per-subject attempt numbers, same-phone failed counts, and current status (T-52 rule 7).
 */
@Component
public class TeleAttemptCounter {

    public record SubjectState(
        TelePerson person,
        Long guarantorId,
        String currentPhone,
        int maxAttemptNo,
        int failedCount,
        String status
    ) {
        public SubjectState withNewAttempt(TeleCallResult result) {
            int nextAttempt = maxAttemptNo + 1;
            int nextFailed = result == TeleCallResult.VERIFIED ? failedCount : failedCount + 1;
            return new SubjectState(person, guarantorId, currentPhone, nextAttempt, nextFailed, result.name());
        }
    }

    public SubjectState compute(
        TelePerson person,
        Long guarantorId,
        String currentPhone,
        List<TeleVerification> existingRows
    ) {
        List<TeleVerification> subjectRows = existingRows.stream()
            .filter(r -> r.getPerson() == person && Objects.equals(r.getGuarantorId(), guarantorId))
            .toList();

        int maxAttempt = subjectRows.stream()
            .mapToInt(TeleVerification::getAttemptNo)
            .max()
            .orElse(0);

        List<TeleVerification> validRows = subjectRows.stream()
            .filter(r -> Objects.equals(currentPhone, r.getPhoneCalled()))
            .sorted(Comparator.comparingInt(TeleVerification::getAttemptNo))
            .toList();

        int failedCount = (int) validRows.stream()
            .filter(r -> r.getResult() != TeleCallResult.VERIFIED)
            .count();

        String status = validRows.isEmpty()
            ? "NONE"
            : validRows.get(validRows.size() - 1).getResult().name();

        return new SubjectState(person, guarantorId, currentPhone, maxAttempt, failedCount, status);
    }
}
