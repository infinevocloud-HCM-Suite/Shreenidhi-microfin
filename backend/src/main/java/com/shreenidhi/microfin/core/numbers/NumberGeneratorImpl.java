package com.shreenidhi.microfin.core.numbers;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.masters.domain.Branch;
import com.shreenidhi.microfin.core.masters.domain.BranchRepository;
import com.shreenidhi.microfin.core.numbers.domain.NumberKind;
import com.shreenidhi.microfin.core.numbers.domain.NumberSequence;
import com.shreenidhi.microfin.core.numbers.domain.NumberSequenceRepository;
import java.time.Clock;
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
    private final Clock clock;

    public NumberGeneratorImpl(
        BranchRepository branchRepository,
        NumberSequenceRepository numberSequenceRepository,
        Clock clock) {
        this.branchRepository = branchRepository;
        this.numberSequenceRepository = numberSequenceRepository;
        this.clock = clock;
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

        NumberSequence sequence = numberSequenceRepository.lockFor(kind, loanType, branchId, fy)
            .orElseGet(() -> initializeAndLock(kind, loanType, branchId, fy));

        long current = sequence.getNextValue();
        sequence.setNextValue(current + 1);
        numberSequenceRepository.save(sequence);

        return branch.getCode() + "/" + fy + "/" + String.format("%05d", current);
    }

    private NumberSequence initializeAndLock(NumberKind kind, LoanType loanType, Long branchId, String fy) {
        Long actorId = CurrentUsers.find().map(CurrentUser::userId)
            .or(JobActor::get)
            .orElseThrow(() -> new IllegalStateException("no auditor: write outside a request or a job"));
        numberSequenceRepository.insertIfAbsent(
            kind.name(),
            loanType.name(),
            branchId,
            fy,
            AppTime.now(clock),
            actorId);
        return numberSequenceRepository.lockFor(kind, loanType, branchId, fy)
            .orElseThrow(() -> new IllegalStateException(
                "number sequence missing after insert: " + kind + "/" + loanType + "/" + branchId + "/" + fy));
    }
}
