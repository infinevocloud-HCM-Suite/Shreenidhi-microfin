package com.shreenidhi.microfin.ledger.journal;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.core.accounts.api.AccountCode;
import com.shreenidhi.microfin.ledger.domain.Direction;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link PostingRules#feeChargeLines} and {@link PostingRules#feeReceiptLines} (T-35 spec §11 U2). */
class PostingRulesFeeTest {

    @Test
    void feeChargeLinesBalanceFeeReceivableAgainstFeeIncomeAndGstPayable() {
        var lines = PostingRules.feeChargeLines(new BigDecimal("1500.00"), new BigDecimal("270.00"));
        assertThat(lines).hasSize(3);
        assertThat(lines).anySatisfy(l -> {
            assertThat(l.account()).isEqualTo(AccountCode.FEE_RECEIVABLE);
            assertThat(l.direction()).isEqualTo(Direction.DEBIT);
            assertThat(l.amount()).isEqualByComparingTo("1770.00");
        });
        assertThat(lines).anySatisfy(l -> {
            assertThat(l.account()).isEqualTo(AccountCode.FEE_INCOME);
            assertThat(l.direction()).isEqualTo(Direction.CREDIT);
            assertThat(l.amount()).isEqualByComparingTo("1500.00");
        });
        assertThat(lines).anySatisfy(l -> {
            assertThat(l.account()).isEqualTo(AccountCode.GST_PAYABLE);
            assertThat(l.direction()).isEqualTo(Direction.CREDIT);
            assertThat(l.amount()).isEqualByComparingTo("270.00");
        });
    }

    @Test
    void feeReceiptLinesDebitCashInHandForCashAndBankForUpi() {
        var cashLines = PostingRules.feeReceiptLines(new BigDecimal("1770.00"), PaymentMode.CASH, 42L);
        assertThat(cashLines).hasSize(2);
        assertThat(cashLines.get(0).account()).isEqualTo(AccountCode.CASH_IN_HAND);
        assertThat(cashLines.get(0).direction()).isEqualTo(Direction.DEBIT);
        assertThat(cashLines.get(0).agentUserId()).isEqualTo(42L);
        assertThat(cashLines.get(1).account()).isEqualTo(AccountCode.FEE_RECEIVABLE);
        assertThat(cashLines.get(1).direction()).isEqualTo(Direction.CREDIT);

        var upiLines = PostingRules.feeReceiptLines(new BigDecimal("1770.00"), PaymentMode.UPI, 42L);
        assertThat(upiLines.get(0).account()).isEqualTo(AccountCode.BANK);
        assertThat(upiLines.get(0).agentUserId()).isNull();
    }
}
