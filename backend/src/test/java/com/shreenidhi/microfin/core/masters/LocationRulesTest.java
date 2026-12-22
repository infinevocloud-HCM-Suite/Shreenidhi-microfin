package com.shreenidhi.microfin.core.masters;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link LocationRules} (T-23 U1–U4). */
class LocationRulesTest {

    @Test // U1
    void normaliseCodeTrimsUpperCasesAndRejectsInvalidCodes() {
        assertThat(LocationRules.normaliseCode(" b014 ")).isEqualTo("B014");
        assertThat(LocationRules.normaliseCode("ts1")).isEqualTo("TS1");
        assertThat(LocationRules.normaliseCode("A123456789")).isEqualTo("A123456789");

        for (String bad : new String[] {null, "", "   ", "B-014", "B/014", "1AB", "A", "ABCDEFGHIJK"}) {
            assertThatThrownBy(() -> LocationRules.normaliseCode(bad))
                .isInstanceOf(FieldValidationException.class)
                .satisfies(ex -> assertThat(((FieldValidationException) ex).getErrors())
                    .extracting(e -> e.field())
                    .containsExactly("code"));
        }
    }

    @Test // U2
    void normaliseNameCollapsesWhitespaceAndChecksLength() {
        assertThat(LocationRules.normaliseName("  Lake   view ")).isEqualTo("Lake view");
        assertThat(LocationRules.normaliseName("Ab")).isEqualTo("Ab");
        assertThat(LocationRules.normaliseName("A".repeat(80))).hasSize(80);

        for (String bad : new String[] {null, "", "   ", "A", "A".repeat(81)}) {
            assertThatThrownBy(() -> LocationRules.normaliseName(bad))
                .isInstanceOf(FieldValidationException.class)
                .satisfies(ex -> assertThat(((FieldValidationException) ex).getErrors())
                    .extracting(e -> e.field())
                    .containsExactly("name"));
        }
    }

    @Test // U3
    void removedTypesIdentifiesOnlyDroppedLoanTypes() {
        assertThat(LocationRules.removedTypes(RoleLoanType.BOTH, RoleLoanType.BUSINESS))
            .containsExactly(LoanType.GROUP);
        assertThat(LocationRules.removedTypes(RoleLoanType.BOTH, RoleLoanType.GROUP))
            .containsExactly(LoanType.BUSINESS);
        assertThat(LocationRules.removedTypes(RoleLoanType.BUSINESS, RoleLoanType.GROUP))
            .containsExactly(LoanType.BUSINESS);
        assertThat(LocationRules.removedTypes(RoleLoanType.GROUP, RoleLoanType.BUSINESS))
            .containsExactly(LoanType.GROUP);
        assertThat(LocationRules.removedTypes(RoleLoanType.GROUP, RoleLoanType.BOTH)).isEmpty();
        assertThat(LocationRules.removedTypes(RoleLoanType.BUSINESS, RoleLoanType.BOTH)).isEmpty();
        assertThat(LocationRules.removedTypes(RoleLoanType.BOTH, RoleLoanType.BOTH)).isEmpty();
    }

    @Test // U4
    void normalisePhoneAndPrefixValidateFormatsAndNullBlankInputs() {
        assertThat(LocationRules.normalisePhone("90000 00014")).isEqualTo("9000000014");
        assertThat(LocationRules.normalisePhone("  ")).isNull();
        assertThat(LocationRules.normalisePhone(null)).isNull();
        assertThatThrownBy(() -> LocationRules.normalisePhone("5000000000"))
            .isInstanceOf(FieldValidationException.class)
            .satisfies(ex -> assertThat(((FieldValidationException) ex).getErrors())
                .extracting(e -> e.field())
                .containsExactly("phone"));
        assertThatThrownBy(() -> LocationRules.normalisePhone("90000abc14"))
            .isInstanceOf(FieldValidationException.class);

        assertThat(LocationRules.normalisePrefix(" lkv ")).isEqualTo("LKV");
        assertThat(LocationRules.normalisePrefix("")).isNull();
        assertThat(LocationRules.normalisePrefix("   ")).isNull();
        assertThat(LocationRules.normalisePrefix(null)).isNull();
        assertThatThrownBy(() -> LocationRules.normalisePrefix("LK-V"))
            .isInstanceOf(FieldValidationException.class)
            .satisfies(ex -> assertThat(((FieldValidationException) ex).getErrors())
                .extracting(e -> e.field())
                .containsExactly("receiptPrefix"));
        assertThatThrownBy(() -> LocationRules.normalisePrefix("ABCDEFGHIJK"))
            .isInstanceOf(FieldValidationException.class);

        assertThat(LocationRules.normaliseAddress("  12 Market Rd  ")).isEqualTo("12 Market Rd");
        assertThat(LocationRules.normaliseAddress("  ")).isNull();
        assertThatThrownBy(() -> LocationRules.normaliseAddress("x".repeat(256)))
            .isInstanceOf(FieldValidationException.class);
    }
}
