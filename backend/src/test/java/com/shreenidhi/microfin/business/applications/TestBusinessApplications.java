package com.shreenidhi.microfin.business.applications;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;

/** Shared test helper to insert synthetic {@code sn_business.loan_application} rows for {@code loan_account} FK tests. */
public final class TestBusinessApplications {

    private static final AtomicLong SEQ = new AtomicLong(1);

    private TestBusinessApplications() {
    }

    public static long insert(JdbcTemplate jdbc, long customerId, long branchId) {
        return insert(jdbc, customerId, branchId, 1L);
    }

    public static long insert(JdbcTemplate jdbc, long customerId, long branchId, long productId) {
        long n = SEQ.getAndIncrement();
        String appNumber = String.format("B01/26-27/T%05d", n);
        Timestamp now = Timestamp.from(Instant.parse("2026-01-10T09:00:00Z"));

        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                "INSERT INTO sn_business.loan_application "
                    + "(application_number, customer_id, branch_id, product_id, requested_amount, sanctioned_amount, "
                    + "interest_rate, rate_basis, interest_method, repayment_frequency, tenure_months, "
                    + "terms_accepted, current_stage, stage_status, status, applied_on, created_at, created_by) "
                    + "VALUES (?, ?, ?, ?, 50000.00, 50000.00, 1.5000, 'MONTHLY', 'FLAT', 'DAILY', 12, "
                    + "1, 'DISBURSEMENT', 'DONE', 'DISBURSED', '2026-01-10', ?, 1)",
                Statement.RETURN_GENERATED_KEYS
            );
            ps.setString(1, appNumber);
            ps.setLong(2, customerId);
            ps.setLong(3, branchId);
            ps.setLong(4, productId);
            ps.setTimestamp(5, now);
            return ps;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }
}
