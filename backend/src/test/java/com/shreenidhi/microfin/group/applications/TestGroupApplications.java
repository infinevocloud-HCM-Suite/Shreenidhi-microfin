package com.shreenidhi.microfin.group.applications;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;

/** Shared test helper to insert synthetic {@code sn_group.member}, {@code centre}, and {@code member_loan_application} rows. */
public final class TestGroupApplications {

    private static final AtomicLong SEQ = new AtomicLong(1);
    private static final Timestamp NOW = Timestamp.from(Instant.parse("2026-01-10T09:00:00Z"));

    private TestGroupApplications() {
    }

    public static long insertMember(JdbcTemplate jdbc, long branchId) {
        long n = SEQ.getAndIncrement();
        String memberNumber = String.format("G01/26-27/M%05d", n);
        String aadhaar = String.format("8%011d", n);
        String phone = String.format("9%09d", n);
        String firstName = "Member" + n;

        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                "INSERT INTO sn_group.member "
                    + "(member_number, aadhaar_number, first_name, last_name, date_of_birth, phone, "
                    + "branch_id, status, created_at, created_by) "
                    + "VALUES (?, ?, ?, 'Synthetic', '1992-05-15', ?, ?, 'ACTIVE', ?, 1)",
                Statement.RETURN_GENERATED_KEYS
            );
            ps.setString(1, memberNumber);
            ps.setString(2, aadhaar);
            ps.setString(3, firstName);
            ps.setString(4, phone);
            ps.setLong(5, branchId);
            ps.setTimestamp(6, NOW);
            return ps;
        }, keyHolder);
        return keyHolder.getKey().longValue();
    }

    public static long insert(JdbcTemplate jdbc, long memberId, long branchId, long productId) {
        long n = SEQ.getAndIncrement();
        String centreNumber = String.format("G01/26-27/C%05d", n);
        String appNumber = String.format("G01/26-27/A%05d", n);

        KeyHolder centreKey = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                "INSERT INTO sn_group.centre "
                    + "(centre_number, name, branch_id, meeting_day, status, created_at, created_by) "
                    + "VALUES (?, ?, ?, 'MON', 'ACTIVE', ?, 1)",
                Statement.RETURN_GENERATED_KEYS
            );
            ps.setString(1, centreNumber);
            ps.setString(2, "Centre " + n);
            ps.setLong(3, branchId);
            ps.setTimestamp(4, NOW);
            return ps;
        }, centreKey);
        long centreId = centreKey.getKey().longValue();

        KeyHolder appKey = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                "INSERT INTO sn_group.member_loan_application "
                    + "(application_number, member_id, centre_id, branch_id, product_id, "
                    + "requested_amount, sanctioned_amount, interest_rate, rate_basis, interest_method, "
                    + "repayment_frequency, tenure_months, current_stage, stage_status, status, "
                    + "applied_on, created_at, created_by) "
                    + "VALUES (?, ?, ?, ?, ?, 25000.00, 25000.00, 1.5000, 'MONTHLY', 'FLAT', "
                    + "'WEEKLY', 12, 'DISBURSEMENT', 'DONE', 'DISBURSED', '2026-01-10', ?, 1)",
                Statement.RETURN_GENERATED_KEYS
            );
            ps.setString(1, appNumber);
            ps.setLong(2, memberId);
            ps.setLong(3, centreId);
            ps.setLong(4, branchId);
            ps.setLong(5, productId);
            ps.setTimestamp(6, NOW);
            return ps;
        }, appKey);
        return appKey.getKey().longValue();
    }
}
