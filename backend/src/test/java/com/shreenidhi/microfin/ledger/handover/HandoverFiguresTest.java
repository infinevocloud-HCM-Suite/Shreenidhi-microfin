package com.shreenidhi.microfin.ledger.handover;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.ledger.domain.HandoverStatus;
import com.shreenidhi.microfin.ledger.handover.HandoverFigures.Evaluation;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** Unit tests U2 for {@link HandoverFigures}. */
class HandoverFiguresTest {

    @Test // U2
    void computesStatusShortfallAndRejectsInvalidFigures() {
        BigDecimal opening = new BigDecimal("500.00");
        BigDecimal collected = new BigDecimal("2000.00");
        BigDecimal expected = new BigDecimal("2500.00");

        Evaluation exact = HandoverFigures.evaluate(opening, collected, expected, new BigDecimal("2500.00"), null);
        assertThat(exact.expected()).isEqualByComparingTo("2500.00");
        assertThat(exact.status()).isEqualTo(HandoverStatus.CONFIRMED);
        assertThat(exact.shortfall()).isEqualByComparingTo("0.00");

        Evaluation shortEval = HandoverFigures.evaluate(
            opening, collected, expected, new BigDecimal("2499.99"), "Left 1 paise short");
        assertThat(shortEval.status()).isEqualTo(HandoverStatus.SHORT);
        assertThat(shortEval.shortfall()).isEqualByComparingTo("0.01");

        assertThatThrownBy(() -> HandoverFigures.evaluate(
            opening, collected, expected, new BigDecimal("2499.99"), "   "))
            .isInstanceOf(CashHandoverException.class)
            .hasFieldOrPropertyWithValue("code", CashHandoverException.SHORTFALL_REMARKS_REQUIRED);

        assertThatThrownBy(() -> HandoverFigures.evaluate(
            opening, collected, expected, new BigDecimal("2500.01"), null))
            .isInstanceOf(ConflictException.class)
            .hasFieldOrPropertyWithValue("code", CashHandoverException.HANDOVER_EXCEEDS_EXPECTED);

        assertThatThrownBy(() -> HandoverFigures.evaluate(
            opening, collected, new BigDecimal("2400.00"), new BigDecimal("2400.00"), null))
            .isInstanceOf(ConflictException.class)
            .satisfies(ex -> assertThat(((ConflictException) ex).getProperties())
                .containsEntry("currentExpected", new BigDecimal("2500.00")))
            .hasFieldOrPropertyWithValue("code", CashHandoverException.HANDOVER_EXPECTED_CHANGED);

        assertThatThrownBy(() -> HandoverFigures.evaluate(
            BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, null))
            .isInstanceOf(ConflictException.class)
            .hasFieldOrPropertyWithValue("code", CashHandoverException.NOTHING_TO_HAND_OVER);

        assertThatThrownBy(() -> HandoverFigures.evaluate(
            new BigDecimal("-100.00"), BigDecimal.ZERO, new BigDecimal("-100.00"), BigDecimal.ZERO, null))
            .isInstanceOf(ConflictException.class)
            .hasFieldOrPropertyWithValue("code", CashHandoverException.NOTHING_TO_HAND_OVER);
    }
}
