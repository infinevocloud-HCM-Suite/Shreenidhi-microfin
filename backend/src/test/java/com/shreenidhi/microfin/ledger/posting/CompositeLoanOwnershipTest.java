package com.shreenidhi.microfin.ledger.posting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.ledger.posting.LoanOwnership.LoanHolder;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Unit tests (U6) for {@link CompositeLoanOwnership#holdersOf}. */
class CompositeLoanOwnershipTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 22);

    @Test // U6
    void delegatesByTypeAndFailsClosedForGroupNullsAndEmptyIds() {
        LoanTypeOwnership businessProvider = mock(LoanTypeOwnership.class);
        when(businessProvider.loanType()).thenReturn(LoanType.BUSINESS);
        when(businessProvider.holds(10L, 5L, TODAY)).thenReturn(true);
        when(businessProvider.heldLoanIds(5L, TODAY)).thenReturn(Set.of(10L));
        when(businessProvider.holdersOf(List.of(10L), TODAY))
            .thenReturn(Map.of(10L, new LoanHolder(5L, "Agent A")));

        CompositeLoanOwnership ownership = new CompositeLoanOwnership(List.of(businessProvider));

        assertThat(ownership.holdersOf(LoanType.BUSINESS, List.of(10L), TODAY))
            .containsEntry(10L, new LoanHolder(5L, "Agent A"));

        assertThat(ownership.holdersOf(LoanType.GROUP, List.of(10L), TODAY)).isEmpty();
        assertThat(ownership.holdersOf(null, List.of(10L), TODAY)).isEmpty();
        assertThat(ownership.holdersOf(LoanType.BUSINESS, null, TODAY)).isEmpty();
        assertThat(ownership.holdersOf(LoanType.BUSINESS, List.of(), TODAY)).isEmpty();
        assertThat(ownership.holdersOf(LoanType.BUSINESS, List.of(10L), null)).isEmpty();
    }
}

