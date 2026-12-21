package com.shreenidhi.microfin.ledger.journal;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.core.accounts.api.AccountCode;
import com.shreenidhi.microfin.ledger.domain.Direction;
import com.shreenidhi.microfin.ledger.domain.business.BusinessJournalLine;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PostingRulesTest {

    @Test // U6
    void reversalLines() {
        Map<Long, AccountCode> accounts = Map.of(
            1L, AccountCode.CASH_IN_HAND,
            2L, AccountCode.LOAN_RECEIVABLE,
            3L, AccountCode.PENALTY_RECEIVABLE,
            4L, AccountCode.UNEARNED_INTEREST,
            5L, AccountCode.INTEREST_INCOME
        );

        List<BusinessJournalLine> original = List.of(
            line(1L, Direction.DEBIT, "1000.00", 5L, "Cash receipt"),
            line(2L, Direction.CREDIT, "950.00", null, "Instalment applied"),
            line(3L, Direction.CREDIT, "50.00", null, "Penalty applied"),
            line(4L, Direction.DEBIT, "147.96", null, "Interest earned"),
            line(5L, Direction.CREDIT, "147.96", null, "Interest earned")
        );

        List<JournalLineRequest> reversed = PostingRules.reversalLines(original, accounts::get);

        assertThat(reversed).hasSize(5);
        assertThat(reversed.get(0).account()).isEqualTo(AccountCode.CASH_IN_HAND);
        assertThat(reversed.get(0).direction()).isEqualTo(Direction.CREDIT);
        assertThat(reversed.get(0).agentUserId()).isEqualTo(5L);
        assertThat(reversed.get(0).memo()).isEqualTo("Reversal: Cash receipt");

        assertThat(reversed.get(1).direction()).isEqualTo(Direction.DEBIT);
        assertThat(reversed.get(2).direction()).isEqualTo(Direction.DEBIT);
        assertThat(reversed.get(3).direction()).isEqualTo(Direction.CREDIT);
        assertThat(reversed.get(4).direction()).isEqualTo(Direction.DEBIT);

        BigDecimal dr = reversed.stream()
            .filter(l -> l.direction() == Direction.DEBIT)
            .map(JournalLineRequest::amount)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal cr = reversed.stream()
            .filter(l -> l.direction() == Direction.CREDIT)
            .map(JournalLineRequest::amount)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(dr).isEqualByComparingTo(cr);
    }

    @Test // T-12 U9
    void rebateLinesDebitUnearnedCreditReceivable() {
        List<JournalLineRequest> lines = PostingRules.rebateLines(new BigDecimal("1733.33"));
        assertThat(lines).hasSize(2);
        assertThat(lines.get(0).account()).isEqualTo(AccountCode.UNEARNED_INTEREST);
        assertThat(lines.get(0).direction()).isEqualTo(Direction.DEBIT);
        assertThat(lines.get(0).amount()).isEqualByComparingTo("1733.33");
        assertThat(lines.get(1).account()).isEqualTo(AccountCode.LOAN_RECEIVABLE);
        assertThat(lines.get(1).direction()).isEqualTo(Direction.CREDIT);
        assertThat(lines.get(1).amount()).isEqualByComparingTo("1733.33");

        assertThat(PostingRules.rebateLines(BigDecimal.ZERO)).isEmpty();
    }

    private static BusinessJournalLine line(
        Long accountId, Direction dir, String amt, Long agentUserId, String memo
    ) {
        BusinessJournalLine l = new BusinessJournalLine();
        l.setAccountId(accountId);
        l.setDirection(dir);
        l.setAmount(new BigDecimal(amt));
        l.setAgentUserId(agentUserId);
        l.setMemo(memo);
        return l;
    }
}
