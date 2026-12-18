package com.shreenidhi.microfin.ledger.posting;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.ledger.LedgerRepositorySet;
import com.shreenidhi.microfin.ledger.domain.LoanReceiptBase;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Resolves non-cash payment references for re-use when every prior receipt holding the reference
 * (or a {@code <ref>/<n>} suffix of it) has been reversed (T-38 rule 23).
 */
@Component
public class ReferenceResolver {

    private static final int MAX_REFERENCE_LENGTH = 50;

    /**
     * Returns {@code ref} if unused, or {@code <ref>/<n>} (smallest free {@code n >= 2}) if all existing
     * holders are reversed. Throws {@link PostingException} if any holder is live or {@code <ref>/<n>}
     * exceeds 50 characters.
     */
    public String resolve(LedgerRepositorySet repos, PaymentMode mode, String ref) {
        if (mode == PaymentMode.CASH || ref == null || ref.isBlank()) {
            return ref;
        }
        String refPrefixPattern = escapeLike(ref) + "/%";
        List<? extends LoanReceiptBase> candidates = repos.receipts()
            .findByModeAndReferenceOrSuffix(mode, ref, refPrefixPattern).stream()
            .filter(r -> isExactOrNumericSuffix(r.getReference(), ref))
            .toList();
        if (candidates.isEmpty()) {
            return ref;
        }

        List<Long> candidateIds = candidates.stream().map(LoanReceiptBase::getId).toList();
        Set<Long> reversedIds = new HashSet<>(repos.receipts().findReversedReceiptIds(candidateIds));

        for (LoanReceiptBase holder : candidates) {
            if (!reversedIds.contains(holder.getId())) {
                throw new ConflictException(
                    "REFERENCE_ALREADY_USED",
                    "Payment reference has already been used for this mode");
            }
        }

        Set<String> takenRefs = new HashSet<>();
        for (LoanReceiptBase holder : candidates) {
            if (holder.getReference() != null) {
                takenRefs.add(holder.getReference().toLowerCase(Locale.ROOT));
            }
        }
        if (!takenRefs.contains(ref.toLowerCase(Locale.ROOT))) {
            return ref;
        }

        int suffix = 2;
        while (true) {
            String candidate = ref + "/" + suffix;
            if (candidate.length() > MAX_REFERENCE_LENGTH) {
                throw new PostingException("VALIDATION_FAILED", "reference too long to re-use");
            }
            if (!takenRefs.contains(candidate.toLowerCase(Locale.ROOT))) {
                return candidate;
            }
            suffix++;
        }
    }

    /** Returns true if {@code storedRef} equals {@code baseRef} or {@code baseRef + "/" + positiveInt}. */
    public static boolean matchesBaseOrSuffix(String storedRef, String baseRef) {
        if (storedRef == null || baseRef == null) {
            return false;
        }
        return isExactOrNumericSuffix(storedRef, baseRef);
    }

    private static String escapeLike(String value) {
        return value
            .replace("!", "!!")
            .replace("%", "!%")
            .replace("_", "!_");
    }

    private static boolean isExactOrNumericSuffix(String storedRef, String baseRef) {
        if (storedRef == null) {
            return false;
        }
        String lowerStored = storedRef.toLowerCase(Locale.ROOT);
        String lowerBase = baseRef.toLowerCase(Locale.ROOT);
        if (lowerStored.equals(lowerBase)) {
            return true;
        }
        String prefix = lowerBase + "/";
        if (!lowerStored.startsWith(prefix)) {
            return false;
        }
        String tail = lowerStored.substring(prefix.length());
        if (tail.isEmpty()) {
            return false;
        }
        for (int i = 0; i < tail.length(); i++) {
            if (!Character.isDigit(tail.charAt(i))) {
                return false;
            }
        }
        return true;
    }
}
