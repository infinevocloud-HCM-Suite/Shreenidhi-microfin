package com.shreenidhi.microfin.business.migration;

import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.asString;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.toLocalDate;
import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.trimMax;

import com.shreenidhi.microfin.common.migration.MigrationJdbcSupport;
import com.shreenidhi.microfin.common.migration.MigrationValueHelper;

import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Copies the non-money records that hang off a migrated loan: the T-54 disbursement row and the T-36 agent
 * assignments (T-45 rules 16, 20). Runs inside the loan's transaction; no ledger table is touched here.
 */
@Component
@Profile("migration")
@RequiredArgsConstructor
class BusinessLoanLinkCopier {

    private final JdbcTemplate jdbc;
    private final MigrationJdbcSupport support;

    void copyDisbursementAndAssignments(
        Long runId,
        long legacyAppId,
        Long targetAppId,
        Long loanId,
        BigDecimal principal,
        LocalDate disbursedOn,
        List<Map<String, Object>> disbRows,
        PaymentMode disbMode,
        Map<Long, Long> userMapByLegacyId,
        Map<String, Long> userMapByCode
    ) {
        String legacyKey = "APP-" + legacyAppId;
        for (int i = 0; i < Math.max(0, disbRows.size() - 1); i++) {
            support.recordDiff(runId, "BUSINESS", "DISBURSEMENT_EXTRA", legacyKey,
                "disb_row", "DISB-" + disbRows.get(i).get("id"), "IGNORED", "SUPERSEDED_BY_LATEST");
        }
        Integer disbExists = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_business.disbursement WHERE application_id = ?", Integer.class, targetAppId);
        if (disbExists != null && disbExists == 0) {
            Map<String, Object> disb = disbRows.isEmpty() ? null : disbRows.get(disbRows.size() - 1);
            Long collectorId = support.resolveStaffOrList(runId, "BUSINESS", legacyKey, "disbursement_agent",
                disb != null ? asString(disb.get("collection_agent_user_id")) : null,
                disb != null && disb.get("agent_id") != null ? String.valueOf(disb.get("agent_id")) : null,
                userMapByLegacyId, userMapByCode);
            String ref = disb != null ? trimMax(asString(disb.get("transaction_reference")), 80) : null;
            String migId = disb != null ? String.valueOf(disb.get("id")) : "APP-" + legacyAppId;
            jdbc.update(
                "INSERT INTO sn_business.disbursement "
                    + "(application_id, loan_id, disbursed_amount, disbursed_on, mode, reference, "
                    + "collection_agent_user_id, disbursed_by, migrated_from, created_at, created_by) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, NOW(3), ?)",
                targetAppId, loanId, principal, Date.valueOf(disbursedOn), disbMode.name(), ref,
                collectorId, SystemUser.ID, migId, SystemUser.ID
            );
        }

        Integer acaExists = jdbc.queryForObject(
            "SELECT COUNT(*) FROM sn_business.agent_loan_assignment WHERE loan_id = ?", Integer.class, loanId);
        if (acaExists != null && acaExists > 0) {
            return;
        }
        List<Map<String, Object>> acaRows = jdbc.queryForList(
            "SELECT id, agent_user_id, allocation_type, valid_from, valid_to, ended_at, end_reason, assigned_by, ended_by "
                + "FROM sn_legacy.agent_customer_assignments WHERE loan_application_id = ? ORDER BY id",
            legacyAppId);
        for (int i = 0; i < acaRows.size(); i++) {
            Map<String, Object> row = acaRows.get(i);
            String acaKey = "ACA-" + row.get("id");
            Long agentId = MigrationValueHelper.resolveStaffId(
                asString(row.get("agent_user_id")), null, userMapByLegacyId, userMapByCode);
            if (agentId == null) {
                support.recordDiff(runId, "BUSINESS", "AGENT_ASSIGN_SKIPPED", legacyKey,
                    "agent_user_id", acaKey, "SKIPPED", "MISSING_AGENT");
                continue;
            }
            LocalDate start = toLocalDate(row.get("valid_from"));
            if (start == null) {
                // Rule 9: a date is never guessed; the row is listed for the owner instead.
                support.recordDiff(runId, "BUSINESS", "AGENT_ASSIGN_SKIPPED", legacyKey,
                    "valid_from", acaKey, "SKIPPED", "ASSIGNMENT_DATE_MISSING");
                continue;
            }
            String kind = "TEMPORARY".equalsIgnoreCase(asString(row.get("allocation_type"))) ? "TEMPORARY" : "PERMANENT";
            LocalDate rawEnd = toLocalDate(row.get("ended_at"));
            if (rawEnd == null) {
                rawEnd = toLocalDate(row.get("valid_to"));
            }
            boolean forceClose = rawEnd == null && i < acaRows.size() - 1;
            LocalDate endDate = forceClose ? start : rawEnd;
            if (endDate != null && endDate.isBefore(start.minusDays(1))) {
                endDate = start.minusDays(1);
            }
            LocalDate plannedEnd = "TEMPORARY".equals(kind)
                ? (endDate != null && !endDate.isBefore(start) ? endDate : start)
                : null;
            boolean ended = rawEnd != null || forceClose;
            if (forceClose) {
                support.recordDiff(runId, "BUSINESS", "AGENT_ASSIGN_CLOSED", legacyKey,
                    "open_row", acaKey, "ENDED_MIGRATED", "MULTIPLE_OPEN_ASSIGNMENTS");
            }
            Long assignedBy = support.resolveStaffOrList(runId, "BUSINESS", legacyKey, "assigned_by",
                asString(row.get("assigned_by")), null, userMapByLegacyId, userMapByCode);
            Long endedBy = ended
                ? support.resolveStaffOrList(runId, "BUSINESS", legacyKey, "ended_by",
                    asString(row.get("ended_by")), null, userMapByLegacyId, userMapByCode)
                : null;
            String endReason = ended ? mapEndReason(asString(row.get("end_reason"))) : null;
            jdbc.update(
                "INSERT INTO sn_business.agent_loan_assignment "
                    + "(loan_id, agent_user_id, kind, start_date, end_date, planned_end_date, "
                    + "ended_at, ended_by, end_reason, migrated_from, created_at, created_by) "
                    + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW(3), ?)",
                loanId, agentId, kind, Date.valueOf(start),
                endDate != null ? Date.valueOf(endDate) : null,
                plannedEnd != null ? Date.valueOf(plannedEnd) : null,
                ended ? Timestamp.valueOf(endDate.atStartOfDay()) : null,
                ended ? endedBy : null,
                endReason, String.valueOf(row.get("id")),
                assignedBy
            );
        }
    }

    private static String mapEndReason(String raw) {
        if (raw == null || raw.isBlank()) {
            return "MIGRATED";
        }
        return switch (raw.trim().toUpperCase(Locale.ROOT)) {
            case "MOVED", "REMOVED", "REVERTED", "COVER_ENDED", "LOAN_CLOSED", "MIGRATED" -> raw.trim().toUpperCase(Locale.ROOT);
            default -> "MIGRATED";
        };
    }
}
