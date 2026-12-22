package com.shreenidhi.microfin.ledger.status;

import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.ledger.penalty.PenaltyWaived;
import com.shreenidhi.microfin.ledger.posting.ReceiptPosted;
import com.shreenidhi.microfin.ledger.posting.ReceiptReversed;
import java.time.Clock;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Synchronous listeners closing or upgrading open loans when receipts or waivers post (T-11 rules 7–9). */
@Component
@RequiredArgsConstructor
public class LoanStatusListener {

    private final LoanStatusService loanStatusService;
    private final Clock clock;

    @EventListener
    public void onReceiptPosted(ReceiptPosted event) {
        if (event.settlement()) {
            return;
        }
        loanStatusService.applyAfterMoney(
            event.loanType(),
            event.loanId(),
            event.receiptDate(),
            event.recordedBy(),
            LoanStatusService.receiptCloseReason(event.receiptNumber()),
            "Arrears paid by receipt " + event.receiptNumber()
        );
    }

    @EventListener
    public void onPenaltyWaived(PenaltyWaived event) {
        loanStatusService.applyAfterMoney(
            event.loanType(),
            event.loanId(),
            AppTime.today(clock),
            event.approvedBy(),
            LoanStatusService.waiverCloseReason(),
            "Arrears cleared after penalty waiver"
        );
    }

    @EventListener
    public void onReceiptReversed(ReceiptReversed event) {
        loanStatusService.applyAfterReversal(
            event.loanType(),
            event.loanId(),
            event.approvedBy(),
            "Reopened: receipt " + event.originalReceiptNumber() + " reversed by " + event.reversalReceiptNumber(),
            "Receipt " + event.originalReceiptNumber() + " reversed"
        );
    }
}
