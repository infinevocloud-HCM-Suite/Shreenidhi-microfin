package com.shreenidhi.microfin.business.applications;

import com.shreenidhi.microfin.business.applications.api.ApplicationFileSource;
import com.shreenidhi.microfin.business.applications.api.DocumentCheckInput;
import com.shreenidhi.microfin.business.applications.domain.ApplicationFile;
import com.shreenidhi.microfin.business.applications.domain.DocCheckResult;
import com.shreenidhi.microfin.business.applications.domain.Guarantor;
import com.shreenidhi.microfin.business.customers.api.CustomerFileSummary;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.core.products.ProductCatalog.DocumentRequirement;
import com.shreenidhi.microfin.core.products.api.DocumentAppliesTo;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.stereotype.Component;

/**
 * Evaluates document checks against the product's {@code APPLY} checklist (T-52 rule 3).
 */
@Component
public class DocumentChecklistEvaluator {

    public record FileKey(ApplicationFileSource source, Long fileId) {
    }

    public void evaluateForApproval(
        List<DocumentRequirement> requirements,
        List<CustomerFileSummary> activeCustomerFiles,
        List<ApplicationFile> activeApplicationFiles,
        List<Guarantor> activeGuarantors,
        List<DocumentCheckInput> checks
    ) {
        List<DocumentCheckInput> safeChecks = checks == null ? List.of() : checks;
        Set<FileKey> okKeys = new HashSet<>();
        for (DocumentCheckInput check : safeChecks) {
            if (check.result() != DocCheckResult.OK) {
                throw new RuleViolationException(
                    "DOCUMENT_CHECK_NOT_OK",
                    "All document checks must be OK when approving (found " + check.result()
                        + " for " + check.fileSource() + " #" + check.fileId() + ")");
            }
            okKeys.add(new FileKey(check.fileSource(), check.fileId()));
        }

        List<String> missing = new ArrayList<>();
        for (DocumentRequirement req : requirements) {
            if (!req.mandatory()) {
                continue;
            }
            String docType = req.documentType().toUpperCase(Locale.ROOT);
            if (req.appliesTo() == DocumentAppliesTo.APPLICANT) {
                boolean covered = activeCustomerFiles.stream()
                    .anyMatch(f -> docType.equalsIgnoreCase(f.fileType())
                        && okKeys.contains(new FileKey(ApplicationFileSource.CUSTOMER_FILE, f.id())));
                if (!covered) {
                    missing.add("APPLICANT:" + docType);
                }
            } else if (req.appliesTo() == DocumentAppliesTo.GUARANTOR) {
                for (Guarantor g : activeGuarantors) {
                    boolean covered = activeApplicationFiles.stream()
                        .anyMatch(f -> f.getAppliesTo() == DocumentAppliesTo.GUARANTOR
                            && g.getId().equals(f.getGuarantorId())
                            && docType.equalsIgnoreCase(f.getFileType())
                            && okKeys.contains(new FileKey(ApplicationFileSource.APPLICATION_FILE, f.getId())));
                    if (!covered) {
                        missing.add("GUARANTOR_" + g.getSeqNo() + ":" + docType);
                    }
                }
            }
        }

        if (!missing.isEmpty()) {
            throw new RuleViolationException(
                "MANDATORY_DOCUMENTS_MISSING",
                "Missing mandatory documents: " + String.join(", ", missing));
        }
    }
}
