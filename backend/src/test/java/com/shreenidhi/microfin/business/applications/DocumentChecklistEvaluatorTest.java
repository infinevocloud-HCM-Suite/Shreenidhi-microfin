package com.shreenidhi.microfin.business.applications;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.business.applications.api.ApplicationFileSource;
import com.shreenidhi.microfin.business.applications.api.DocumentCheckInput;
import com.shreenidhi.microfin.business.applications.domain.ApplicationFile;
import com.shreenidhi.microfin.business.applications.domain.DocCheckResult;
import com.shreenidhi.microfin.business.applications.domain.Guarantor;
import com.shreenidhi.microfin.business.customers.api.CustomerFileSummary;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.core.products.ProductCatalog.DocumentRequirement;
import com.shreenidhi.microfin.core.products.api.DocumentAppliesTo;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link DocumentChecklistEvaluator} (T-52 U1). */
class DocumentChecklistEvaluatorTest {

    private final DocumentChecklistEvaluator evaluator = new DocumentChecklistEvaluator();

    @Test // U1
    void evaluatesMandatoryApplicantAndPerGuarantorCoverage() {
        List<DocumentRequirement> reqs = List.of(
            new DocumentRequirement("APPLY", "AADHAAR", DocumentAppliesTo.APPLICANT, true),
            new DocumentRequirement("APPLY", "AADHAAR", DocumentAppliesTo.GUARANTOR, true),
            new DocumentRequirement("APPLY", "OTHER", DocumentAppliesTo.APPLICANT, false)
        );
        List<CustomerFileSummary> custFiles = List.of(
            new CustomerFileSummary(101L, "AADHAAR", "Aadhaar", "a.pdf", "application/pdf", 100L,
                LocalDateTime.of(2026, 12, 22, 10, 0), "Staff")
        );
        Guarantor g1 = guarantor(11L, 1);
        Guarantor g2 = guarantor(12L, 2);
        ApplicationFile g1File = appFile(201L, 11L, "AADHAAR");
        ApplicationFile g2File = appFile(202L, 12L, "AADHAAR");

        // Satisfied when applicant + both guarantors have OK checks
        assertThatCode(() -> evaluator.evaluateForApproval(
            reqs,
            custFiles,
            List.of(g1File, g2File),
            List.of(g1, g2),
            List.of(
                new DocumentCheckInput(ApplicationFileSource.CUSTOMER_FILE, 101L, DocCheckResult.OK, null),
                new DocumentCheckInput(ApplicationFileSource.APPLICATION_FILE, 201L, DocCheckResult.OK, null),
                new DocumentCheckInput(ApplicationFileSource.APPLICATION_FILE, 202L, DocCheckResult.OK, null)
            )))
            .doesNotThrowAnyException();

        // Empty checks -> missing
        assertThatThrownBy(() -> evaluator.evaluateForApproval(
            reqs, custFiles, List.of(g1File, g2File), List.of(g1, g2), List.of()))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("MANDATORY_DOCUMENTS_MISSING");

        // Guarantor 2 lacks AADHAAR -> missing names GUARANTOR_2
        assertThatThrownBy(() -> evaluator.evaluateForApproval(
            reqs,
            custFiles,
            List.of(g1File),
            List.of(g1, g2),
            List.of(
                new DocumentCheckInput(ApplicationFileSource.CUSTOMER_FILE, 101L, DocCheckResult.OK, null),
                new DocumentCheckInput(ApplicationFileSource.APPLICATION_FILE, 201L, DocCheckResult.OK, null)
            )))
            .isInstanceOf(RuleViolationException.class)
            .satisfies(ex -> {
                RuleViolationException rv = (RuleViolationException) ex;
                org.assertj.core.api.Assertions.assertThat(rv.getCode()).isEqualTo("MANDATORY_DOCUMENTS_MISSING");
                org.assertj.core.api.Assertions.assertThat(rv.getMessage()).contains("GUARANTOR_2:AADHAAR");
            });

        // One REJECTED check -> DOCUMENT_CHECK_NOT_OK
        assertThatThrownBy(() -> evaluator.evaluateForApproval(
            reqs,
            custFiles,
            List.of(g1File, g2File),
            List.of(g1, g2),
            List.of(
                new DocumentCheckInput(ApplicationFileSource.CUSTOMER_FILE, 101L, DocCheckResult.OK, null),
                new DocumentCheckInput(ApplicationFileSource.APPLICATION_FILE, 201L, DocCheckResult.REJECTED, "Blurry"),
                new DocumentCheckInput(ApplicationFileSource.APPLICATION_FILE, 202L, DocCheckResult.OK, null)
            )))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("DOCUMENT_CHECK_NOT_OK");
    }

    private static Guarantor guarantor(long id, int seqNo) {
        Guarantor g = new Guarantor();
        g.setId(id);
        g.setSeqNo(seqNo);
        g.setActive(true);
        return g;
    }

    private static ApplicationFile appFile(long id, long guarantorId, String fileType) {
        ApplicationFile f = new ApplicationFile();
        f.setId(id);
        f.setGuarantorId(guarantorId);
        f.setAppliesTo(DocumentAppliesTo.GUARANTOR);
        f.setFileType(fileType);
        f.setActive(true);
        return f;
    }
}
