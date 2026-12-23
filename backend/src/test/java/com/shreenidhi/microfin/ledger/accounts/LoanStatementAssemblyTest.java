package com.shreenidhi.microfin.ledger.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.ledger.accounts.api.LoanStatementResponse;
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
import com.shreenidhi.microfin.ledger.posting.BorrowerNamePort.BorrowerSummary;
import com.shreenidhi.microfin.ledger.posting.ChargeBalance;
import com.shreenidhi.microfin.ledger.posting.DuesCalculator;
import com.shreenidhi.microfin.ledger.posting.LoanOwnership.LoanHolder;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Unit tests (U2) covering Rule 5 and Rule 7 metrics, charge derivation, and terminal status rules. */
class LoanStatementAssemblyTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 22);

    @Test // U2
    void assemblesActiveLoanWithBounceWaiverReversalAndDueSplits() {
        BusinessLoanAccount loan = loanAccount(1L, LoanStatus.ACTIVE);
        BusinessLoanInstallment i1 = inst(11L, 1, TODAY.minusDays(20), "1000.00", "1000.00", InstallmentStatus.PAID);
        BusinessLoanInstallment i2 = inst(12L, 2, TODAY.minusDays(10), "1000.00", "400.00", InstallmentStatus.PARTLY_PAID);
        BusinessLoanInstallment i3 = inst(13L, 3, TODAY.minusDays(2), "1000.00", "0.00", InstallmentStatus.OVERDUE);
        BusinessLoanInstallment i4 = inst(14L, 4, TODAY, "1000.00", "0.00", InstallmentStatus.PENDING);
        BusinessLoanInstallment i5 = inst(15L, 5, TODAY.plusDays(15), "1000.00", "0.00", InstallmentStatus.PENDING);

        BusinessLoanCharge pen1 = charge(101L, ChargeType.PENALTY, null, "100.00", TODAY.minusDays(9), null);
        BusinessLoanCharge waivedPen = charge(102L, ChargeType.PENALTY, null, "50.00", TODAY.minusDays(8), null);
        BusinessLoanCharge waiver = charge(103L, ChargeType.WAIVER, null, "-50.00", TODAY.minusDays(7), 102L);
        BusinessLoanCharge bounce = charge(104L, ChargeType.BOUNCE, null, "250.00", TODAY.minusDays(6), null);

        BusinessLoanReceipt r1 = receipt(201L, "RCP-1", "1650.00", TODAY.minusDays(5), ReceiptStatus.POSTED, null);
        BusinessLoanReceipt r2 = receipt(202L, "RCP-2", "100.00", TODAY.minusDays(4), ReceiptStatus.POSTED, null);
        BusinessLoanReceipt rev2 = receipt(203L, "REV-2", "-100.00", TODAY.minusDays(3), ReceiptStatus.POSTED, 202L);

        // r1 pays 1000 on i1, 400 on i2, 250 on bounce (AllocationKind.PENALTY per DuesCalculator);
        // r2 pays 100 on i3, rev2 reverses -100 on i3 -> net 0 on i3!
        List<BusinessLoanAllocation> allocs = List.of(
            alloc(201L, 11L, null, AllocationKind.PRINCIPAL, "1000.00"),
            alloc(201L, 12L, null, AllocationKind.PRINCIPAL, "400.00"),
            alloc(201L, null, 104L, AllocationKind.PENALTY, "250.00"),
            alloc(202L, 13L, null, AllocationKind.PRINCIPAL, "100.00"),
            alloc(203L, 13L, null, AllocationKind.PRINCIPAL, "-100.00")
        );

        var openCharges = List.of(new ChargeBalance(
            101L, ChargeType.PENALTY, pen1.getChargedOn(),
            new BigDecimal("100.00"), Money.scale(BigDecimal.ZERO), new BigDecimal("100.00")));
        var dues = DuesCalculator.compute(List.of(i2, i3, i4, i5), openCharges, TODAY);

        LoanStatementResponse resp = LoanStatementQueryService.assembleFromDues(
            LoanType.BUSINESS, loan, dues, List.of(i1, i2, i3, i4, i5),
            List.of(pen1, waivedPen, waiver, bounce), List.of(rev2, r2, r1), allocs,
            Set.of(202L), Map.of(), List.of(), Map.of(1L, "Staff"), Map.of("CASH", "Cash"),
            new BorrowerSummary(9L, "CUST-9", "Ramesh", "9999999999"), "Main", "Vyapar",
            new LoanHolder(5L, "Agent 5"), TODAY);

        var s = resp.summary();
        assertThat(s.instalmentPaid()).isEqualByComparingTo("1400.00");
        assertThat(s.totalCollected()).isEqualByComparingTo("1650.00"); // 1650 + 100 - 100
        assertThat(s.overdueAmount()).isEqualByComparingTo("1600.00"); // 600 + 1000
        assertThat(s.notYetDueAmount()).isEqualByComparingTo("2000.00"); // i4 + i5
        assertThat(s.dueTodayAmount()).isEqualByComparingTo("1000.00"); // i4
        assertThat(s.overdueAmount().add(s.notYetDueAmount())).isEqualByComparingTo(s.instalmentOutstanding());
        assertThat(s.bounceCharged()).isEqualByComparingTo("250.00");
        assertThat(s.bouncePaid()).isEqualByComparingTo("250.00"); // chargeType=BOUNCE, NOT penaltyPaid
        assertThat(s.penaltyPaid()).isEqualByComparingTo("0.00");
        assertThat(s.penaltyCharged()).isEqualByComparingTo("150.00");
        assertThat(s.penaltyWaived()).isEqualByComparingTo("50.00");
        assertThat(s.penaltyOutstanding()).isEqualByComparingTo("100.00");
        assertThat(s.totalOutstanding()).isEqualByComparingTo("3700.00");

        assertThat(resp.schedule()).extracting(LoanStatementResponse.ScheduleRow::derivedStatus)
            .containsExactly("PAID", "PARTLY_PAID", "OVERDUE", "DUE", "PENDING");
        assertThat(resp.charges()).extracting(LoanStatementResponse.ChargeRow::derivedStatus)
            .containsExactly("UNPAID", "WAIVED", "CREDIT", "PAID");
    }

    @Test // U2
    void terminalWrittenOffAndForeclosedForceOutstandingAndDpdToZero() {
        BusinessLoanAccount writtenOff = loanAccount(2L, LoanStatus.WRITTEN_OFF);
        BusinessLoanInstallment unpaid = inst(21L, 1, TODAY.minusDays(120), "1000.00", "200.00", InstallmentStatus.OVERDUE);
        BusinessLoanCharge openPen = charge(201L, ChargeType.PENALTY, null, "100.00", TODAY.minusDays(10), null);
        BusinessLoanCharge wo = charge(202L, ChargeType.WRITE_OFF, null, "-900.00", TODAY.minusDays(1), null);

        LoanStatementResponse woResp = LoanStatementQueryService.assembleFromDues(
            LoanType.BUSINESS, writtenOff, null, List.of(unpaid), List.of(openPen, wo),
            List.of(), List.of(), Set.of(), Map.of(), List.of(),
            Map.of(), Map.of(), null, "Main", "Vyapar", null, TODAY);

        assertThat(woResp.summary().totalOutstanding()).isEqualByComparingTo("0.00");
        assertThat(woResp.summary().overdueAmount()).isEqualByComparingTo("0.00");
        assertThat(woResp.summary().dpd()).isZero();
        assertThat(woResp.summary().totalWrittenOff()).isEqualByComparingTo("900.00");
        assertThat(woResp.schedule().getFirst().derivedStatus()).isEqualTo("WRITTEN_OFF");
        assertThat(woResp.charges().get(0).derivedStatus()).isEqualTo("WRITTEN_OFF");
        assertThat(woResp.charges().get(1).derivedStatus()).isEqualTo("CREDIT");

        BusinessLoanAccount foreclosed = loanAccount(3L, LoanStatus.FORECLOSED);
        BusinessLoanCharge rebate = charge(301L, ChargeType.REBATE, null, "-350.00", TODAY, null);
        LoanStatementResponse fclResp = LoanStatementQueryService.assembleFromDues(
            LoanType.BUSINESS, foreclosed, null, List.of(unpaid), List.of(rebate),
            List.of(), List.of(), Set.of(), Map.of(), List.of(),
            Map.of(), Map.of(), null, "Main", "Vyapar", null, TODAY);

        assertThat(fclResp.summary().totalOutstanding()).isEqualByComparingTo("0.00");
        assertThat(fclResp.summary().dpd()).isZero();
        assertThat(fclResp.summary().totalRebated()).isEqualByComparingTo("350.00");
        assertThat(fclResp.schedule().getFirst().derivedStatus()).isEqualTo("REBATED");
    }

    private static BusinessLoanAccount loanAccount(Long id, LoanStatus status) {
        BusinessLoanAccount l = new BusinessLoanAccount();
        l.setId(id);
        l.setLoanNumber("LN-" + id);
        l.setBorrowerId(9L);
        l.setBranchId(1L);
        l.setProductId(1L);
        l.setPrincipal(new BigDecimal("5000.00"));
        l.setTotalInterest(new BigDecimal("500.00"));
        l.setTotalReceivable(new BigDecimal("5000.00"));
        l.setInstalmentAmount(new BigDecimal("1000.00"));
        l.setInstalmentCount(5);
        l.setTenureMonths(5);
        l.setInterestRate(new BigDecimal("18.0000"));
        l.setRateBasis(RateBasis.MONTHLY);
        l.setInterestMethod(InterestMethod.FLAT);
        l.setRepaymentFrequency(RepaymentFrequency.MONTHLY);
        l.setDisbursedOn(TODAY.minusDays(60));
        l.setStartDate(TODAY.minusDays(30));
        l.setEndDate(TODAY.plusDays(60));
        l.setStatus(status);
        l.setStatusChangedAt(LocalDateTime.of(TODAY, java.time.LocalTime.NOON));
        return l;
    }

    private static BusinessLoanInstallment inst(
        Long id, int seqNo, LocalDate dueDate, String due, String paid, InstallmentStatus status
    ) {
        BusinessLoanInstallment i = new BusinessLoanInstallment();
        i.setId(id);
        i.setLoanId(1L);
        i.setSeqNo(seqNo);
        i.setDueDate(dueDate);
        i.setPrincipalDue(new BigDecimal(due));
        i.setInterestDue(BigDecimal.ZERO);
        i.setAmountDue(new BigDecimal(due));
        i.setPaidAmount(new BigDecimal(paid));
        i.setStatus(status);
        return i;
    }

    private static BusinessLoanCharge charge(
        Long id, ChargeType type, Long installmentId, String amount, LocalDate on, Long reversesId
    ) {
        BusinessLoanCharge c = new BusinessLoanCharge();
        c.setId(id);
        c.setLoanId(1L);
        c.setChargeType(type);
        c.setInstallmentId(installmentId);
        c.setAmount(new BigDecimal(amount));
        c.setChargedOn(on);
        c.setReversesChargeId(reversesId);
        return c;
    }

    private static BusinessLoanReceipt receipt(
        Long id, String num, String amount, LocalDate on, ReceiptStatus status, Long reversesId
    ) {
        BusinessLoanReceipt r = new BusinessLoanReceipt();
        r.setId(id);
        r.setLoanId(1L);
        r.setReceiptNumber(num);
        r.setReceiptDate(on);
        r.setRecordedAt(LocalDateTime.of(on, java.time.LocalTime.NOON));
        r.setAmount(new BigDecimal(amount));
        r.setMode(PaymentMode.CASH);
        r.setStatus(status);
        r.setCollectedBy(1L);
        r.setRecordedBy(1L);
        r.setReversesReceiptId(reversesId);
        r.setOutstandingAfter(BigDecimal.ZERO);
        r.setInstalmentDueAfter(BigDecimal.ZERO);
        r.setChargesDueAfter(BigDecimal.ZERO);
        return r;
    }

    private static BusinessLoanAllocation alloc(
        Long receiptId, Long installmentId, Long chargeId, AllocationKind kind, String amount
    ) {
        BusinessLoanAllocation a = new BusinessLoanAllocation();
        a.setReceiptId(receiptId);
        a.setInstallmentId(installmentId);
        a.setChargeId(chargeId);
        a.setKind(kind);
        a.setAmount(new BigDecimal(amount));
        return a;
    }
}
