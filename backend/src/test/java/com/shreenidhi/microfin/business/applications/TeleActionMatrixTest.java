package com.shreenidhi.microfin.business.applications;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.business.applications.TeleAttemptCounter.SubjectState;
import com.shreenidhi.microfin.business.applications.api.TeleAttemptInput;
import com.shreenidhi.microfin.business.applications.domain.TeleAction;
import com.shreenidhi.microfin.business.applications.domain.TeleCallResult;
import com.shreenidhi.microfin.business.applications.domain.TelePerson;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link TeleActionMatrix} (T-52 U3). */
class TeleActionMatrixTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 23);
    private final TeleActionMatrix matrix = new TeleActionMatrix();

    @Test // U3
    void enforcesLogAttemptCompleteRejectAndNextCallOnRules() {
        SubjectState applicant3Failed = new SubjectState(
            TelePerson.APPLICANT, null, "9876543210", 3, 3, "UNREACHABLE");
        SubjectState g1Verified = new SubjectState(
            TelePerson.GUARANTOR_1, 10L, "9876500001", 1, 0, "VERIFIED");
        SubjectState g1None = new SubjectState(
            TelePerson.GUARANTOR_1, 10L, "9876500001", 0, 0, "NONE");

        // LOG_ATTEMPT with REFUSED -> TELE_USE_REJECT_ACTION
        assertThatThrownBy(() -> matrix.evaluate(
            TeleAction.LOG_ATTEMPT,
            List.of(new TeleAttemptInput(TelePerson.APPLICANT, TeleCallResult.REFUSED, null, null)),
            Map.of(TelePerson.APPLICANT, applicant3Failed),
            3, TODAY, null, null))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("TELE_USE_REJECT_ACTION");

        // Rule 10 order: UNREACHABLE over max listed before REFUSED still answers TELE_USE_REJECT_ACTION
        assertThatThrownBy(() -> matrix.evaluate(
            TeleAction.LOG_ATTEMPT,
            List.of(
                new TeleAttemptInput(TelePerson.APPLICANT, TeleCallResult.UNREACHABLE, TODAY.plusDays(1), null),
                new TeleAttemptInput(TelePerson.GUARANTOR_1, TeleCallResult.REFUSED, null, null)),
            Map.of(TelePerson.APPLICANT, applicant3Failed, TelePerson.GUARANTOR_1, g1None),
            3, TODAY, null, null))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("TELE_USE_REJECT_ACTION");

        // 3 failed + UNREACHABLE -> TELE_MAX_ATTEMPTS_REACHED
        assertThatThrownBy(() -> matrix.evaluate(
            TeleAction.LOG_ATTEMPT,
            List.of(new TeleAttemptInput(TelePerson.APPLICANT, TeleCallResult.UNREACHABLE, TODAY.plusDays(1), null)),
            Map.of(TelePerson.APPLICANT, applicant3Failed),
            3, TODAY, null, null))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("TELE_MAX_ATTEMPTS_REACHED");

        // 3 failed + VERIFIED via LOG_ATTEMPT -> ok
        assertThatCode(() -> matrix.evaluate(
            TeleAction.LOG_ATTEMPT,
            List.of(new TeleAttemptInput(TelePerson.APPLICANT, TeleCallResult.VERIFIED, null, "Spoke")),
            Map.of(TelePerson.APPLICANT, applicant3Failed),
            3, TODAY, null, null))
            .doesNotThrowAnyException();

        // COMPLETE with all verified -> ok
        assertThatCode(() -> matrix.evaluate(
            TeleAction.COMPLETE,
            List.of(new TeleAttemptInput(TelePerson.APPLICANT, TeleCallResult.VERIFIED, null, null)),
            Map.of(TelePerson.APPLICANT, applicant3Failed, TelePerson.GUARANTOR_1, g1Verified),
            3, TODAY, null, null))
            .doesNotThrowAnyException();

        // COMPLETE with CALL_BACK entry -> TELE_NOT_ALL_VERIFIED
        assertThatThrownBy(() -> matrix.evaluate(
            TeleAction.COMPLETE,
            List.of(new TeleAttemptInput(TelePerson.APPLICANT, TeleCallResult.CALL_BACK, TODAY, null)),
            Map.of(TelePerson.APPLICANT, applicant3Failed, TelePerson.GUARANTOR_1, g1Verified),
            3, TODAY, null, null))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("TELE_NOT_ALL_VERIFIED");

        // COMPLETE with guarantor not yet verified -> TELE_NOT_ALL_VERIFIED
        assertThatThrownBy(() -> matrix.evaluate(
            TeleAction.COMPLETE,
            List.of(new TeleAttemptInput(TelePerson.APPLICANT, TeleCallResult.VERIFIED, null, null)),
            Map.of(TelePerson.APPLICANT, applicant3Failed, TelePerson.GUARANTOR_1, g1None),
            3, TODAY, null, null))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("TELE_NOT_ALL_VERIFIED");

        // REJECT all verified -> TELE_CANNOT_REJECT_ALL_VERIFIED
        SubjectState applicantVerified = new SubjectState(
            TelePerson.APPLICANT, null, "9876543210", 1, 0, "VERIFIED");
        assertThatThrownBy(() -> matrix.evaluate(
            TeleAction.REJECT,
            List.of(),
            Map.of(TelePerson.APPLICANT, applicantVerified, TelePerson.GUARANTOR_1, g1Verified),
            3, TODAY, "Cannot reject all verified", null))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("TELE_CANNOT_REJECT_ALL_VERIFIED");

        // REJECT with 1 unreachable under max -> TELE_REJECT_NOT_ALLOWED
        SubjectState applicant1Failed = new SubjectState(
            TelePerson.APPLICANT, null, "9876543210", 1, 1, "UNREACHABLE");
        assertThatThrownBy(() -> matrix.evaluate(
            TeleAction.REJECT,
            List.of(),
            Map.of(TelePerson.APPLICANT, applicant1Failed, TelePerson.GUARANTOR_1, g1Verified),
            3, TODAY, "Only one call", null))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("TELE_REJECT_NOT_ALLOWED");

        // REJECT with REFUSED -> ok
        assertThatCode(() -> matrix.evaluate(
            TeleAction.REJECT,
            List.of(new TeleAttemptInput(TelePerson.APPLICANT, TeleCallResult.REFUSED, null, null)),
            Map.of(TelePerson.APPLICANT, applicant1Failed, TelePerson.GUARANTOR_1, g1Verified),
            3, TODAY, "Applicant refused verification", null))
            .doesNotThrowAnyException();

        // REJECT after max failed -> ok
        assertThatCode(() -> matrix.evaluate(
            TeleAction.REJECT,
            List.of(),
            Map.of(TelePerson.APPLICANT, applicant3Failed, TelePerson.GUARANTOR_1, g1Verified),
            3, TODAY, "Max attempts exhausted", null))
            .doesNotThrowAnyException();

        // UNREACHABLE without nextCallOn -> field error on nextCallOn
        assertThatThrownBy(() -> matrix.evaluate(
            TeleAction.LOG_ATTEMPT,
            List.of(new TeleAttemptInput(TelePerson.APPLICANT, TeleCallResult.UNREACHABLE, null, null)),
            Map.of(TelePerson.APPLICANT, applicant1Failed),
            3, TODAY, null, null))
            .isInstanceOf(FieldValidationException.class)
            .satisfies(ex -> assertThat(((FieldValidationException) ex).getErrors().get(0).field())
                .isEqualTo("nextCallOn"));

        // nextCallOn yesterday -> field error on nextCallOn
        assertThatThrownBy(() -> matrix.evaluate(
            TeleAction.LOG_ATTEMPT,
            List.of(new TeleAttemptInput(TelePerson.APPLICANT, TeleCallResult.UNREACHABLE, TODAY.minusDays(1), null)),
            Map.of(TelePerson.APPLICANT, applicant1Failed),
            3, TODAY, null, null))
            .isInstanceOf(FieldValidationException.class)
            .satisfies(ex -> assertThat(((FieldValidationException) ex).getErrors().get(0).field())
                .isEqualTo("nextCallOn"));
    }
}
