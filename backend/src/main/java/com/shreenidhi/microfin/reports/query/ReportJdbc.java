package com.shreenidhi.microfin.reports.query;

import com.shreenidhi.microfin.common.LoanType;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Sole read-only JDBC gateway for {@code reports.query} (T-26 rule 18).
 * Runs every report inside a single {@code REPEATABLE READ}, read-only snapshot transaction (30s timeout)
 * over the {@code sn-report} pool (falling back to primary when {@code REPORT_DB_HOST} is blank).
 */
@Component
public class ReportJdbc {

    public static final int MAX_EXPORT_ROWS = 5_000;
    public static final int CHUNK_SIZE = 500;

    private final NamedParameterJdbcTemplate namedJdbc;
    private final TransactionTemplate snapshotTx;

    public ReportJdbc(
        @Qualifier("reportNamedJdbc") NamedParameterJdbcTemplate namedJdbc,
        @Qualifier("reportTxTemplate") TransactionTemplate snapshotTx
    ) {
        this.namedJdbc = namedJdbc;
        this.snapshotTx = snapshotTx;
    }

    public <T> T inSnapshot(Supplier<T> work) {
        return snapshotTx.execute(status -> work.get());
    }

    public <T> List<T> query(String sql, Map<String, ?> params, RowMapper<T> rowMapper) {
        return namedJdbc.query(sql, params, rowMapper);
    }

    public <T> T queryForObject(String sql, Map<String, ?> params, RowMapper<T> rowMapper) {
        List<T> rows = namedJdbc.query(sql, params, rowMapper);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public int updateForTestOnlyOrReject(String sql, Map<String, ?> params) {
        return namedJdbc.update(sql, params);
    }

    public static String schemaOf(LoanType loanType) {
        if (loanType == LoanType.BUSINESS) {
            return "sn_business";
        }
        if (loanType == LoanType.GROUP) {
            return "sn_group";
        }
        throw new IllegalArgumentException("Unsupported loan type: " + loanType);
    }

    public static <ID> void forEachChunk(Collection<ID> ids, Consumer<List<ID>> consumer) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        List<ID> list = ids instanceof List<ID> l ? l : new ArrayList<>(ids);
        for (int i = 0; i < list.size(); i += CHUNK_SIZE) {
            consumer.accept(list.subList(i, Math.min(list.size(), i + CHUNK_SIZE)));
        }
    }
}
