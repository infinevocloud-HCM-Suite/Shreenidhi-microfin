package com.shreenidhi.microfin.core.notify;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/** Renders concise English ({@code en}) and Kannada ({@code kn}) receipt confirmation messages (T-48). */
public final class ReceiptMessageTemplate {

    public static final String TEMPLATE_RECEIPT_POSTED = "receipt-posted";
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd-MM-yyyy");

    private ReceiptMessageTemplate() {
    }

    public static String normalizeLanguage(String language) {
        if (language != null && "kn".equalsIgnoreCase(language.trim())) {
            return "kn";
        }
        return "en";
    }

    public static String formatDate(LocalDate date) {
        return date == null ? "" : DATE_FMT.format(date);
    }

    /** Formats a BigDecimal with Indian grouping (e.g. {@code 1,00,000.00} or {@code 1,250.50}). */
    public static String formatIndianAmount(BigDecimal value) {
        if (value == null) {
            return "0.00";
        }
        BigDecimal scaled = value.setScale(2, RoundingMode.HALF_UP);
        boolean negative = scaled.signum() < 0;
        BigDecimal abs = scaled.abs();
        String[] parts = abs.toPlainString().split("\\.");
        String intPart = groupIndian(parts[0]);
        String fracPart = parts.length > 1 ? parts[1] : "00";
        return (negative ? "-" : "") + intPart + "." + fracPart;
    }

    public static String render(
        String language,
        String companyName,
        String branchName,
        String receiptNumber,
        String loanNumber,
        String receiptDate,
        String amount,
        String modeLabel,
        String outstandingAfter,
        boolean settlement
    ) {
        String lang = normalizeLanguage(language);
        String company = safe(companyName, "Shreenidhi Finance");
        String branch = safe(branchName, "");
        String branchPart = branch.isEmpty() ? "" : " (" + branch + ")";
        if ("kn".equals(lang)) {
            String note = settlement ? " ಸಾಲ ತೀರುವಳಿ ಪೂರ್ಣ." : "";
            return company + branchPart + ": ರಶೀದಿ " + safe(receiptNumber, "-")
                + " | ₹" + safe(amount, "0.00") + " (" + safe(modeLabel, "-") + ")"
                + " | ದಿನಾಂಕ " + safe(receiptDate, "-")
                + " | ಸಾಲ " + safe(loanNumber, "-")
                + " | ಬಾಕಿ ₹" + safe(outstandingAfter, "0.00") + "." + note;
        }
        String note = settlement ? " Loan settled." : "";
        return company + branchPart + ": Receipt " + safe(receiptNumber, "-")
            + " | Rs." + safe(amount, "0.00") + " (" + safe(modeLabel, "-") + ")"
            + " on " + safe(receiptDate, "-")
            + " | Loan " + safe(loanNumber, "-")
            + " | Balance Rs." + safe(outstandingAfter, "0.00") + "." + note;
    }

    private static String groupIndian(String digits) {
        int len = digits.length();
        if (len <= 3) {
            return digits;
        }
        String last3 = digits.substring(len - 3);
        String rest = digits.substring(0, len - 3);
        StringBuilder sb = new StringBuilder();
        int rLen = rest.length();
        for (int i = 0; i < rLen; i++) {
            sb.append(rest.charAt(i));
            int remaining = rLen - 1 - i;
            if (remaining > 0 && remaining % 2 == 0) {
                sb.append(',');
            }
        }
        return sb.append(',').append(last3).toString();
    }

    private static String safe(String val, String fallback) {
        return (val == null || val.isBlank()) ? fallback : val.trim();
    }
}
