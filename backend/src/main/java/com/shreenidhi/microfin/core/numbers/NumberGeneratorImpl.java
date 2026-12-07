package com.shreenidhi.microfin.core.numbers;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.core.masters.domain.Branch;
import com.shreenidhi.microfin.core.masters.domain.BranchRepository;
import com.shreenidhi.microfin.core.numbers.domain.NumberKind;
import com.shreenidhi.microfin.core.numbers.domain.NumberSequence;
import com.shreenidhi.microfin.core.numbers.domain.NumberSequenceRepository;
import java.time.LocalDate;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Transactional implementation of {@link NumberGenerator} backed by {@code sn_core.number_sequence}. */
@Service
public class NumberGeneratorImpl implements NumberGenerator {

    private final BranchRepository branchRepository;
    private final NumberSequenceRepository numberSequenceRepository;

    public NumberGeneratorImpl(
        BranchRepository branchRepository,
        NumberSequenceRepository numberSequenceRepository) {
        this.branchRepository = branchRepository;
        this.numberSequenceRepository = numberSequenceRepository;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public String next(NumberKind kind, LoanType loanType, Long branchId, LocalDate on) {
        Objects.requireNonNull(kind, "kind must not be null");
        Objects.requireNonNull(loanType, "loanType must not be null");
        Objects.requireNonNull(branchId, "branchId must not be null");
        Objects.requireNonNull(on, "on must not be null");

        String fy = FinancialYears.fyCode(on);
        Branch branch = branchRepository.findById(branchId)
            .orElseThrow(() -> new NotFoundException("branch", branchId));

        // Check existence via non-locking count query first so InnoDB never acquires conflicting gap locks
        // across concurrent callers before the initial sequence row exists.
        NumberSequence sequence;
        if (numberSequenceRepository.existsByKindAndLoanTypeAndBranchIdAndFyCode(kind, loanType, branchId, fy)) {
            sequence = numberSequenceRepository.lockFor(kind, loanType, branchId, fy)
                .orElseGet(() -> createUnderBranchLock(kind, loanType, branchId, fy));
        } else {
            sequence = createUnderBranchLock(kind, loanType, branchId, fy);
        }

        long current = sequence.getNextValue();
        sequence.setNextValue(current + 1);
        numberSequenceRepository.save(sequence);

        return branch.getCode() + "/" + fy + "/" + String.format("%05d", current);
    }

    private NumberSequence createUnderBranchLock(NumberKind kind, LoanType loanType, Long branchId, String fy) {
        branchRepository.lockById(branchId)
            .orElseThrow(() -> new NotFoundException("branch", branchId));
        return numberSequenceRepository.lockFor(kind, loanType, branchId, fy)
            .orElseGet(() -> {
                NumberSequence fresh = new NumberSequence();
                fresh.setKind(kind);
                fresh.setLoanType(loanType);
                fresh.setBranchId(branchId);
                fresh.setFyCode(fy);
                fresh.setNextValue(1L);
                return fresh;
            });
    }
}
