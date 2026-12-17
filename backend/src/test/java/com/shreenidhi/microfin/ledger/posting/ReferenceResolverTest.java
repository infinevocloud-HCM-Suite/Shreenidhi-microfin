package com.shreenidhi.microfin.ledger.posting;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.domain.LoanReceiptRepository;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanReceipt;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ReferenceResolverTest {

    private LoanReceiptRepository receiptRepo;
    private LedgerRepositorySet repos;
    private ReferenceResolver resolver;

    @BeforeEach
    void setUp() {
        receiptRepo = mock(LoanReceiptRepository.class);
        repos = new LedgerRepositorySet(null, null, null, receiptRepo, null, null, null, null, null, null);
        resolver = new ReferenceResolver();
    }

    @Test // U11
    void resolvesFreeReusedAndTooLongReferences() {
        when(receiptRepo.findByModeAndReferenceOrSuffix(PaymentMode.CHEQUE, "123456"))
            .thenReturn(List.of());
        assertThat(resolver.resolve(repos, PaymentMode.CHEQUE, "123456")).isEqualTo("123456");

        BusinessLoanReceipt r1 = receipt(1L, "123456");
        when(receiptRepo.findByModeAndReferenceOrSuffix(PaymentMode.CHEQUE, "123456"))
            .thenReturn(List.of(r1));
        when(receiptRepo.findReversedReceiptIds(List.of(1L))).thenReturn(List.of(1L));
        assertThat(resolver.resolve(repos, PaymentMode.CHEQUE, "123456")).isEqualTo("123456/2");

        BusinessLoanReceipt r2 = receipt(2L, "123456/2");
        when(receiptRepo.findByModeAndReferenceOrSuffix(PaymentMode.CHEQUE, "123456"))
            .thenReturn(List.of(r1, r2));
        when(receiptRepo.findReversedReceiptIds(List.of(1L, 2L))).thenReturn(List.of(1L, 2L));
        assertThat(resolver.resolve(repos, PaymentMode.CHEQUE, "123456")).isEqualTo("123456/3");

        when(receiptRepo.findReversedReceiptIds(List.of(1L, 2L))).thenReturn(List.of(1L));
        assertThatThrownBy(() -> resolver.resolve(repos, PaymentMode.CHEQUE, "123456"))
            .isInstanceOf(ConflictException.class)
            .extracting(e -> ((ConflictException) e).getCode())
            .isEqualTo("REFERENCE_ALREADY_USED");

        String longRef = "R".repeat(49);
        BusinessLoanReceipt rLong = receipt(3L, longRef);
        when(receiptRepo.findByModeAndReferenceOrSuffix(PaymentMode.UPI, longRef))
            .thenReturn(List.of(rLong));
        when(receiptRepo.findReversedReceiptIds(List.of(3L))).thenReturn(List.of(3L));
        assertThatThrownBy(() -> resolver.resolve(repos, PaymentMode.UPI, longRef))
            .isInstanceOf(PostingException.class)
            .extracting(e -> ((PostingException) e).getCode())
            .isEqualTo("VALIDATION_FAILED");

        assertThat(ReferenceResolver.matchesBaseOrSuffix("123456/2", "123456")).isTrue();
    }

    private static BusinessLoanReceipt receipt(Long id, String ref) {
        BusinessLoanReceipt r = new BusinessLoanReceipt();
        r.setId(id);
        r.setReference(ref);
        return r;
    }
}
