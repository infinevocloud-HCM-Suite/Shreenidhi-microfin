package com.shreenidhi.microfin.common.persistence;

import com.shreenidhi.microfin.common.reports.ReportDatasourceContext;
import org.springframework.jdbc.datasource.lookup.AbstractRoutingDataSource;

/** Routes JPA / JDBC connections between primary and read-only report pools via {@link ReportDatasourceContext}. */
public class ReportRoutingDataSource extends AbstractRoutingDataSource {

    public enum Target {
        PRIMARY,
        REPORT
    }

    @Override
    protected Object determineCurrentLookupKey() {
        return ReportDatasourceContext.isReport() ? Target.REPORT : Target.PRIMARY;
    }
}

