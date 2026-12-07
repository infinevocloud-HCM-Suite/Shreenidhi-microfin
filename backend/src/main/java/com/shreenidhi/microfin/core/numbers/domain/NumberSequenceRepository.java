package com.shreenidhi.microfin.core.numbers.domain;

import com.shreenidhi.microfin.common.LoanType;
import jakarta.persistence.LockModeType;
import java.time.LocalDateTime;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Repository for {@link NumberSequence}. */
public interface NumberSequenceRepository extends JpaRepository<NumberSequence, Long> {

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

    @Modifying
    @Query(
        value = "INSERT IGNORE INTO sn_core.number_sequence "
            + "(kind, loan_type, branch_id, fy_code, next_value, created_at, created_by) "
            + "VALUES (:kind, :loanType, :branchId, :fyCode, 1, :createdAt, :createdBy)",
        nativeQuery = true)
    void insertIfAbsent(
        @Param("kind") String kind,
        @Param("loanType") String loanType,
        @Param("branchId") Long branchId,
        @Param("fyCode") String fyCode,
        @Param("createdAt") LocalDateTime createdAt,
        @Param("createdBy") Long createdBy);
}
