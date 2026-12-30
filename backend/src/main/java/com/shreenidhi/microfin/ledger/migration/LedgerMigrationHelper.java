package com.shreenidhi.microfin.ledger.migration;

import static com.shreenidhi.microfin.common.migration.MigrationValueHelper.trimMax;

import com.shreenidhi.microfin.common.migration.MigrationValueHelper;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.posting.PostingException;
import java.util.Locale;
import java.util.Set;

/**
 * Ledger-aware migration helpers shared between business and group replay runners without
 * introducing a {@code common -> ledger} package cycle (T-14 §2 rule 2).
 */
public final class LedgerMigrationHelper {

    private LedgerMigrationHelper() {
    }

    public static PaymentMode normalizePaymentMode(String raw) {
        if (raw == null || raw.isBlank()) {
            return PaymentMode.CASH;
        }
        String norm = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        if (norm.contains("UPI") || norm.contains("ONLINE") || norm.contains("GPAY") || norm.contains("PHONEPE")) {
            return PaymentMode.UPI;
        }
        if (norm.contains("BANK") || norm.contains("NEFT") || norm.contains("RTGS") || norm.contains("IMPS")
            || norm.contains("TRANSFER")) {
            return PaymentMode.BANK_TRANSFER;
        }
        if (norm.contains("CHEQUE") || norm.contains("CHECK")) {
            return PaymentMode.CHEQUE;
        }
        if (norm.contains("CARD") || norm.contains("POS")) {
            return PaymentMode.BANK_TRANSFER;
        }
        return PaymentMode.CASH;
    }

    public static String resolveReceiptRef(
        PaymentMode mode,
        String rawRef,
        long id,
        Set<String> committedRefs,
        Set<String> pendingRefs
    ) {
        if (mode == PaymentMode.CASH) {
            return null;
        }
        String candidate = trimMax(rawRef, 50);
        if (candidate == null
            || committedRefs.contains(mode + "|" + candidate)
            || pendingRefs.contains(mode + "|" + candidate)) {
            candidate = "MIG-" + id;
        }
        pendingRefs.add(mode + "|" + candidate);
        return candidate;
    }

    public static String safeErrorCode(Throwable ex) {
        if (ex instanceof PostingException pe && pe.getCode() != null) {
            return pe.getCode();
        }
        return MigrationValueHelper.safeErrorCode(ex);
    }
}
