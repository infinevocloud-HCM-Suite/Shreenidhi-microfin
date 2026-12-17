package com.shreenidhi.microfin.ledger.domain;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.NoRepositoryBean;
import org.springframework.data.repository.query.Param;

/** Shared repository contract for {@code loan_receipt} across both loan schemas. */
@NoRepositoryBean
public interface LoanReceiptRepository<T extends LoanReceiptBase> extends JpaRepository<T, Long> {

    Optional<T> findByRequestId(String requestId);

    Optional<T> findByLoanIdAndRequestId(Long loanId, String requestId);

    Optional<T> findByReceiptNumber(String receiptNumber);

    List<T> findByLoanIdOrderByReceiptDateAscIdAsc(Long loanId);

    Page<T> findByLoanId(Long loanId, Pageable pageable);

    boolean existsByReversesReceiptId(Long reversesReceiptId);

    @Query("select r.reversesReceiptId from #{#entityName} r where r.reversesReceiptId in :receiptIds")
    List<Long> findReversedReceiptIds(@Param("receiptIds") Collection<Long> receiptIds);

    @Query("select max(r.receiptDate) from #{#entityName} r where r.loanId = :loanId and r.status = com.shreenidhi.microfin.ledger.domain.ReceiptStatus.POSTED")
    Optional<LocalDate> findLatestPostedReceiptDate(@Param("loanId") Long loanId);

    List<T> findByCollectedByAndReceiptDateAndModeOrderByRecordedAtAscIdAsc(
        Long collectedBy,
        LocalDate receiptDate,
        PaymentMode mode);

    Optional<T> findTopByCollectedByAndReceiptDateLessThanEqualOrderByReceiptDateDescIdDesc(
        Long collectedBy,
        LocalDate asOf);
}
