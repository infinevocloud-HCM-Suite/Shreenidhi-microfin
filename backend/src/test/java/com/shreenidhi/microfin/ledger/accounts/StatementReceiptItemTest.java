package com.shreenidhi.microfin.ledger.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.ledger.accounts.api.LoanStatementResponse;
import com.shreenidhi.microfin.ledger.accounts.api.LoanStatementResponse.StatementReceiptItem;
import com.shreenidhi.microfin.ledger.domain.InterestMethod;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import com.shreenidhi.microfin.ledger.domain.ReceiptStatus;
import com.shreenidhi.microfin.ledger.domain.RepaymentFrequency;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanReceipt;
import com.shreenidhi.microfin.ledger.posting.api.ReceiptResponse;
import java.lang.reflect.RecordComponent;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Unit tests (U4) for migrated {@code outstandingAfter}, {@code settlement}, and absence of {@code advanceApplied}. */
class StatementReceiptItemTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 22);

    @Test // U4
    void hidesMigratedOutstandingAfterMarksSettlementAndOmitsAdvanceApplied() {
        List<String> componentNames = Arrays.stream(StatementReceiptItem.class.getRecordComponents())
            .map(RecordComponent::getName)
            .toList();
        assertThat(componentNames).doesNotContain("advanceApplied");

        BusinessLoanAccount loan = new BusinessLoanAccount();
        loan.setId(1L);
        loan.setLoanNumber("LN-1");
        loan.setBorrowerId(9L);
        loan.setBranchId(1L);
        loan.setProductId(1L);
        loan.setPrincipal(new BigDecimal("1000.00"));
        loan.setTotalInterest(BigDecimal.ZERO);
        loan.setTotalReceivable(new BigDecimal("1000.00"));
        loan.setInstalmentAmount(new BigDecimal("1000.00"));
        loan.setInstalmentCount(1);
        loan.setTenureMonths(1);
        loan.setInterestRate(BigDecimal.TEN);
        loan.setRateBasis(RateBasis.MONTHLY);
        loan.setInterestMethod(InterestMethod.FLAT);
        loan.setRepaymentFrequency(RepaymentFrequency.MONTHLY);
        loan.setDisbursedOn(TODAY.minusDays(30));
        loan.setStartDate(TODAY);
        loan.setEndDate(TODAY.plusDays(30));
        loan.setStatus(LoanStatus.FORECLOSED);
        loan.setStatusChangedAt(LocalDateTime.of(TODAY, java.time.LocalTime.NOON));

        BusinessLoanReceipt migrated = new BusinessLoanReceipt();
        migrated.setId(10L);
        migrated.setLoanId(1L);
        migrated.setReceiptNumber("MIG-1");
        migrated.setReceiptDate(TODAY.minusDays(5));
        migrated.setRecordedAt(LocalDateTime.of(TODAY.minusDays(5), java.time.LocalTime.NOON));
        migrated.setAmount(new BigDecimal("500.00"));
        migrated.setMode(PaymentMode.CASH);
        migrated.setStatus(ReceiptStatus.POSTED);
        migrated.setCollectedBy(1L);
        migrated.setRecordedBy(1L);
        migrated.setMigratedFrom("legacy-row-1");
        migrated.setOutstandingAfter(new BigDecimal("999.00"));

        BusinessLoanReceipt settlement = new BusinessLoanReceipt();
        settlement.setId(11L);
        settlement.setLoanId(1L);
        settlement.setReceiptNumber("FCL-1");
        settlement.setReceiptDate(TODAY);
        settlement.setRecordedAt(LocalDateTime.of(TODAY, java.time.LocalTime.NOON));
        settlement.setAmount(new BigDecimal("400.00"));
        settlement.setMode(PaymentMode.BANK_TRANSFER);
        settlement.setStatus(ReceiptStatus.POSTED);
        settlement.setCollectedBy(1L);
        settlement.setRecordedBy(1L);
        settlement.setOutstandingAfter(BigDecimal.ZERO);

        var foreclosureInfo = new ReceiptResponse.ForeclosureInfo(77L, new BigDecimal("100.00"));
        LoanStatementResponse resp = LoanStatementQueryService.assembleFromDues(
            LoanType.BUSINESS, loan, null, List.of(), List.of(),
            List.of(settlement, migrated), List.of(),
            Set.of(), Map.of(11L, foreclosureInfo), List.of(),
            Map.of(), Map.of(), null, "Main", "Vyapar", null, TODAY);

        StatementReceiptItem fclItem = resp.receipts().get(0);
        assertThat(fclItem.outstandingAfter()).isEqualByComparingTo("0.00");
        assertThat(fclItem.settlement()).isEqualTo(foreclosureInfo);

        StatementReceiptItem migItem = resp.receipts().get(1);
        assertThat(migItem.outstandingAfter()).isNull();
        assertThat(migItem.settlement()).isNull();
    }
}
