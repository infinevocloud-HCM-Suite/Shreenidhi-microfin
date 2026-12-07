package com.shreenidhi.microfin.common.persistence;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import org.flywaydb.core.api.callback.Callback;
import org.flywaydb.core.api.callback.Context;
import org.flywaydb.core.api.callback.Event;
import org.springframework.stereotype.Component;

/**
 * Grants {@code UPDATE, DELETE} to {@code sn_app} on every non-immutable table after Flyway creates/updates tables,
 * leaving {@code sn_core.audit_log} and both schemas' {@code loan_charge}, {@code loan_receipt}, and
 * {@code loan_allocation} strictly append-only ({@code SELECT, INSERT}).
 */
@Component
public class AppGrantsFlywayCallback implements Callback {

    private static final int MYSQL_ERR_CANT_CREATE_USER_WITH_GRANT = 1410;

    private static final String MUTABLE_TABLES_SQL = """
        SELECT table_schema, table_name
        FROM information_schema.tables
        WHERE table_schema IN ('sn_core', 'sn_business', 'sn_group')
          AND table_type = 'BASE TABLE'
          AND NOT (table_schema = 'sn_core'     AND table_name IN ('audit_log', 'flyway_schema_history'))
          AND NOT (table_schema = 'sn_business' AND table_name IN ('loan_charge', 'loan_receipt', 'loan_allocation'))
          AND NOT (table_schema = 'sn_group'    AND table_name IN ('loan_charge', 'loan_receipt', 'loan_allocation'))
        ORDER BY table_schema, table_name
        """;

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
        Connection connection = context.getConnection();
        List<String[]> tables = new ArrayList<>();
        try (PreparedStatement ps = connection.prepareStatement(MUTABLE_TABLES_SQL);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                tables.add(new String[] { rs.getString(1), rs.getString(2) });
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to list mutable tables for sn_app grants", ex);
        }

        if (tables.isEmpty()) {
            return;
        }

        try (Statement stmt = connection.createStatement()) {
            for (String[] pair : tables) {
                String grant = "GRANT UPDATE, DELETE ON `" + pair[0] + "`.`" + pair[1] + "` TO 'sn_app'@'%'";
                try {
                    stmt.execute(grant);
                } catch (SQLException ex) {
                    if (ex.getErrorCode() == MYSQL_ERR_CANT_CREATE_USER_WITH_GRANT) {
                        // Tests that bypass 01-schemas.sql (e.g. JobRunLogCatalogValidationTest) do not create sn_app.
                        return;
                    }
                    throw ex;
                }
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Failed to apply sn_app mutable-table grants after migration", ex);
        }
    }

    @Override
    public String getCallbackName() {
        return "AppGrantsFlywayCallback";
    }
}
