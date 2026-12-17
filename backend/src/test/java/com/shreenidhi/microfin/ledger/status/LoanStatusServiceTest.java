package com.shreenidhi.microfin.ledger.status;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import org.junit.jupiter.api.Test;

class LoanStatusServiceTest {

    @Test // U8
    void reasonStringsMatchSpecAndNeverExceed500Chars() {
        String jobOverdue = LoanStatusService.jobReason(LoanStatus.OVERDUE, 12, new StatusTerms(1, 90));
        assertThat(jobOverdue).isEqualTo("DPD 12 (overdue after 1, NPA after 90)");
        assertThat(jobOverdue.length()).isLessThanOrEqualTo(500);

        String jobClosed = LoanStatusService.jobReason(LoanStatus.CLOSED, 0, new StatusTerms(1, 90));
        assertThat(jobClosed).isEqualTo("Fully paid (status job)");

        String receiptClose = LoanStatusService.receiptCloseReason("RCP-2026-000123");
        assertThat(receiptClose).isEqualTo("Fully paid by receipt RCP-2026-000123");

        String waiverClose = LoanStatusService.waiverCloseReason();
        assertThat(waiverClose).isEqualTo("Fully paid after penalty waiver");

        String longReason = LoanStatusService.truncateReason("x".repeat(600));
        assertThat(longReason).hasSize(500);
    }
}
