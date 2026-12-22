package com.shreenidhi.microfin.business.applications;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.business.applications.api.GuarantorInput;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.core.settings.LookupService;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Unit tests for guarantor count and identity validation (T-34 spec §11 U4). */
class GuarantorValidatorTest {

    private static final String VALID_AADHAAR_1 = "999988887779";
    private static final String VALID_AADHAAR_2 = "999988887780";

    private static LookupService lookup() {
        LookupService ls = mock(LookupService.class);
        when(ls.exists("RELATION", "SPOUSE")).thenReturn(true);
        when(ls.exists("RELATION", "OTHER")).thenReturn(true);
        return ls;
    }

    @Test // U4
    void guarantorValidationCoversCountIdentityRelationAndDuplicates() {
        LookupService ls = lookup();

        assertThatThrownBy(() -> BusinessApplicationValidator.validateGuarantors(List.of(), ls, new ArrayList<>()))
            .isInstanceOf(RuleViolationException.class)
            .extracting(ex -> ((RuleViolationException) ex).getCode())
            .isEqualTo("GUARANTOR_COUNT_INVALID");

        GuarantorInput valid1 = new GuarantorInput(
            "Suresh Rao", "9876543210", VALID_AADHAAR_1, "ABCDE1234F", "SPOUSE", null, null, null);
        GuarantorInput valid2 = new GuarantorInput(
            "Mahesh Rao", "9876543211", VALID_AADHAAR_2, null, "SPOUSE", null, "  ", null);
        GuarantorInput valid3 = new GuarantorInput(
            "Third", "9876543212", "222233334444", null, "SPOUSE", null, null, null);

        assertThatThrownBy(() -> BusinessApplicationValidator.validateGuarantors(
            List.of(valid1, valid2, valid3), ls, new ArrayList<>()))
            .isInstanceOf(RuleViolationException.class)
            .extracting(ex -> ((RuleViolationException) ex).getCode())
            .isEqualTo("GUARANTOR_COUNT_INVALID");

        // Bad Verhoeff, bad phone, bad PAN, inactive relation
        GuarantorInput badAll = new GuarantorInput(
            "Bad", "5123456789", "999988887770", "ABCDE12345", "OLD_REL", null, null, null);
        assertThatThrownBy(() -> BusinessApplicationValidator.validateGuarantors(
            List.of(badAll), ls, new ArrayList<>()))
            .isInstanceOf(FieldValidationException.class)
            .satisfies(ex -> assertThat(((FieldValidationException) ex).getErrors())
                .extracting(e -> e.code())
                .containsExactlyInAnyOrder("INVALID_AADHAAR", "INVALID_PHONE", "INVALID_PAN", "UNKNOWN_RELATION"));

        // OTHER without relationOther
        GuarantorInput otherMissing = new GuarantorInput(
            "Other", "9876543210", VALID_AADHAAR_1, null, "OTHER", null, null, null);
        assertThatThrownBy(() -> BusinessApplicationValidator.validateGuarantors(
            List.of(otherMissing), ls, new ArrayList<>()))
            .isInstanceOf(FieldValidationException.class)
            .satisfies(ex -> assertThat(((FieldValidationException) ex).getErrors())
                .extracting(e -> e.field())
                .containsExactly("guarantors[0].relationOther"));

        // Duplicate Aadhaar
        GuarantorInput dup = new GuarantorInput(
            "Dup", "9876543211", VALID_AADHAAR_1, null, "SPOUSE", null, null, null);
        assertThatThrownBy(() -> BusinessApplicationValidator.validateGuarantors(
            List.of(valid1, dup), ls, new ArrayList<>()))
            .isInstanceOf(RuleViolationException.class)
            .extracting(ex -> ((RuleViolationException) ex).getCode())
            .isEqualTo("DUPLICATE_GUARANTOR");

        // Blank occupation accepted
        var ok = BusinessApplicationValidator.validateGuarantors(List.of(valid2), ls, new ArrayList<>());
        assertThat(ok).hasSize(1);
        assertThat(ok.getFirst().occupation()).isNull();
    }
}
