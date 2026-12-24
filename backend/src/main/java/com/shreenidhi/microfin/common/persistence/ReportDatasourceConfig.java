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
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.jdbc.DataSourceBuilder;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.Ordered;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Configures the primary datasource, optional read-only report pool ({@code REPORT_DB_*}),
 * {@link ReportRoutingDataSource}, {@code reportNamedJdbc}, and {@link OnReportDatasource} AOP advisor (T-26 rule 18).
 */
@Configuration
@EnableConfigurationProperties({ DataSourceProperties.class, ReportDatasourceProperties.class })
public class ReportDatasourceConfig implements DisposableBean {

    private HikariDataSource primaryPool;
    private HikariDataSource reportPool;

    @Bean
    @ConditionalOnMissingBean(JdbcConnectionDetails.class)
    public JdbcConnectionDetails propertiesJdbcConnectionDetails(DataSourceProperties properties) {
        return new JdbcConnectionDetails() {
            @Override
            public String getUsername() {
                return properties.determineUsername();
            }

            @Override
            public String getPassword() {
                return properties.determinePassword();
            }

            @Override
            public String getJdbcUrl() {
                return properties.determineUrl();
            }

            @Override
            public String getDriverClassName() {
                return properties.determineDriverClassName();
            }
        };
    }

    @Bean("primaryPoolDataSource")
    public DataSource primaryPoolDataSource(
        JdbcConnectionDetails connectionDetails,
        @Value("${spring.datasource.hikari.maximum-pool-size:10}") int maxPoolSize
    ) {
        HikariDataSource ds = DataSourceBuilder.create()
            .type(HikariDataSource.class)
            .driverClassName(connectionDetails.getDriverClassName())
            .url(connectionDetails.getJdbcUrl())
            .username(connectionDetails.getUsername())
            .password(connectionDetails.getPassword())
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
        JdbcConnectionDetails connectionDetails,
        ReportDatasourceProperties reportProps,
        @Qualifier("primaryPoolDataSource") DataSource primary
    ) {
        if (reportProps.getHost() == null || reportProps.getHost().isBlank()) {
            return primary;
        }
        HikariDataSource ds = new HikariDataSource();
        ds.setPoolName("sn-report");
        ds.setDriverClassName(connectionDetails.getDriverClassName());
        ds.setJdbcUrl(buildReportJdbcUrl(reportProps.getHost().trim(), connectionDetails.getJdbcUrl()));
        String user = reportProps.getUser() != null && !reportProps.getUser().isBlank()
            ? reportProps.getUser().trim()
            : connectionDetails.getUsername();
        String pw = reportProps.getPassword() != null && !reportProps.getPassword().isEmpty()
            ? reportProps.getPassword()
            : connectionDetails.getPassword();
        ds.setUsername(user);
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
        ReportRoutingDataSource routing = new ReportRoutingDataSource();
        routing.setTargetDataSources(Map.of(
            ReportRoutingDataSource.Target.PRIMARY, primary,
            ReportRoutingDataSource.Target.REPORT, report));
        routing.setDefaultTargetDataSource(primary);
        routing.afterPropertiesSet();
        return routing;
    }

    @Bean("reportNamedJdbc")
    public NamedParameterJdbcTemplate reportNamedJdbc(@Qualifier("reportPoolDataSource") DataSource report) {
        return new NamedParameterJdbcTemplate(report);
    }

    @Bean("reportTxTemplate")
    public TransactionTemplate reportTxTemplate(@Qualifier("reportPoolDataSource") DataSource report) {
        DataSourceTransactionManager tm = new DataSourceTransactionManager(report);
        TransactionTemplate tt = new TransactionTemplate(tm);
        tt.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tt.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        tt.setReadOnly(true);
        tt.setTimeout(30);
        return tt;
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
