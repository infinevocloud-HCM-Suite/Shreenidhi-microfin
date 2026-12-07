package com.shreenidhi.microfin.core.numbers.domain;

import com.shreenidhi.microfin.common.LoanType;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link NumberSequence}. */
public interface NumberSequenceRepository extends JpaRepository<NumberSequence, Long> {

    boolean existsByKindAndLoanTypeAndBranchIdAndFyCode(
        NumberKind kind, LoanType loanType, Long branchId, String fyCode);

    Optional<NumberSequence> findByKindAndLoanTypeAndBranchIdAndFyCode(
        NumberKind kind, LoanType loanType, Long branchId, String fyCode);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select n from NumberSequence n "
        + "where n.kind = :kind and n.loanType = :loanType and n.branchId = :branchId and n.fyCode = :fyCode")
    Optional<NumberSequence> lockFor(
        @Param("kind") NumberKind kind,
        @Param("loanType") LoanType loanType,
        @Param("branchId") Long branchId,
        @Param("fyCode") String fyCode);
}
