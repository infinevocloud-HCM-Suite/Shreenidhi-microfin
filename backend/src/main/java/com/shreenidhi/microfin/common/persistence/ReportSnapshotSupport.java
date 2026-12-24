package com.shreenidhi.microfin.common.persistence;

import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Isolated read-only JDBC + snapshot transaction helper backed by {@code reportPoolDataSource}.
 * Intentionally does NOT implement {@code TransactionOperations} so Spring Boot's primary JPA
 * {@code TransactionTemplate} auto-configuration stays active for application services.
 */
public class ReportSnapshotSupport {

    private final NamedParameterJdbcTemplate namedJdbc;
    private final TransactionTemplate snapshotTx;

    public ReportSnapshotSupport(DataSource reportDataSource) {
        this.namedJdbc = new NamedParameterJdbcTemplate(reportDataSource);
        DataSourceTransactionManager tm = new DataSourceTransactionManager(reportDataSource);
        TransactionTemplate tt = new TransactionTemplate(tm);
        tt.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tt.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        tt.setReadOnly(true);
        tt.setTimeout(30);
        this.snapshotTx = tt;
    }

    public <T> T inSnapshot(Supplier<T> work) {
        return snapshotTx.execute(status -> work.get());
    }

    public <T> List<T> query(String sql, Map<String, ?> params, RowMapper<T> rowMapper) {
        return namedJdbc.query(sql, params, rowMapper);
    }

    public int update(String sql, Map<String, ?> params) {
        return namedJdbc.update(sql, params);
    }
}

