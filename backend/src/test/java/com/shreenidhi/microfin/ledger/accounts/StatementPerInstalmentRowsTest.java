package com.shreenidhi.microfin.ledger.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.ledger.accounts.api.LoanStatementResponse;
import com.shreenidhi.microfin.ledger.accounts.api.LoanStatementResponse.ChargeRow;
import com.shreenidhi.microfin.ledger.accounts.api.LoanStatementResponse.ScheduleAllocation;
import com.shreenidhi.microfin.ledger.domain.AllocationKind;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.InstallmentStatus;
import com.shreenidhi.microfin.ledger.domain.InterestMethod;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.RateBasis;
import com.shreenidhi.microfin.ledger.domain.ReceiptStatus;
import com.shreenidhi.microfin.ledger.domain.RepaymentFrequency;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccount;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAllocation;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanCharge;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanInstallment;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanReceipt;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Unit tests (U3) for per-instalment allocations, linked vs loan-level charges, and mirror reversals. */
class StatementPerInstalmentRowsTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 22);

    @Test // U3
    void placesAllocationsUnderInstalmentOrChargeOnlyAndOrdersSubRows() {
        BusinessLoanAccount loan = new BusinessLoanAccount();
        loan.setId(1L);
        loan.setLoanNumber("LN-1");
        loan.setBorrowerId(9L);
        loan.setBranchId(1L);
        loan.setProductId(1L);
        loan.setPrincipal(new BigDecimal("2000.00"));
        loan.setTotalInterest(BigDecimal.ZERO);
        loan.setTotalReceivable(new BigDecimal("2000.00"));
        loan.setInstalmentAmount(new BigDecimal("1000.00"));
        loan.setInstalmentCount(2);
        loan.setTenureMonths(2);
        loan.setInterestRate(BigDecimal.TEN);
        loan.setRateBasis(RateBasis.MONTHLY);
        loan.setInterestMethod(InterestMethod.FLAT);
        loan.setRepaymentFrequency(RepaymentFrequency.MONTHLY);
        loan.setDisbursedOn(TODAY.minusDays(40));
        loan.setStartDate(TODAY.minusDays(30));
        loan.setEndDate(TODAY.plusDays(30));
        loan.setStatus(LoanStatus.ACTIVE);
        loan.setStatusChangedAt(LocalDateTime.of(TODAY, java.time.LocalTime.NOON));

        BusinessLoanInstallment inst1 = inst(10L, 1, TODAY.minusDays(15));
        BusinessLoanInstallment inst2 = inst(20L, 2, TODAY.plusDays(15));

        BusinessLoanCharge instCharge = charge(100L, ChargeType.PENALTY, 10L, "50.00", TODAY.minusDays(14));
        BusinessLoanCharge loanCharge = charge(101L, ChargeType.BOUNCE, null, "250.00", TODAY.minusDays(12));

        BusinessLoanReceipt r1 = receipt(301L, "RCP-1", "500.00", TODAY.minusDays(10), null);
        // r2 shares exact receiptDate with r1 to exercise receiptId ASC tie-breaker (301 < 302)
        BusinessLoanReceipt r2 = receipt(302L, "RCP-2", "300.00", TODAY.minusDays(10), null);
        BusinessLoanReceipt rev2 = receipt(303L, "REV-2", "-300.00", TODAY.minusDays(8), 302L);

        // Provide allocations out of chronological order to test sorting by receiptDate ASC, receiptId ASC
        BusinessLoanAllocation aRev2 = alloc(303L, 10L, null, AllocationKind.PRINCIPAL, "-50.00");
        BusinessLoanAllocation aR2Inst = alloc(302L, 10L, null, AllocationKind.PRINCIPAL, "50.00");
        BusinessLoanAllocation aR2Ch = alloc(302L, null, 101L, AllocationKind.PENALTY, "250.00");
        BusinessLoanAllocation aR1Inst = alloc(301L, 10L, null, AllocationKind.PRINCIPAL, "500.00");

        LoanStatementResponse resp = LoanStatementQueryService.assembleFromDues(
            LoanType.BUSINESS, loan, null, List.of(inst1, inst2), List.of(instCharge, loanCharge),
            List.of(rev2, r2, r1), List.of(aRev2, aR2Inst, aR2Ch, aR1Inst),
            Set.of(302L), Map.of(), List.of(), Map.of(), Map.of(), null, "Main", "Vyapar", null, TODAY);

        assertThat(resp.schedule()).extracting(LoanStatementResponse.ScheduleRow::seqNo).containsExactly(1, 2);

        var row1 = resp.schedule().get(0);
        // Only installment allocations on row1 (r2's charge alloc is ONLY under charge 101)
        assertThat(row1.allocations()).extracting(ScheduleAllocation::receiptNumber)
            .containsExactly("RCP-1", "RCP-2", "REV-2");
        assertThat(row1.allocations().get(1).receiptReversed()).isTrue();
        assertThat(row1.allocations().get(2).amount()).isEqualByComparingTo("-50.00");
        assertThat(row1.charges()).extracting(ChargeRow::chargeId).containsExactly(100L);

        var row2 = resp.schedule().get(1);
        assertThat(row2.allocations()).isEmpty();
        assertThat(row2.charges()).isEmpty();

        // Loan-level charge is absent from every instalment's linked charges and present in charges[] with installmentId == null
        assertThat(resp.charges()).extracting(ChargeRow::chargeId).containsExactly(100L, 101L);
        assertThat(resp.charges().get(1).installmentId()).isNull();
        assertThat(resp.charges().get(1).allocations()).extracting(ScheduleAllocation::receiptNumber)
            .containsExactly("RCP-2");
    }

    private static BusinessLoanInstallment inst(Long id, int seq, LocalDate due) {
        BusinessLoanInstallment i = new BusinessLoanInstallment();
        i.setId(id);
        i.setLoanId(1L);
        i.setSeqNo(seq);
        i.setDueDate(due);
        i.setPrincipalDue(new BigDecimal("1000.00"));
        i.setInterestDue(BigDecimal.ZERO);
        i.setAmountDue(new BigDecimal("1000.00"));
        i.setPaidAmount(BigDecimal.ZERO);
        i.setStatus(InstallmentStatus.PENDING);
        return i;
    }

    private static BusinessLoanCharge charge(Long id, ChargeType type, Long instId, String amt, LocalDate on) {
        BusinessLoanCharge c = new BusinessLoanCharge();
        c.setId(id);
        c.setLoanId(1L);
        c.setChargeType(type);
        c.setInstallmentId(instId);
        c.setAmount(new BigDecimal(amt));
        c.setChargedOn(on);
        return c;
    }

    private static BusinessLoanReceipt receipt(Long id, String num, String amt, LocalDate on, Long revId) {
        BusinessLoanReceipt r = new BusinessLoanReceipt();
        r.setId(id);
        r.setLoanId(1L);
        r.setReceiptNumber(num);
        r.setReceiptDate(on);
        r.setRecordedAt(LocalDateTime.of(on, java.time.LocalTime.NOON));
        r.setAmount(new BigDecimal(amt));
        r.setMode(PaymentMode.CASH);
        r.setStatus(ReceiptStatus.POSTED);
        r.setCollectedBy(1L);
        r.setRecordedBy(1L);
        r.setReversesReceiptId(revId);
        r.setOutstandingAfter(BigDecimal.ZERO);
        r.setInstalmentDueAfter(BigDecimal.ZERO);
        r.setChargesDueAfter(BigDecimal.ZERO);
        return r;
    }

    private static BusinessLoanAllocation alloc(Long rId, Long instId, Long chId, AllocationKind kind, String amt) {
        BusinessLoanAllocation a = new BusinessLoanAllocation();
        a.setReceiptId(rId);
        a.setInstallmentId(instId);
        a.setChargeId(chId);
        a.setKind(kind);
        a.setAmount(new BigDecimal(amt));
        return a;
    }
}
