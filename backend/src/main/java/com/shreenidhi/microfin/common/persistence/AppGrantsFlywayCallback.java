package com.shreenidhi.microfin.common.persistence;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.flywaydb.core.api.callback.Callback;
import org.flywaydb.core.api.callback.Context;
import org.flywaydb.core.api.callback.Event;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.stereotype.Component;

/**
 * Applies fail-closed, allowlist-based table privileges to the configured runtime application user right after
 * Flyway migrations execute ({@code architecture.md} §6a A2). Any unclassified table or missing app user fails startup.
 */
@Slf4j
@Component
public class AppGrantsFlywayCallback implements Callback {

    private static final Pattern SAFE_USER = Pattern.compile("^[A-Za-z0-9_.-]+$");
    private static final Pattern SAFE_HOST = Pattern.compile("^[A-Za-z0-9_.%-]+$");

    private static final Map<String, Set<String>> MUTABLE_TABLES = Map.of(
        "sn_core", Set.of(
            "job_run_log", "user_login", "users", "roles", "permission", "role_permission",
            "user_role", "user_branch", "refresh_token", "password_reset_token", "login_audit", "state", "region",
            "branch", "number_sequence", "stage", "notification_outbox",
            "loan_product", "loan_product_range", "penalty_rule", "penalty_slab", "product_document",
            "app_setting", "holiday", "financial_year", "lookup_type", "lookup_value",
            "menu_item", "role_phone_bar", "report_schedule"),
        "sn_business", Set.of("loan_account", "loan_installment", "cash_handover", "loan_status_history",
            "agent_loan_assignment", "customer", "customer_file", "receipt_reversal_request", "foreclosure",
            "loan_application", "guarantor", "guarantor_lock", "application_file",
            "processing_fee", "disbursement"),
        "sn_group", Set.of("loan_account", "loan_installment", "cash_handover", "loan_status_history",
            "receipt_reversal_request", "foreclosure",
            "member", "nominee", "member_file",
            "centre", "centre_agent", "centre_member", "centre_size_request",
            "member_loan_application", "loan_document", "processing_fee", "disbursement"));

    private static final Map<String, Set<String>> IMMUTABLE_TABLES = Map.of(
        "sn_core", Set.of("audit_log", "stage_event", "ledger_account", "report_download_log"),
        "sn_business", Set.of("loan_charge", "loan_receipt", "loan_allocation", "journal_entry", "journal_line",
            "document_verification", "document_check", "tele_verification", "shop_verification"),
        "sn_group", Set.of("loan_charge", "loan_receipt", "loan_allocation", "journal_entry", "journal_line",
            "tele_verification"));

    private static final String FLYWAY_HISTORY_SCHEMA = "sn_core";
    private static final String FLYWAY_HISTORY_TABLE = "flyway_schema_history";

    private static final String LIST_TABLES_SQL = """
        SELECT table_schema, table_name
        FROM information_schema.tables
        WHERE table_schema IN ('sn_core', 'sn_business', 'sn_group')
          AND table_type = 'BASE TABLE'
        ORDER BY table_schema, table_name
        """;

    private final Supplier<String> configuredUserSupplier;
    private final String appUserOverride;
    private final String granteeHost;
    private final boolean allowSameUser;

    @Autowired
    public AppGrantsFlywayCallback(
        ObjectProvider<JdbcConnectionDetails> jdbcConnectionDetailsProvider,
        DataSourceProperties dataSourceProperties,
        // T-30: the migration job's own datasource user is sn_migrate, so the serving user to grant
        // must be named explicitly there (application-migrate.yml). Blank = the runtime datasource user.
        @Value("${app.db.app-user:}") String appUserOverride,
        @Value("${app.db.grantee-host:%}") String granteeHost,
        @Value("${app.db.allow-same-user:false}") boolean allowSameUser) {
        this.configuredUserSupplier = () -> {
            JdbcConnectionDetails details = jdbcConnectionDetailsProvider.getIfAvailable();
            return details != null ? details.getUsername() : dataSourceProperties.determineUsername();
        };
        this.appUserOverride = appUserOverride;
        this.granteeHost = granteeHost;
        this.allowSameUser = allowSameUser;
    }

    public AppGrantsFlywayCallback(
        JdbcConnectionDetails jdbcConnectionDetails,
        String appUserOverride,
        String granteeHost,
        boolean allowSameUser) {
        this.configuredUserSupplier = () -> jdbcConnectionDetails != null ? jdbcConnectionDetails.getUsername() : null;
        this.appUserOverride = appUserOverride;
        this.granteeHost = granteeHost;
        this.allowSameUser = allowSameUser;
    }

    @Override
    public boolean supports(Event event, Context context) {
        return event == Event.AFTER_MIGRATE;
    }

    @Override
    public boolean canHandleInTransaction(Event event, Context context) {
        return false;
    }

    @Override
    public void handle(Event event, Context context) {
        String configuredUser = configuredUserSupplier.get();
        String appUser = (appUserOverride != null && !appUserOverride.isBlank())
            ? appUserOverride.trim()
            : configuredUser;
        if (appUser == null || appUser.isBlank() || !SAFE_USER.matcher(appUser).matches()) {
            throw new IllegalStateException("Configured datasource username is missing or invalid: " + appUser);
        }
        if (granteeHost == null || granteeHost.isBlank() || !SAFE_HOST.matcher(granteeHost).matches()) {
            throw new IllegalStateException("Configured grantee host is missing or invalid: " + granteeHost);
        }

        Connection connection = context.getConnection();
        String migrationUser = extractUserOnly(connection);
        if (appUser.equalsIgnoreCase(migrationUser)) {
            if (!allowSameUser) {
                throw new IllegalStateException("Runtime datasource user '" + appUser
                    + "' equals the Flyway migration user: the application would run with DDL rights and the"
                    + " money tables would not be immutable (architecture 6a A2). Use separate DB_USER and"
                    + " FLYWAY_USER, or set app.db.allow-same-user=true for a throwaway local database only.");
            }
            log.warn("app.db.allow-same-user=true: skipping per-table app grants because runtime user '{}' equals"
                + " migration user '{}' (local/dev only; money tables are NOT immutable)", appUser, migrationUser);
            return;
        }

        String grantee = "'" + appUser + "'@'" + granteeHost + "'";
        int mutableCount = 0;
        int immutableCount = 0;

        try (PreparedStatement ps = connection.prepareStatement(LIST_TABLES_SQL);
             ResultSet rs = ps.executeQuery();
             Statement stmt = connection.createStatement()) {
            while (rs.next()) {
                String schema = rs.getString(1);
                String table = rs.getString(2);

                if (FLYWAY_HISTORY_SCHEMA.equals(schema) && FLYWAY_HISTORY_TABLE.equals(table)) {
                    continue;
                }

                if (IMMUTABLE_TABLES.getOrDefault(schema, Set.of()).contains(table)) {
                    stmt.execute("GRANT SELECT, INSERT ON `" + schema + "`.`" + table + "` TO " + grantee);
                    immutableCount++;
                } else if (MUTABLE_TABLES.getOrDefault(schema, Set.of()).contains(table)) {
                    stmt.execute("GRANT SELECT, INSERT, UPDATE, DELETE ON `" + schema + "`.`" + table + "` TO " + grantee);
                    mutableCount++;
                } else {
                    log.error("Unclassified table {}.{} found during Flyway post-migrate grant assignment", schema, table);
                    throw new IllegalStateException(
                        "Unclassified table " + schema + "." + table
                            + " — add it to MUTABLE_TABLES or IMMUTABLE_TABLES in AppGrantsFlywayCallback");
                }
            }
        } catch (SQLException ex) {
            log.error("Failed to apply allowlisted table grants for {} (errorCode={}, sqlState={})",
                grantee, ex.getErrorCode(), ex.getSQLState(), ex);
            throw new IllegalStateException("Failed to apply allowlisted table grants for " + grantee, ex);
        }

        log.info("Applied allowlisted table grants for {} ({} mutable, {} immutable; {} excluded)",
            grantee, mutableCount, immutableCount, FLYWAY_HISTORY_TABLE);
    }

    private static String extractUserOnly(Connection connection) {
        try {
            String raw = connection.getMetaData().getUserName();
            if (raw == null) {
                return "";
            }
            int at = raw.indexOf('@');
            return at >= 0 ? raw.substring(0, at) : raw;
        } catch (SQLException ex) {
            log.warn("Unable to inspect migration connection username", ex);
            return "";
        }
    }

    @Override
    public String getCallbackName() {
        return "AppGrantsFlywayCallback";
    }
}
