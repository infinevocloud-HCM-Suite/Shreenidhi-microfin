package com.shreenidhi.microfin.business.applications;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.business.applications.TeleAttemptCounter.SubjectState;
import com.shreenidhi.microfin.business.applications.domain.TeleCallResult;
import com.shreenidhi.microfin.business.applications.domain.TelePerson;
import com.shreenidhi.microfin.business.applications.domain.TeleVerification;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link TeleAttemptCounter} (T-52 U2). */
class TeleAttemptCounterTest {

    private final TeleAttemptCounter counter = new TeleAttemptCounter();

    @Test // U2
    void countsSamePhoneFailedAttemptsAndContinuesAttemptNoAcrossPhoneChanges() {
        List<TeleVerification> rows = List.of(
            row(TelePerson.APPLICANT, null, "9876543210", 1, TeleCallResult.UNREACHABLE),
            row(TelePerson.APPLICANT, null, "9876543210", 2, TeleCallResult.CALL_BACK),
            row(TelePerson.GUARANTOR_1, 50L, "9876500001", 1, TeleCallResult.UNREACHABLE)
        );

        // Same phone: maxAttemptNo = 2, failedCount = 2, status = CALL_BACK
        SubjectState samePhone = counter.compute(TelePerson.APPLICANT, null, "9876543210", rows);
        assertThat(samePhone.maxAttemptNo()).isEqualTo(2);
        assertThat(samePhone.failedCount()).isEqualTo(2);
        assertThat(samePhone.status()).isEqualTo("CALL_BACK");
        assertThat(samePhone.withNewAttempt(TeleCallResult.UNREACHABLE).maxAttemptNo()).isEqualTo(3);

        // Phone changed: maxAttemptNo continues at 2 (next = 3), failedCount restarts at 0, status = NONE
        SubjectState newPhone = counter.compute(TelePerson.APPLICANT, null, "9999988888", rows);
        assertThat(newPhone.maxAttemptNo()).isEqualTo(2);
        assertThat(newPhone.failedCount()).isEqualTo(0);
        assertThat(newPhone.status()).isEqualTo("NONE");
        assertThat(newPhone.withNewAttempt(TeleCallResult.UNREACHABLE).maxAttemptNo()).isEqualTo(3);

        // Replaced guarantor (new guarantorId 51L): starts at 0 (next = 1)
        SubjectState replacedG = counter.compute(TelePerson.GUARANTOR_1, 51L, "9876500002", rows);
        assertThat(replacedG.maxAttemptNo()).isEqualTo(0);
        assertThat(replacedG.failedCount()).isEqualTo(0);
        assertThat(replacedG.status()).isEqualTo("NONE");
        assertThat(replacedG.withNewAttempt(TeleCallResult.VERIFIED).maxAttemptNo()).isEqualTo(1);
    }

    private static TeleVerification row(
        TelePerson person,
        Long guarantorId,
        String phone,
        int attemptNo,
        TeleCallResult result
    ) {
        TeleVerification tv = new TeleVerification();
        tv.setPerson(person);
        tv.setGuarantorId(guarantorId);
        tv.setPhoneCalled(phone);
        tv.setAttemptNo(attemptNo);
        tv.setResult(result);
        return tv;
    }
}
