package com.shreenidhi.microfin.core.numbers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.core.masters.domain.Branch;
import com.shreenidhi.microfin.core.masters.domain.BranchRepository;
import com.shreenidhi.microfin.core.numbers.domain.NumberKind;
import com.shreenidhi.microfin.core.numbers.domain.NumberSequence;
import com.shreenidhi.microfin.core.numbers.domain.NumberSequenceRepository;
import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class NumberGeneratorImplTest {

    private final BranchRepository branchRepository = mock(BranchRepository.class);
    private final NumberSequenceRepository numberSequenceRepository = mock(NumberSequenceRepository.class);
    private final NumberGeneratorImpl generator =
        new NumberGeneratorImpl(branchRepository, numberSequenceRepository);

    @Test
    void formatsFiveDigitPaddedAndSixDigitOverflowNumbers() {
        Branch branch = new Branch();
        branch.setId(10L);
        branch.setCode("B001");
        when(branchRepository.findById(10L)).thenReturn(Optional.of(branch));

        when(numberSequenceRepository.existsByKindAndLoanTypeAndBranchIdAndFyCode(
            NumberKind.LOAN, LoanType.BUSINESS, 10L, "25-26")).thenReturn(true);
        NumberSequence seq42 = new NumberSequence();
        seq42.setNextValue(42L);
        when(numberSequenceRepository.lockFor(NumberKind.LOAN, LoanType.BUSINESS, 10L, "25-26"))
            .thenReturn(Optional.of(seq42));

        String formatted42 = generator.next(NumberKind.LOAN, LoanType.BUSINESS, 10L, LocalDate.of(2026, 1, 15));
        assertThat(formatted42).isEqualTo("B001/25-26/00042");
        assertThat(seq42.getNextValue()).isEqualTo(43L);

        when(numberSequenceRepository.existsByKindAndLoanTypeAndBranchIdAndFyCode(
            NumberKind.RECEIPT, LoanType.GROUP, 10L, "25-26")).thenReturn(true);
        NumberSequence seq100000 = new NumberSequence();
        seq100000.setNextValue(100000L);
        when(numberSequenceRepository.lockFor(NumberKind.RECEIPT, LoanType.GROUP, 10L, "25-26"))
            .thenReturn(Optional.of(seq100000));

        String formattedOverflow =
            generator.next(NumberKind.RECEIPT, LoanType.GROUP, 10L, LocalDate.of(2026, 1, 15));
        assertThat(formattedOverflow).isEqualTo("B001/25-26/100000");
        assertThat(seq100000.getNextValue()).isEqualTo(100001L);
    }

    @Test
    void initializesSequenceRowWhenMissing() {
        Branch branch = new Branch();
        branch.setId(10L);
        branch.setCode("B001");
        when(branchRepository.findById(10L)).thenReturn(Optional.of(branch));
        when(branchRepository.lockById(10L)).thenReturn(Optional.of(branch));
        when(numberSequenceRepository.existsByKindAndLoanTypeAndBranchIdAndFyCode(
            NumberKind.APPLICATION, LoanType.BUSINESS, 10L, "25-26")).thenReturn(false);
        when(numberSequenceRepository.lockFor(NumberKind.APPLICATION, LoanType.BUSINESS, 10L, "25-26"))
            .thenReturn(Optional.empty());
        when(numberSequenceRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        String first = generator.next(NumberKind.APPLICATION, LoanType.BUSINESS, 10L, LocalDate.of(2026, 1, 15));
        assertThat(first).isEqualTo("B001/25-26/00001");

        ArgumentCaptor<NumberSequence> captor = ArgumentCaptor.forClass(NumberSequence.class);
        verify(numberSequenceRepository).save(captor.capture());
        assertThat(captor.getValue().getNextValue()).isEqualTo(2L);
    }

    @Test
    void throwsNotFoundForUnknownBranch() {
        when(branchRepository.findById(999L)).thenReturn(Optional.empty());

        assertThatThrownBy(() ->
            generator.next(NumberKind.LOAN, LoanType.BUSINESS, 999L, LocalDate.of(2026, 1, 15)))
            .isInstanceOf(NotFoundException.class);
    }
}
