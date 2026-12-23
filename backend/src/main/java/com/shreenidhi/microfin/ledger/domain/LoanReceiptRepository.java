package com.shreenidhi.microfin.ledger.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.NoRepositoryBean;
import org.springframework.data.repository.query.Param;

/** Shared repository contract for {@code loan_receipt} across both loan schemas. */
@NoRepositoryBean
public interface LoanReceiptRepository<T extends LoanReceiptBase>
    extends JpaRepository<T, Long>, JpaSpecificationExecutor<T> {

    Optional<T> findByRequestId(String requestId);

    Optional<T> findByLoanIdAndRequestId(Long loanId, String requestId);

    Optional<T> findByReceiptNumber(String receiptNumber);

    List<T> findByLoanIdOrderByReceiptDateAscIdAsc(Long loanId);

    List<T> findByLoanIdOrderByReceiptDateDescIdDesc(Long loanId);

    Page<T> findByLoanId(Long loanId, Pageable pageable);

    @Query("select r.loanId as loanId, coalesce(sum(r.amount), 0) as total from #{#entityName} r"
        + " where r.loanId in :loanIds"
        + " and r.status = com.shreenidhi.microfin.ledger.domain.ReceiptStatus.POSTED"
        + " group by r.loanId")
    List<LoanReceiptTotal> sumPostedAmountByLoanIdIn(@Param("loanIds") Collection<Long> loanIds);

    /** Projected total posted receipt amount per loan. */
    interface LoanReceiptTotal {
        Long getLoanId();

        BigDecimal getTotal();
    }

    boolean existsByReversesReceiptId(Long reversesReceiptId);

    Optional<T> findByReversesReceiptId(Long reversesReceiptId);

    @Query("select r.reversesReceiptId from #{#entityName} r where r.reversesReceiptId in :receiptIds")
    List<Long> findReversedReceiptIds(@Param("receiptIds") Collection<Long> receiptIds);

    @Query("select r from #{#entityName} r where r.mode = :mode"
        + " and (r.reference = :ref or r.reference like :refPrefixPattern escape '!')")
    List<T> findByModeAndReferenceOrSuffix(
        @Param("mode") PaymentMode mode,
        @Param("ref") String ref,
        @Param("refPrefixPattern") String refPrefixPattern);

    @Query("select max(r.receiptDate) from #{#entityName} r where r.loanId = :loanId"
        + " and r.status = com.shreenidhi.microfin.ledger.domain.ReceiptStatus.POSTED"
        + " and r.reversesReceiptId is null"
        + " and not exists (select 1 from #{#entityName} rev where rev.reversesReceiptId = r.id)")
    Optional<LocalDate> findLatestPostedReceiptDate(@Param("loanId") Long loanId);

    List<T> findByCollectedByAndReceiptDateAndModeOrderByRecordedAtAscIdAsc(
        Long collectedBy,
        LocalDate receiptDate,
        PaymentMode mode);

    Optional<T> findTopByCollectedByAndReceiptDateLessThanEqualOrderByReceiptDateDescIdDesc(
        Long collectedBy,
        LocalDate asOf);

    List<T> findByLoanIdInAndStatusAndReceiptDate(
        Collection<Long> loanIds,
        ReceiptStatus status,
        LocalDate receiptDate);

    List<T> findAllByIdIn(Collection<Long> ids);
}
