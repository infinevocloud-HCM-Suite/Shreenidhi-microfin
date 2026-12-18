package com.shreenidhi.microfin.ledger.penalty;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.ledger.LedgerRepositories;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.domain.ChargeType;
import com.shreenidhi.microfin.ledger.domain.LoanAllocationBase;
import com.shreenidhi.microfin.ledger.domain.LoanChargeBase;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/** Schema-agnostic repository facade for penalty queries across {@code sn_business} and {@code sn_group}. */
@Component
@RequiredArgsConstructor
public class PenaltyRepositories {

    private final LedgerRepositories ledgerRepositories;
    private final NamedParameterJdbcTemplate jdbc;

    public LedgerRepositorySet forType(LoanType loanType) {
        return ledgerRepositories.forType(loanType);
    }

    public Page<Long> openLoanIds(LoanType loanType, Pageable pageable) {
        return ledgerRepositories.forType(loanType).accounts()
            .findIdsByStatusInOrderByIdAsc(PenaltyPlanner.OPEN_STATUSES, pageable);
    }

    public BigDecimal paidAsAt(LoanType loanType, Long installmentId, LocalDate asAt) {
        String schema = loanType == LoanType.BUSINESS ? "sn_business" : "sn_group";
        String sql = "SELECT COALESCE(SUM(a.amount), 0) "
            + "FROM " + schema + ".loan_allocation a "
            + "JOIN " + schema + ".loan_receipt r ON r.id = a.receipt_id "
            + "WHERE a.installment_id = :installmentId "
            + "AND r.receipt_date <= :asAt "
            + "AND r.status = 'POSTED'";
        BigDecimal sum = jdbc.queryForObject(
            sql,
            new MapSqlParameterSource()
                .addValue("installmentId", installmentId)
                .addValue("asAt", asAt),
            BigDecimal.class
        );
        return Money.scale(sum == null ? BigDecimal.ZERO : sum);
    }

    public Map<Long, BigDecimal> paidByCharge(LoanType loanType, Long loanId) {
        List<? extends LoanChargeBase> charges = ledgerRepositories.forType(loanType).charges()
            .findByLoanIdOrderByChargedOnAscIdAsc(loanId);
        List<Long> penaltyIds = charges.stream()
            .filter(c -> c.getChargeType() == ChargeType.PENALTY)
            .map(LoanChargeBase::getId)
            .toList();
        if (penaltyIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, BigDecimal> paid = new HashMap<>();
        for (LoanAllocationBase alloc : ledgerRepositories.forType(loanType).allocations().findByChargeIdIn(penaltyIds)) {
            if (alloc.getChargeId() != null) {
                paid.merge(alloc.getChargeId(), Money.scale(alloc.getAmount()), BigDecimal::add);
            }
        }
        return paid;
    }

    public List<ChargeSnapshot> chargesOf(LoanType loanType, Long loanId) {
        return ledgerRepositories.forType(loanType).charges()
            .findByLoanIdOrderByChargedOnAscIdAsc(loanId)
            .stream()
            .map(c -> new ChargeSnapshot(
                c.getId(),
                c.getChargeType(),
                c.getInstallmentId(),
                c.getPeriodKey(),
                Money.scale(c.getAmount()),
                c.getReversesChargeId()
            ))
            .toList();
    }

    public boolean penaltyExists(LoanType loanType, Long loanId, String periodKey, Long installmentId) {
        var charges = ledgerRepositories.forType(loanType).charges();
        if (installmentId == null) {
            return charges.existsByLoanIdAndChargeTypeAndPeriodKeyAndInstallmentIdIsNull(
                loanId, ChargeType.PENALTY, periodKey);
        }
        return charges.existsByLoanIdAndChargeTypeAndPeriodKeyAndInstallmentId(
            loanId, ChargeType.PENALTY, periodKey, installmentId);
    }
}
