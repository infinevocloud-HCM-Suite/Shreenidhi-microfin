package com.shreenidhi.microfin.common.persistence;

import com.shreenidhi.microfin.common.reports.ReportDatasourceContext;
import com.zaxxer.hikari.HikariDataSource;
import org.springframework.jdbc.datasource.lookup.AbstractRoutingDataSource;

/** Routes JPA / JDBC connections between primary and read-only report pools via {@link ReportDatasourceContext}. */
public class ReportRoutingDataSource extends AbstractRoutingDataSource {

    public enum Target {
        PRIMARY,
        REPORT
    }

    private final HikariDataSource primaryPool;

    public ReportRoutingDataSource(HikariDataSource primaryPool) {
        this.primaryPool = primaryPool;
    }

    @Override
    protected Object determineCurrentLookupKey() {
        return ReportDatasourceContext.isReport() ? Target.REPORT : Target.PRIMARY;
    }

    /** Exposed so Spring Boot's {@code DataSourceBuilder.derivedFrom(primary)} (e.g. Flyway) can read the primary URL. */
    public String getUrl() {
        return primaryPool.getJdbcUrl();
    }

    public String getDriverClassName() {
        return primaryPool.getDriverClassName();
    }

    public String getUsername() {
        return primaryPool.getUsername();
    }

    public String getPassword() {
        return primaryPool.getPassword();
    }
}

