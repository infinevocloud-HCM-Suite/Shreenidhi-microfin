package com.shreenidhi.microfin.reports.query;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.ledger.domain.JournalEntryType;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

/** Parameterized SQL builders for T-56 auditor exports over the read-only {@link ReportJdbc} pool. */
final class AuditorExportQueries {

    private AuditorExportQueries() {
    }

    static SqlWithParams ledgerAccounts() {
        String sql = """
            SELECT id, code, name, account_type
              FROM sn_core.ledger_account
             ORDER BY code ASC
            """;
        return new SqlWithParams(sql, Map.of());
    }

    static SqlWithParams countJournalLines(
        LoanType loanType,
        LocalDate from,
        LocalDate to,
        JournalEntryType entryType,
        String accountCode
    ) {
        String schema = ReportJdbc.schemaOf(loanType);
        Map<String, Object> params = new HashMap<>();
        params.put("from", from);
        params.put("to", to);
        StringBuilder where = new StringBuilder(" WHERE je.entry_date BETWEEN :from AND :to");
        if (entryType != null) {
            where.append(" AND je.entry_type = :entryType");
            params.put("entryType", entryType.name());
        }
        if (accountCode != null) {
            where.append(" AND la.code = :accountCode");
            params.put("accountCode", accountCode);
        }
        String sql = """
            SELECT COUNT(*)
              FROM {schema}.journal_entry je
              JOIN {schema}.journal_line jl ON jl.entry_id = je.id
              JOIN sn_core.ledger_account la ON la.id = jl.account_id
            """.replace("{schema}", schema) + where;
        return new SqlWithParams(sql, params);
    }

    static SqlWithParams journalLines(
        LoanType loanType,
        LocalDate from,
        LocalDate to,
        JournalEntryType entryType,
        String accountCode
    ) {
        String schema = ReportJdbc.schemaOf(loanType);
        Map<String, Object> params = new HashMap<>();
        params.put("from", from);
        params.put("to", to);
        StringBuilder where = new StringBuilder(" WHERE je.entry_date BETWEEN :from AND :to");
        if (entryType != null) {
            where.append(" AND je.entry_type = :entryType");
            params.put("entryType", entryType.name());
        }
        if (accountCode != null) {
            where.append(" AND la.code = :accountCode");
            params.put("accountCode", accountCode);
        }
        String sql = """
            SELECT je.id AS entry_id,
                   je.entry_date,
                   je.entry_type,
                   l.loan_number,
                   je.source_table,
                   je.source_id,
                   la.code AS account_code,
                   la.name AS account_name,
                   la.account_type,
                   jl.direction,
                   jl.amount,
                   jl.agent_user_id,
                   je.reversal_of_entry_id,
                   je.description,
                   jl.memo,
                   je.posted_at
              FROM {schema}.journal_entry je
              JOIN {schema}.journal_line jl ON jl.entry_id = je.id
              JOIN sn_core.ledger_account la ON la.id = jl.account_id
              LEFT JOIN {schema}.loan_account l ON l.id = je.loan_id
            """.replace("{schema}", schema) + where
            + " ORDER BY je.entry_date ASC, je.id ASC, jl.line_no ASC";
        return new SqlWithParams(sql, params);
    }

    static SqlWithParams trialBalanceTotals(LoanType loanType, LocalDate asOf) {
        String schema = ReportJdbc.schemaOf(loanType);
        Map<String, Object> params = Map.of("asOf", asOf);
        String sql = """
            SELECT jl.account_id,
                   jl.direction,
                   SUM(jl.amount) AS total
              FROM {schema}.journal_line jl
              JOIN {schema}.journal_entry je ON je.id = jl.entry_id
             WHERE je.entry_date <= :asOf
             GROUP BY jl.account_id, jl.direction
            """.replace("{schema}", schema);
        return new SqlWithParams(sql, params);
    }

    static SqlWithParams loanIdsMatching(LoanType loanType, LocalDate to, LoanStatus status) {
        String schema = ReportJdbc.schemaOf(loanType);
        Map<String, Object> params = new HashMap<>();
        params.put("to", to);
        String statusExpr = FigureSql.statusAsOfExpression("l", "to").replace("{schema}", schema);
        StringBuilder sql = new StringBuilder("""
            SELECT l.id
              FROM {schema}.loan_account l
             WHERE l.disbursed_on <= :to
            """.replace("{schema}", schema));
        if (status != null) {
            sql.append(" AND (").append(statusExpr).append(") = :status");
            params.put("status", status.name());
        }
        sql.append(" ORDER BY l.loan_number ASC");
        return new SqlWithParams(sql.toString(), params);
    }

    static SqlWithParams countReceipts(LoanType loanType, LocalDate from, LocalDate to, LoanStatus status) {
        String schema = ReportJdbc.schemaOf(loanType);
        Map<String, Object> params = new HashMap<>();
        params.put("from", from);
        params.put("to", to);
        String statusExpr = FigureSql.statusAsOfExpression("l", "to").replace("{schema}", schema);
        StringBuilder sql = new StringBuilder("""
            SELECT COUNT(*)
              FROM {schema}.loan_receipt r
              JOIN {schema}.loan_account l ON l.id = r.loan_id
             WHERE l.disbursed_on <= :to
               AND r.receipt_date BETWEEN :from AND :to
            """.replace("{schema}", schema));
        if (status != null) {
            sql.append(" AND (").append(statusExpr).append(") = :status");
            params.put("status", status.name());
        }
        return new SqlWithParams(sql.toString(), params);
    }

    static SqlWithParams countCharges(LoanType loanType, LocalDate from, LocalDate to, LoanStatus status) {
        String schema = ReportJdbc.schemaOf(loanType);
        Map<String, Object> params = new HashMap<>();
        params.put("from", from);
        params.put("to", to);
        String statusExpr = FigureSql.statusAsOfExpression("l", "to").replace("{schema}", schema);
        StringBuilder sql = new StringBuilder("""
            SELECT COUNT(*)
              FROM {schema}.loan_charge c
              JOIN {schema}.loan_account l ON l.id = c.loan_id
             WHERE l.disbursed_on <= :to
               AND c.charged_on BETWEEN :from AND :to
            """.replace("{schema}", schema));
        if (status != null) {
            sql.append(" AND (").append(statusExpr).append(") = :status");
            params.put("status", status.name());
        }
        return new SqlWithParams(sql.toString(), params);
    }

    static SqlWithParams loanSummaries(LoanType loanType, LocalDate from, LocalDate to, LoanStatus status) {
        String schema = ReportJdbc.schemaOf(loanType);
        Map<String, Object> params = new HashMap<>();
        params.put("from", from);
        params.put("to", to);
        String statusExpr = FigureSql.statusAsOfExpression("l", "to").replace("{schema}", schema);
        String closedExpr = FigureSql.closedOnPredicate("l", "to");
        StringBuilder sql = new StringBuilder("""
            SELECT l.id,
                   l.loan_number,
                   l.borrower_id,
                   l.branch_id,
                   l.product_id,
                   l.disbursed_on,
                   l.closed_on,
                   l.principal,
                   (l.migrated_from IS NOT NULL) AS migrated,
                   COALESCE(inst.schedule_total, 0.00) AS schedule_total,
                   COALESCE(paid_period.paid_principal, 0.00) AS paid_principal,
                   COALESCE(paid_period.paid_interest, 0.00) AS paid_interest,
                   COALESCE(paid_period.paid_penalty, 0.00) AS paid_penalty,
                   COALESCE(paid_period.paid_fees, 0.00) AS paid_fees,
                   CASE
                     WHEN {closed} THEN 0.00
                     ELSE GREATEST(0.00, COALESCE(inst.schedule_total, 0.00) - COALESCE(paid_all.paid_emi, 0.00))
                   END AS outstanding_to,
                   GREATEST(
                     0.00,
                     COALESCE(pen_chg.charged, 0.00)
                       - COALESCE(pen_wav.waived, 0.00)
                       - COALESCE(pen_paid.paid, 0.00)
                   ) AS penalty_due_to,
                   {statusExpr} AS status_to
              FROM {schema}.loan_account l
              LEFT JOIN (
                SELECT i.loan_id, SUM(i.amount_due) AS schedule_total
                  FROM {schema}.loan_installment i
                 GROUP BY i.loan_id
              ) inst ON inst.loan_id = l.id
              LEFT JOIN (
                SELECT r.loan_id,
                       SUM(CASE WHEN a.kind = 'PRINCIPAL' THEN a.amount ELSE 0.00 END) AS paid_principal,
                       SUM(CASE WHEN a.kind = 'INTEREST' THEN a.amount ELSE 0.00 END) AS paid_interest,
                       SUM(CASE WHEN a.kind = 'PENALTY' THEN a.amount ELSE 0.00 END) AS paid_penalty,
                       SUM(CASE WHEN a.kind = 'FEE' THEN a.amount ELSE 0.00 END) AS paid_fees
                  FROM {schema}.loan_allocation a
                  JOIN {schema}.loan_receipt r ON r.id = a.receipt_id
                 WHERE r.receipt_date BETWEEN :from AND :to
                 GROUP BY r.loan_id
              ) paid_period ON paid_period.loan_id = l.id
              LEFT JOIN (
                SELECT r.loan_id,
                       SUM(a.amount) AS paid_emi
                  FROM {schema}.loan_allocation a
                  JOIN {schema}.loan_receipt r ON r.id = a.receipt_id
                 WHERE a.kind IN ('PRINCIPAL', 'INTEREST')
                   AND r.receipt_date <= :to
                 GROUP BY r.loan_id
              ) paid_all ON paid_all.loan_id = l.id
              LEFT JOIN (
                SELECT c.loan_id, SUM(c.amount) AS charged
                  FROM {schema}.loan_charge c
                 WHERE c.charge_type = 'PENALTY'
                   AND c.charged_on <= :to
                 GROUP BY c.loan_id
              ) pen_chg ON pen_chg.loan_id = l.id
              LEFT JOIN (
                SELECT w.loan_id, -SUM(w.amount) AS waived
                  FROM {schema}.loan_charge w
                  JOIN {schema}.loan_charge orig ON orig.id = w.reverses_charge_id
                 WHERE w.charge_type = 'WAIVER'
                   AND orig.charge_type = 'PENALTY'
                   AND w.charged_on <= :to
                 GROUP BY w.loan_id
              ) pen_wav ON pen_wav.loan_id = l.id
              LEFT JOIN (
                SELECT r.loan_id, SUM(a.amount) AS paid
                  FROM {schema}.loan_allocation a
                  JOIN {schema}.loan_receipt r ON r.id = a.receipt_id
                 WHERE a.kind = 'PENALTY'
                   AND r.receipt_date <= :to
                 GROUP BY r.loan_id
              ) pen_paid ON pen_paid.loan_id = l.id
             WHERE l.disbursed_on <= :to
            """.replace("{schema}", schema)
            .replace("{closed}", closedExpr)
            .replace("{statusExpr}", statusExpr));
        if (status != null) {
            sql.append(" AND (").append(statusExpr).append(") = :status");
            params.put("status", status.name());
        }
        sql.append(" ORDER BY l.loan_number ASC");
        return new SqlWithParams(sql.toString(), params);
    }

    static SqlWithParams receipts(LoanType loanType, LocalDate from, LocalDate to, LoanStatus status) {
        String schema = ReportJdbc.schemaOf(loanType);
        Map<String, Object> params = new HashMap<>();
        params.put("from", from);
        params.put("to", to);
        String statusExpr = FigureSql.statusAsOfExpression("l", "to").replace("{schema}", schema);
        StringBuilder sql = new StringBuilder("""
            SELECT r.receipt_number,
                   l.loan_number,
                   r.receipt_date,
                   r.mode,
                   r.status,
                   r.amount,
                   COALESCE(alloc.principal_paid, 0.00) AS principal_paid,
                   COALESCE(alloc.interest_paid, 0.00) AS interest_paid,
                   COALESCE(alloc.penalty_paid, 0.00) AS penalty_paid,
                   COALESCE(alloc.fees_paid, 0.00) AS fees_paid,
                   COALESCE(alloc.other_paid, 0.00) AS other_paid,
                   r.emi_only,
                   r.collected_by,
                   r.reversal_of_receipt_id,
                   r.reference
              FROM {schema}.loan_receipt r
              JOIN {schema}.loan_account l ON l.id = r.loan_id
              LEFT JOIN (
                SELECT a.receipt_id,
                       SUM(CASE WHEN a.kind = 'PRINCIPAL' THEN a.amount ELSE 0.00 END) AS principal_paid,
                       SUM(CASE WHEN a.kind = 'INTEREST' THEN a.amount ELSE 0.00 END) AS interest_paid,
                       SUM(CASE WHEN a.kind = 'PENALTY' THEN a.amount ELSE 0.00 END) AS penalty_paid,
                       SUM(CASE WHEN a.kind = 'FEE' THEN a.amount ELSE 0.00 END) AS fees_paid,
                       SUM(CASE WHEN a.kind = 'ADVANCE' THEN a.amount ELSE 0.00 END) AS other_paid
                  FROM {schema}.loan_allocation a
                 GROUP BY a.receipt_id
              ) alloc ON alloc.receipt_id = r.id
             WHERE l.disbursed_on <= :to
               AND r.receipt_date BETWEEN :from AND :to
            """.replace("{schema}", schema));
        if (status != null) {
            sql.append(" AND (").append(statusExpr).append(") = :status");
            params.put("status", status.name());
        }
        sql.append(" ORDER BY r.receipt_date ASC, r.id ASC");
        return new SqlWithParams(sql.toString(), params);
    }

    static SqlWithParams charges(LoanType loanType, LocalDate from, LocalDate to, LoanStatus status) {
        String schema = ReportJdbc.schemaOf(loanType);
        Map<String, Object> params = new HashMap<>();
        params.put("from", from);
        params.put("to", to);
        String statusExpr = FigureSql.statusAsOfExpression("l", "to").replace("{schema}", schema);
        StringBuilder sql = new StringBuilder("""
            SELECT c.id,
                   l.loan_number,
                   c.charged_on,
                   c.charge_type,
                   c.amount,
                   c.reverses_charge_id,
                   c.reason
              FROM {schema}.loan_charge c
              JOIN {schema}.loan_account l ON l.id = c.loan_id
             WHERE l.disbursed_on <= :to
               AND c.charged_on BETWEEN :from AND :to
            """.replace("{schema}", schema));
        if (status != null) {
            sql.append(" AND (").append(statusExpr).append(") = :status");
            params.put("status", status.name());
        }
        sql.append(" ORDER BY c.charged_on ASC, c.id ASC");
        return new SqlWithParams(sql.toString(), params);
    }

    record SqlWithParams(String sql, Map<String, Object> params) {
    }
}
