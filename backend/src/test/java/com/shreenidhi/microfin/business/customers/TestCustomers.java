package com.shreenidhi.microfin.business.customers;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;

/** Shared test helper to insert synthetic {@code sn_business.customer} rows for loan_account FK tests. */
public final class TestCustomers {

    private static final AtomicLong SEQ = new AtomicLong(1);

    private TestCustomers() {
    }

    public static long insert(JdbcTemplate jdbc, long branchId) {
        long n = SEQ.getAndIncrement();
        String customerNumber = String.format("B01/26-27/%05d", n);
        String aadhaar = String.format("2%011d", n);
        String pan = String.format("ABCDE%04dF", n % 10000);
        String phone = String.format("9%09d", n);
        Timestamp now = Timestamp.from(Instant.parse("2026-01-10T09:00:00Z"));

        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                "INSERT INTO sn_business.customer "
                    + "(customer_number, aadhaar_number, pan_number, name, gender, date_of_birth, marital_status, "
                    + "phone, address, district, state_id, pincode, branch_id, status, needs_review, created_at, created_by) "
                    + "VALUES (?, ?, ?, ?, 'MALE', '1990-01-15', 'MARRIED', ?, 'Test Address', 'Bengaluru', 1, '560001', ?, 'ACTIVE', 0, ?, 1)",
                Statement.RETURN_GENERATED_KEYS
            );
            ps.setString(1, customerNumber);
            ps.setString(2, aadhaar);
            ps.setString(3, pan);
            ps.setString(4, "Test Customer " + n);
            ps.setString(5, phone);
            ps.setLong(6, branchId);
            ps.setTimestamp(7, now);
            return ps;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }
}
