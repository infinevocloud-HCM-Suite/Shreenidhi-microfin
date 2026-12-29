package com.shreenidhi.microfin.common.persistence;

import com.shreenidhi.microfin.common.reports.OnReportDatasource;
import com.shreenidhi.microfin.common.reports.ReportDatasourceContext;
import com.zaxxer.hikari.HikariDataSource;
import java.net.URI;
import java.util.Map;
import javax.sql.DataSource;
import org.aopalliance.intercept.MethodInterceptor;
import org.springframework.aop.Advisor;
import org.springframework.aop.support.DefaultPointcutAdvisor;
import org.springframework.aop.support.annotation.AnnotationMatchingPointcut;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.jdbc.DataSourceBuilder;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.Ordered;

/**
 * Configures the primary datasource, optional read-only report pool ({@code REPORT_DB_*}),
 * {@link ReportRoutingDataSource}, {@code reportNamedJdbc}, and {@link OnReportDatasource} AOP advisor (T-26 rule 18).
 */
@Configuration
@EnableConfigurationProperties({ DataSourceProperties.class, ReportDatasourceProperties.class })
public class ReportDatasourceConfig implements DisposableBean {

    private HikariDataSource primaryPool;
    private HikariDataSource reportPool;

    @Bean("primaryPoolDataSource")
    public DataSource primaryPoolDataSource(
        ObjectProvider<JdbcConnectionDetails> connectionDetailsProvider,
        DataSourceProperties dataSourceProperties,
        @Value("${spring.datasource.hikari.maximum-pool-size:10}") int maxPoolSize
    ) {
        JdbcConnectionDetails details = connectionDetailsProvider.getIfAvailable();
        String driver = details != null ? details.getDriverClassName() : dataSourceProperties.determineDriverClassName();
        String url = details != null ? details.getJdbcUrl() : dataSourceProperties.determineUrl();
        String user = details != null ? details.getUsername() : dataSourceProperties.determineUsername();
        String pw = details != null ? details.getPassword() : dataSourceProperties.determinePassword();
        HikariDataSource ds = DataSourceBuilder.create()
            .type(HikariDataSource.class)
            .driverClassName(driver)
            .url(url)
            .username(user)
            .password(pw)
            .build();
        ds.setPoolName("sn-primary");
        if (maxPoolSize > 0) {
            ds.setMaximumPoolSize(maxPoolSize);
        }
        this.primaryPool = ds;
        return ds;
    }

    @Bean("reportPoolDataSource")
    public DataSource reportPoolDataSource(
        ObjectProvider<JdbcConnectionDetails> connectionDetailsProvider,
        DataSourceProperties dataSourceProperties,
        ReportDatasourceProperties reportProps,
        @Qualifier("primaryPoolDataSource") DataSource primary
    ) {
        if (reportProps.getHost() == null || reportProps.getHost().isBlank()) {
            return primary;
        }
        JdbcConnectionDetails details = connectionDetailsProvider.getIfAvailable();
        String driver = details != null ? details.getDriverClassName() : dataSourceProperties.determineDriverClassName();
        String primaryUrl = details != null ? details.getJdbcUrl() : dataSourceProperties.determineUrl();

        // T-26 rule 18: the report pool is read-only because it connects as its own user. Never fall back to
        // the primary (read-write) credentials when only the host is configured.
        String user = reportProps.getUser();
        String pw = reportProps.getPassword();
        if (user == null || user.isBlank() || pw == null || pw.isEmpty()) {
            throw new IllegalStateException(
                "REPORT_DB_USER and REPORT_DB_PASSWORD must be set when REPORT_DB_HOST is set");
        }

        HikariDataSource ds = new HikariDataSource();
        ds.setPoolName("sn-report");
        ds.setDriverClassName(driver);
        ds.setJdbcUrl(buildReportJdbcUrl(reportProps.getHost().trim(), primaryUrl));
        ds.setUsername(user.trim());
        ds.setPassword(pw);
        ds.setReadOnly(true);
        ds.setMaximumPoolSize(5);
        this.reportPool = ds;
        return ds;
    }

    @Bean
    @Primary
    public DataSource dataSource(
        @Qualifier("primaryPoolDataSource") DataSource primary,
        @Qualifier("reportPoolDataSource") DataSource report
    ) {
        ReportRoutingDataSource routing = new ReportRoutingDataSource((HikariDataSource) primary);
        routing.setTargetDataSources(Map.of(
            ReportRoutingDataSource.Target.PRIMARY, primary,
            ReportRoutingDataSource.Target.REPORT, report));
        routing.setDefaultTargetDataSource(primary);
        routing.afterPropertiesSet();
        return routing;
    }

    @Bean
    public ReportSnapshotSupport reportSnapshotSupport(@Qualifier("reportPoolDataSource") DataSource report) {
        return new ReportSnapshotSupport(report);
    }

    @Bean
    public Advisor reportDatasourceAdvisor() {
        DefaultPointcutAdvisor advisor = new DefaultPointcutAdvisor(
            AnnotationMatchingPointcut.forMethodAnnotation(OnReportDatasource.class),
            (MethodInterceptor) invocation -> {
                try (ReportDatasourceContext.Scope ignored = ReportDatasourceContext.enter()) {
                    return invocation.proceed();
                }
            });
        advisor.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return advisor;
    }

    @Override
    public void destroy() {
        if (reportPool != null && !reportPool.isClosed()) {
            reportPool.close();
        }
        if (primaryPool != null && !primaryPool.isClosed()) {
            primaryPool.close();
        }
    }

    static String buildReportJdbcUrl(String reportHost, String primaryUrl) {
        if (reportHost.startsWith("jdbc:")) {
            return reportHost;
        }
        int defaultPort = 3306;
        String query = "serverTimezone=Asia/Kolkata";
        if (primaryUrl != null && primaryUrl.startsWith("jdbc:mysql://")) {
            String stripped = primaryUrl.substring("jdbc:".length());
            try {
                URI uri = URI.create(stripped);
                if (uri.getPort() > 0) {
                    defaultPort = uri.getPort();
                }
                if (uri.getRawQuery() != null && !uri.getRawQuery().isBlank()) {
                    query = uri.getRawQuery();
                }
            } catch (IllegalArgumentException ignored) {
                // fallback to default port & timezone query
            }
        }
        String hostPort = reportHost.contains(":") ? reportHost : reportHost + ":" + defaultPort;
        return "jdbc:mysql://" + hostPort + "/sn_core?" + query;
    }
}
