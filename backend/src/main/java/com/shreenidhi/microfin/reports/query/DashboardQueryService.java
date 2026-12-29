package com.shreenidhi.microfin.reports.query;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.DataScopes;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.reports.DashboardPermissions;
import com.shreenidhi.microfin.reports.api.CollectionCards;
import com.shreenidhi.microfin.reports.api.PipelineCards;
import com.shreenidhi.microfin.reports.api.PipelineCards.StageCount;
import com.shreenidhi.microfin.reports.api.PortfolioCards;
import com.shreenidhi.microfin.reports.query.ReportFilterValidator.DateRange;
import com.shreenidhi.microfin.reports.query.ReportScopeSupport.ResolvedScope;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * Read-only query service powering the Home dashboard cards (T-22 rules 2-12).
 * Uses the T-26 figure rules on {@link ReportJdbc} and never writes to {@code report_download_log}.
 */
@Service
@RequiredArgsConstructor
public class DashboardQueryService {

    private final ReportJdbc reportJdbc;
    private final ReportScopeSupport scopeSupport;
    private final Clock clock;

    public PortfolioCards portfolio(CurrentUser user, Long branchId) {
        Objects.requireNonNull(user, "user must not be null");
        LocalDate today = AppTime.today(clock);
        ResolvedScope scope = scopeSupport.resolveLoanLevel(
            user, DashboardPermissions.PORTFOLIO_VIEW, branchId, today);

        if (scope.empty()) {
            BigDecimal z = Money.scale(BigDecimal.ZERO);
            return new PortfolioCards(today, true, 0L, 0L, 0L, z, z, z, z, z, 0L, z);
        }

        return reportJdbc.inSnapshot(() -> queryPortfolio(scope, today));
    }

    public CollectionCards collection(CurrentUser user, LocalDate rawFrom, LocalDate rawTo, Long branchId) {
        Objects.requireNonNull(user, "user must not be null");
        LocalDate today = AppTime.today(clock);
        DateRange range = ReportFilterValidator.validatePeriod(rawFrom, rawTo, today);
        ResolvedScope scope = scopeSupport.resolveLoanLevel(
            user, DashboardPermissions.COLLECTION_VIEW, branchId, today);

        if (scope.empty()) {
            BigDecimal z = Money.scale(BigDecimal.ZERO);
            return new CollectionCards(range.from(), range.to(), true, z, z, z, z, null, z, 0L, 0L, 0L, 0L);
        }

        return reportJdbc.inSnapshot(() -> queryCollection(scope, range));
    }

    public PipelineCards pipeline(CurrentUser user, LocalDate rawFrom, LocalDate rawTo, Long branchId) {
        Objects.requireNonNull(user, "user must not be null");
        LocalDate today = AppTime.today(clock);
        LoanType loanType = ReportScopeSupport.requireWorkspace(user);
        DateRange range = ReportFilterValidator.validatePeriod(rawFrom, rawTo, today);
        ScopeFilter scope = DataScopes.filter(DashboardPermissions.PIPELINE_VIEW);

        boolean scopeEmpty = false;
        Set<Long> branchIds = Set.of();
        if (scope.isBranch()) {
            if (branchId != null && !scope.allowsBranch(branchId)) {
                throw new ForbiddenException("SCOPE_NOT_ALLOWED", "Access denied outside branch scope");
            }
            if (scope.branchIds().isEmpty()) {
                scopeEmpty = true;
            } else {
                branchIds = branchId != null ? Set.of(branchId) : scope.branchIds();
            }
        } else if (branchId != null) {
            branchIds = Set.of(branchId);
        }

        final boolean empty = scopeEmpty;
        final Set<Long> effectiveBranches = branchIds;
        return reportJdbc.inSnapshot(() -> queryPipeline(loanType, scope, effectiveBranches, range, empty));
    }

    private PortfolioCards queryPortfolio(ResolvedScope scope, LocalDate today) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("today", today);
        String schema = ReportJdbc.schemaOf(scope.loanType());
        String loanWhere = "la.closed_on IS NULL" + scope.loanPredicate("la", params);

        String template = """
            WITH base_loans AS (
                SELECT la.id AS loan_id, la.principal, la.end_date
                  FROM {schema}.loan_account la
                 WHERE %s
            ),
            inst_paid AS (
                SELECT a.installment_id,
                       COALESCE(SUM(a.amount), 0.00) AS paid_as_of,
                       COALESCE(SUM(CASE WHEN a.kind = 'PRINCIPAL' THEN a.amount ELSE 0.00 END), 0.00) AS paid_principal_as_of
                  FROM {schema}.loan_allocation a
                  JOIN {schema}.loan_receipt r ON r.id = a.receipt_id
                 WHERE r.receipt_date <= :today
                   AND a.kind IN ('PRINCIPAL', 'INTEREST')
                   AND a.installment_id IS NOT NULL
                 GROUP BY a.installment_id
            ),
            inst_by_loan AS (
                SELECT b.loan_id,
                       COALESCE(SUM(i.amount_due), 0.00) AS total_due,
                       COALESCE(SUM(i.principal_due), 0.00) AS total_principal_due,
                       COALESCE(SUM(COALESCE(ip.paid_as_of, 0.00)), 0.00) AS total_paid_as_of,
                       COALESCE(SUM(COALESCE(ip.paid_principal_as_of, 0.00)), 0.00) AS total_paid_principal_as_of,
                       COALESCE(SUM(CASE WHEN i.due_date <= :today
                                         THEN GREATEST(0, i.amount_due - COALESCE(ip.paid_as_of, 0.00))
                                         ELSE 0.00 END), 0.00) AS overdue_amt
                  FROM base_loans b
                  JOIN {schema}.loan_installment i ON i.loan_id = b.loan_id
                  LEFT JOIN inst_paid ip ON ip.installment_id = i.id
                 GROUP BY b.loan_id
            ),
            penalty_charged AS (
                SELECT b.loan_id,
                       COALESCE(SUM(CASE WHEN c.charge_type = 'PENALTY' AND c.charged_on <= :today
                                         THEN c.amount ELSE 0.00 END), 0.00) AS charged_amt,
                       COALESCE(SUM(CASE WHEN c.charge_type = 'WAIVER' AND c.charged_on <= :today
                                          AND orig.charge_type = 'PENALTY'
                                         THEN -c.amount ELSE 0.00 END), 0.00) AS waived_amt
                  FROM base_loans b
                  JOIN {schema}.loan_charge c ON c.loan_id = b.loan_id
                  LEFT JOIN {schema}.loan_charge orig ON orig.id = c.reverses_charge_id
                 WHERE c.charged_on <= :today
                 GROUP BY b.loan_id
            ),
            penalty_paid AS (
                SELECT b.loan_id,
                       COALESCE(SUM(a.amount), 0.00) AS paid_amt
                  FROM base_loans b
                  JOIN {schema}.loan_receipt r ON r.loan_id = b.loan_id
                  JOIN {schema}.loan_allocation a ON a.receipt_id = r.id
                 WHERE r.receipt_date <= :today
                   AND a.kind = 'PENALTY'
                 GROUP BY b.loan_id
            ),
            per_loan AS (
                SELECT b.loan_id,
                       b.principal,
                       b.end_date,
                       GREATEST(0, COALESCE(il.total_due, 0.00) - COALESCE(il.total_paid_as_of, 0.00)) AS out_total,
                       LEAST(
                           GREATEST(0, COALESCE(il.total_due, 0.00) - COALESCE(il.total_paid_as_of, 0.00)),
                           GREATEST(0, COALESCE(il.total_principal_due, 0.00) - COALESCE(il.total_paid_principal_as_of, 0.00))
                       ) AS out_principal,
                       COALESCE(il.overdue_amt, 0.00) AS overdue_amt,
                       GREATEST(0, COALESCE(pc.charged_amt, 0.00) - COALESCE(pc.waived_amt, 0.00)
                                 - COALESCE(pp.paid_amt, 0.00)) AS penalty_due
                  FROM base_loans b
                  LEFT JOIN inst_by_loan il ON il.loan_id = b.loan_id
                  LEFT JOIN penalty_charged pc ON pc.loan_id = b.loan_id
                  LEFT JOIN penalty_paid pp ON pp.loan_id = b.loan_id
            )
            SELECT COUNT(*) AS active_loans,
                   COALESCE(SUM(CASE WHEN end_date >= :today THEN 1 ELSE 0 END), 0) AS in_tenure,
                   COALESCE(SUM(CASE WHEN end_date < :today THEN 1 ELSE 0 END), 0) AS tenure_over,
                   COALESCE(SUM(principal), 0.00) AS funds_deployed,
                   COALESCE(SUM(out_total), 0.00) AS outstanding,
                   COALESCE(SUM(out_principal), 0.00) AS outstanding_principal,
                   COALESCE(SUM(overdue_amt), 0.00) AS overdue_amount,
                   COALESCE(SUM(CASE WHEN overdue_amt > 0 THEN 1 ELSE 0 END), 0) AS overdue_loans,
                   COALESCE(SUM(penalty_due), 0.00) AS penalty_due
              FROM per_loan
            """.formatted(loanWhere);

        return reportJdbc.queryForObject(template.replace("{schema}", schema), params, (rs, rowNum) -> {
            BigDecimal outstanding = Money.scale(FigureSql.money(rs, "outstanding"));
            BigDecimal outstandingPrincipal = Money.scale(FigureSql.money(rs, "outstanding_principal"));
            BigDecimal outstandingInterest = Money.scale(
                outstanding.subtract(outstandingPrincipal).max(BigDecimal.ZERO));
            return new PortfolioCards(
                today,
                false,
                rs.getLong("active_loans"),
                rs.getLong("in_tenure"),
                rs.getLong("tenure_over"),
                Money.scale(FigureSql.money(rs, "funds_deployed")),
                outstanding,
                outstandingPrincipal,
                outstandingInterest,
                Money.scale(FigureSql.money(rs, "overdue_amount")),
                rs.getLong("overdue_loans"),
                Money.scale(FigureSql.money(rs, "penalty_due")));
        });
    }

    private CollectionCards queryCollection(ResolvedScope scope, DateRange range) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("from", range.from());
        params.put("to", range.to());
        String schema = ReportJdbc.schemaOf(scope.loanType());
        String loanWhere = "1=1" + scope.loanPredicate("la", params);

        String template = """
            WITH base_loans AS (
                SELECT la.id AS loan_id, la.closed_on
                  FROM {schema}.loan_account la
                 WHERE %s
            ),
            due_in_period AS (
                SELECT b.loan_id,
                       COALESCE(SUM(i.amount_due), 0.00) AS expected_amt
                  FROM base_loans b
                  JOIN {schema}.loan_installment i ON i.loan_id = b.loan_id
                 WHERE i.due_date BETWEEN :from AND :to
                 GROUP BY b.loan_id
            ),
            paid_in_period AS (
                SELECT b.loan_id,
                       COALESCE(SUM(CASE WHEN a.kind IN ('PRINCIPAL', 'INTEREST') THEN a.amount ELSE 0.00 END), 0.00) AS emi_collected,
                       COALESCE(SUM(CASE WHEN a.kind = 'PENALTY' THEN a.amount ELSE 0.00 END), 0.00) AS penalty_collected,
                       COALESCE(SUM(a.amount), 0.00) AS total_collected
                  FROM base_loans b
                  JOIN {schema}.loan_receipt r ON r.loan_id = b.loan_id
                  JOIN {schema}.loan_allocation a ON a.receipt_id = r.id
                 WHERE r.receipt_date BETWEEN :from AND :to
                 GROUP BY b.loan_id
            ),
            inst_paid_end AS (
                SELECT a.installment_id, COALESCE(SUM(a.amount), 0.00) AS paid_to
                  FROM {schema}.loan_allocation a
                  JOIN {schema}.loan_receipt r ON r.id = a.receipt_id
                 WHERE r.receipt_date <= :to
                   AND a.kind IN ('PRINCIPAL', 'INTEREST')
                   AND a.installment_id IS NOT NULL
                 GROUP BY a.installment_id
            ),
            overdue_at_end AS (
                SELECT COALESCE(SUM(GREATEST(0, i.amount_due - COALESCE(ipe.paid_to, 0.00))), 0.00) AS overdue_end
                  FROM base_loans b
                  JOIN {schema}.loan_installment i ON i.loan_id = b.loan_id
                  LEFT JOIN inst_paid_end ipe ON ipe.installment_id = i.id
                 WHERE (b.closed_on IS NULL OR b.closed_on > :to)
                   AND i.due_date <= :to
            ),
            receipt_stats AS (
                SELECT COUNT(*) AS receipts_cnt
                  FROM base_loans b
                  JOIN {schema}.loan_receipt r ON r.loan_id = b.loan_id
                 WHERE r.receipt_date BETWEEN :from AND :to
                   AND r.status = 'POSTED'
                   AND r.reverses_receipt_id IS NULL
            ),
            loan_rollup AS (
                SELECT COUNT(dp.loan_id) AS loans_due,
                       COALESCE(SUM(CASE WHEN dp.loan_id IS NOT NULL AND COALESCE(pp.emi_collected, 0.00) > 0
                                         THEN 1 ELSE 0 END), 0) AS loans_collected,
                       COALESCE(SUM(dp.expected_amt), 0.00) AS expected_amt
                  FROM due_in_period dp
                  LEFT JOIN paid_in_period pp ON pp.loan_id = dp.loan_id
            ),
            paid_rollup AS (
                SELECT COALESCE(SUM(emi_collected), 0.00) AS collected_amt,
                       COALESCE(SUM(penalty_collected), 0.00) AS penalty_collected_amt,
                       COALESCE(SUM(total_collected), 0.00) AS total_collected_amt
                  FROM paid_in_period
            )
            SELECT lr.expected_amt,
                   pr.collected_amt,
                   pr.penalty_collected_amt,
                   pr.total_collected_amt,
                   oe.overdue_end,
                   lr.loans_due,
                   lr.loans_collected,
                   rs.receipts_cnt
              FROM loan_rollup lr
              CROSS JOIN paid_rollup pr
              CROSS JOIN overdue_at_end oe
              CROSS JOIN receipt_stats rs
            """.formatted(loanWhere);

        return reportJdbc.queryForObject(template.replace("{schema}", schema), params, (rs, rowNum) -> {
            BigDecimal expected = Money.scale(FigureSql.money(rs, "expected_amt"));
            BigDecimal collected = Money.scale(FigureSql.money(rs, "collected_amt"));
            BigDecimal penaltyCollected = Money.scale(FigureSql.money(rs, "penalty_collected_amt"));
            BigDecimal totalCollected = Money.scale(FigureSql.money(rs, "total_collected_amt"));
            BigDecimal overdueAtEnd = Money.scale(FigureSql.money(rs, "overdue_end"));
            long loansDue = rs.getLong("loans_due");
            long loansCollected = rs.getLong("loans_collected");
            long loansPending = Math.max(0L, loansDue - loansCollected);
            long receipts = rs.getLong("receipts_cnt");
            return new CollectionCards(
                range.from(),
                range.to(),
                false,
                expected,
                collected,
                penaltyCollected,
                totalCollected,
                EfficiencyCalculator.calculate(collected, expected),
                overdueAtEnd,
                loansDue,
                loansCollected,
                loansPending,
                receipts);
        });
    }

    private PipelineCards queryPipeline(
        LoanType loanType,
        ScopeFilter scope,
        Set<Long> branchIds,
        DateRange range,
        boolean scopeEmpty
    ) {
        List<StageDef> stages = reportJdbc.query(
            "SELECT code, name FROM sn_core.stage WHERE loan_type = :lt AND active = 1 ORDER BY sort_order ASC, id ASC",
            Map.of("lt", loanType.name()),
            (rs, rowNum) -> new StageDef(rs.getString("code"), rs.getString("name")));

        if (scopeEmpty) {
            List<StageCount> zeroStages = stages.stream()
                .map(s -> new StageCount(s.code(), s.name(), 0L))
                .toList();
            return new PipelineCards(
                range.from(),
                range.to(),
                true,
                zeroStages,
                0L,
                0L,
                Money.scale(BigDecimal.ZERO),
                0L);
        }

        String schema = ReportJdbc.schemaOf(loanType);
        String appTable = loanType == LoanType.BUSINESS
            ? "loan_application"
            : "member_loan_application";

        Map<String, Object> params = new LinkedHashMap<>();
        params.put("from", range.from());
        params.put("to", range.to());
        StringBuilder pred = new StringBuilder();
        if (!branchIds.isEmpty()) {
            params.put("scopeBranches", branchIds);
            pred.append(" AND a.branch_id IN (:scopeBranches)");
        }
        if (scope.isOwn()) {
            params.put("userId", scope.userId());
            pred.append(" AND a.created_by = :userId");
        }
        String predicate = pred.toString();

        Map<String, Long> pendingByCode = new LinkedHashMap<>();
        String pendingSql = """
            SELECT a.current_stage, COUNT(*) AS cnt
              FROM {schema}.{appTable} a
             WHERE a.status = 'IN_PROGRESS'
               AND a.current_stage IS NOT NULL%s
             GROUP BY a.current_stage
            """.formatted(predicate)
            .replace("{schema}", schema)
            .replace("{appTable}", appTable);
        reportJdbc.query(pendingSql, params, (rs, rowNum) -> {
            pendingByCode.put(rs.getString("current_stage"), rs.getLong("cnt"));
            return null;
        });

        List<StageCount> pendingByStage = new ArrayList<>(stages.size());
        for (StageDef s : stages) {
            pendingByStage.add(new StageCount(s.code(), s.name(), pendingByCode.getOrDefault(s.code(), 0L)));
        }

        String flowSql = """
            SELECT COALESCE(SUM(CASE WHEN a.applied_on BETWEEN :from AND :to THEN 1 ELSE 0 END), 0) AS submitted_cnt,
                   COALESCE(SUM(CASE WHEN a.status = 'REJECTED' AND DATE(a.updated_at) BETWEEN :from AND :to THEN 1 ELSE 0 END), 0) AS rejected_cnt
              FROM {schema}.{appTable} a
             WHERE 1=1%s
            """.formatted(predicate)
            .replace("{schema}", schema)
            .replace("{appTable}", appTable);

        long[] flowCounts = reportJdbc.queryForObject(flowSql, params, (rs, rowNum) ->
            new long[] { rs.getLong("submitted_cnt"), rs.getLong("rejected_cnt") });

        String disbSql = """
            SELECT COUNT(*) AS disb_cnt,
                   COALESCE(SUM(d.disbursed_amount), 0.00) AS disb_amt
              FROM {schema}.disbursement d
              JOIN {schema}.{appTable} a ON a.id = d.application_id
             WHERE d.disbursed_on BETWEEN :from AND :to%s
            """.formatted(predicate)
            .replace("{schema}", schema)
            .replace("{appTable}", appTable);

        DisbStats disb = reportJdbc.queryForObject(disbSql, params, (rs, rowNum) ->
            new DisbStats(rs.getLong("disb_cnt"), Money.scale(FigureSql.money(rs, "disb_amt"))));

        return new PipelineCards(
            range.from(),
            range.to(),
            false,
            pendingByStage,
            flowCounts[0],
            disb.count(),
            disb.amount(),
            flowCounts[1]);
    }

    private record StageDef(String code, String name) {
    }

    private record DisbStats(long count, BigDecimal amount) {
    }
}
