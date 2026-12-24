package com.shreenidhi.microfin.reports.query;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.persistence.ReportSnapshotSupport;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Component;

/**
 * Sole read-only JDBC gateway for {@code reports.query} (T-26 rule 18).
 * Runs every report inside a single {@code REPEATABLE READ}, read-only snapshot transaction (30s timeout)
 * over the {@code sn-report} pool (falling back to primary when {@code REPORT_DB_HOST} is blank).
 */
@Component
public class ReportJdbc {

    public static final int MAX_EXPORT_ROWS = 5_000;
    public static final int CHUNK_SIZE = 500;

    private final ReportSnapshotSupport snapshotSupport;

    public ReportJdbc(ReportSnapshotSupport snapshotSupport) {
        this.snapshotSupport = snapshotSupport;
    }

    public <T> T inSnapshot(Supplier<T> work) {
        return snapshotSupport.inSnapshot(work);
    }

    public <T> List<T> query(String sql, Map<String, ?> params, RowMapper<T> rowMapper) {
        return snapshotSupport.query(sql, params, rowMapper);
    }

    public <T> T queryForObject(String sql, Map<String, ?> params, RowMapper<T> rowMapper) {
        List<T> rows = snapshotSupport.query(sql, params, rowMapper);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public int updateForTestOnlyOrReject(String sql, Map<String, ?> params) {
        return snapshotSupport.update(sql, params);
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

