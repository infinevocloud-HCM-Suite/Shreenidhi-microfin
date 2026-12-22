package com.shreenidhi.microfin.ledger.status;

import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.posting.ChargeBalance;
import com.shreenidhi.microfin.ledger.posting.Dues;
import com.shreenidhi.microfin.ledger.posting.InstalmentBalance;
import java.math.BigDecimal;

/** Pure write-off shortfall splitter (T-11 rule 15). */
public final class WriteOffCalculator {

    private WriteOffCalculator() {
    }

    public record WriteOffSplit(
        BigDecimal principal,
        BigDecimal interest,
        BigDecimal penalty,
        BigDecimal fee,
        BigDecimal total
    ) {
    }

    public static WriteOffSplit split(Dues dues) {
        BigDecimal zero = Money.scale(BigDecimal.ZERO);
        BigDecimal principalUnpaid = zero;
        BigDecimal interestUnpaid = zero;

        for (InstalmentBalance inst : dues.instalments()) {
            BigDecimal balance = Money.scale(inst.balance());
            if (balance.compareTo(zero) <= 0) {
                continue;
            }
            BigDecimal interestDue = Money.scale(inst.interestDue());
            BigDecimal paidAmount = Money.scale(inst.paidAmount());
            BigDecimal paidIntoInterest = paidAmount.min(interestDue);
            BigDecimal instInterestUnpaid = Money.scale(interestDue.subtract(paidIntoInterest).max(zero));
            BigDecimal instPrincipalUnpaid = Money.scale(balance.subtract(instInterestUnpaid).max(zero));

            interestUnpaid = Money.scale(interestUnpaid.add(instInterestUnpaid));
            principalUnpaid = Money.scale(principalUnpaid.add(instPrincipalUnpaid));
        }

        BigDecimal penaltyUnpaid = zero;
        BigDecimal feeUnpaid = zero;
        for (ChargeBalance charge : dues.charges()) {
            BigDecimal balance = Money.scale(charge.balance());
            if (balance.compareTo(zero) <= 0) {
                continue;
            }
            if (charge.chargeType() == ChargeType.PENALTY || charge.chargeType() == ChargeType.BOUNCE) {
                penaltyUnpaid = Money.scale(penaltyUnpaid.add(balance));
            } else if (charge.chargeType() == ChargeType.PROCESSING_FEE || charge.chargeType() == ChargeType.OTHER_FEE) {
                feeUnpaid = Money.scale(feeUnpaid.add(balance));
            }
        }

        BigDecimal total = Money.scale(
            principalUnpaid.add(interestUnpaid).add(penaltyUnpaid).add(feeUnpaid));
        BigDecimal expected = Money.scale(dues.maxCollectible());
        if (total.compareTo(expected) != 0) {
            throw new IllegalStateException(
                "Write-off split total " + total + " does not match maxCollectible " + expected);
        }
        return new WriteOffSplit(principalUnpaid, interestUnpaid, penaltyUnpaid, feeUnpaid, total);
    }
}
