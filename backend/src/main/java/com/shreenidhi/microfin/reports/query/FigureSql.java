package com.shreenidhi.microfin.reports.query;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;

/** Shared SQL fragments and scalar mappers implementing T-26 rule 4 ("One rule per figure"). */
final class FigureSql {

    private FigureSql() {
    }

    static String statusAsOfExpression(String loanAlias, String dateParam) {
        return """
            COALESCE(
                (SELECT h.to_status
                   FROM {schema}.loan_status_history h
                  WHERE h.loan_id = %s.id
                    AND DATE(h.changed_at) <= :%s
                  ORDER BY h.changed_at DESC, h.id DESC
                  LIMIT 1),
                'ACTIVE'
            )""".formatted(loanAlias, dateParam);
    }

    static String closedOnPredicate(String loanAlias, String dateParam) {
        return "(" + loanAlias + ".closed_on IS NOT NULL AND " + loanAlias + ".closed_on <= :" + dateParam + ")";
    }

    static BigDecimal money(ResultSet rs, String col) throws SQLException {
        BigDecimal v = rs.getBigDecimal(col);
        return v == null ? new BigDecimal("0.00") : v;
    }

    static LocalDate localDate(ResultSet rs, String col) throws SQLException {
        java.sql.Date d = rs.getDate(col);
        return d == null ? null : d.toLocalDate();
    }
}
