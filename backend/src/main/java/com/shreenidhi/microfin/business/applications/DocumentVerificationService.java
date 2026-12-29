package com.shreenidhi.microfin.business.applications;

import com.shreenidhi.microfin.business.applications.DocumentChecklistEvaluator.FileKey;
import com.shreenidhi.microfin.business.applications.api.ApplicationFileSource;
import com.shreenidhi.microfin.business.applications.api.BusinessApplicationDetail;
import com.shreenidhi.microfin.business.applications.api.DocumentCheckInput;
import com.shreenidhi.microfin.business.applications.api.DocumentVerifyRequest;
import com.shreenidhi.microfin.business.applications.domain.ApplicationFile;
import com.shreenidhi.microfin.business.applications.domain.ApplicationFileRepository;
import com.shreenidhi.microfin.business.applications.domain.BusinessApplication;
import com.shreenidhi.microfin.business.applications.domain.DocVerificationResult;
import com.shreenidhi.microfin.business.applications.domain.DocumentCheck;
import com.shreenidhi.microfin.business.applications.domain.DocumentCheckRepository;
import com.shreenidhi.microfin.business.applications.domain.DocumentVerification;
import com.shreenidhi.microfin.business.applications.domain.DocumentVerificationRepository;
import com.shreenidhi.microfin.business.applications.domain.Guarantor;
import com.shreenidhi.microfin.business.customers.CustomerReadService;
import com.shreenidhi.microfin.business.customers.api.CustomerFileSummary;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.security.DataScopes;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.pipeline.ApplicationStatus;
import com.shreenidhi.microfin.core.pipeline.PipelinePermissions;
import com.shreenidhi.microfin.core.pipeline.StageEngine;
import com.shreenidhi.microfin.core.pipeline.StageRef;
import com.shreenidhi.microfin.core.pipeline.StageStatus;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.products.ProductCatalog.DocumentRequirement;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Business document verification stage service (T-52 rules 1–4).
 */
@Service
@RequiredArgsConstructor
public class DocumentVerificationService {

    private static final String STAGE_DOCUMENTS = "DOCUMENTS";
    private static final String STAGE_APPLY = "APPLY";
    private static final int MIN_REMARKS = 5;
    private static final int MAX_REMARKS = 500;
    private static final int MAX_CHECK_REMARKS = 300;

    private final BusinessApplicationReadService applicationReadService;
    private final BusinessApplicationQueryService queryService;
    private final ApplicationFileRepository applicationFileRepository;
    private final DocumentVerificationRepository verificationRepository;
    private final DocumentCheckRepository checkRepository;
    private final CustomerReadService customerReadService;
    private final ProductCatalog productCatalog;
    private final DocumentChecklistEvaluator checklistEvaluator;
    private final StageEngine stageEngine;
    private final Clock clock;

    @Transactional
    public BusinessApplicationDetail verify(Long applicationId, DocumentVerifyRequest req) {
        CurrentUser user = CurrentUsers.require();
        BusinessApplication app = applicationReadService.lock(applicationId);

        assertPermissionAndScope(user, app);
        assertOpenAndMatchingVersion(app, req);

        String normalizedRemarks = validateRemarks(req.result(), req.remarks());
        List<DocumentCheckInput> checks = req.checks() == null ? List.of() : req.checks();

        List<ApplicationFile> activeAppFiles = applicationFileRepository
            .findByApplicationIdAndActiveTrueOrderByUploadedAtDescIdDesc(applicationId);
        List<CustomerFileSummary> activeCustFiles = customerReadService.activeFilesOf(app.getCustomerId());
        validateChecks(checks, activeAppFiles, activeCustFiles);

        if (req.result() == DocVerificationResult.APPROVED) {
            List<Guarantor> activeGuarantors = applicationReadService.activeGuarantors(applicationId);
            List<DocumentRequirement> requirements = productCatalog.documentsFor(app.getProductId(), STAGE_APPLY);
            checklistEvaluator.evaluateForApproval(
                requirements, activeCustFiles, activeAppFiles, activeGuarantors, checks);

            if (!customerReadService.canApply(app.getCustomerId())) {
                throw new RuleViolationException(
                    "CUSTOMER_NOT_ACTIVE", "Customer is not active and cannot proceed");
            }
            for (Guarantor g : activeGuarantors) {
                if (customerReadService.isBlacklistedAadhaar(g.getAadhaarNumber())) {
                    throw new RuleViolationException(
                        "GUARANTOR_BLACKLISTED",
                        "Active guarantor #" + g.getSeqNo() + " is blacklisted");
                }
            }
        }

        LocalDate today = AppTime.today(clock);
        LocalDateTime now = AppTime.now(clock);
        int nextRound = verificationRepository.findMaxRoundNoByApplicationId(applicationId) + 1;

        DocumentVerification verification = new DocumentVerification();
        verification.setApplicationId(applicationId);
        verification.setRoundNo(nextRound);
        verification.setResult(req.result());
        verification.setRemarks(normalizedRemarks);
        verification.setVerifiedBy(user.userId());
        verification.setVerifiedOn(today);
        verification.setVerifiedAt(now);
        DocumentVerification savedVerification = verificationRepository.save(verification);

        if (!checks.isEmpty()) {
            List<DocumentCheck> checkEntities = new ArrayList<>(checks.size());
            for (DocumentCheckInput input : checks) {
                DocumentCheck check = new DocumentCheck();
                check.setVerificationId(savedVerification.getId());
                check.setFileSource(input.fileSource());
                check.setFileId(input.fileId());
                check.setResult(input.result());
                check.setRemarks(trimToNull(input.remarks()));
                checkEntities.add(check);
            }
            checkRepository.saveAllAndFlush(checkEntities);
        }

        StageRef ref = new StageRef(LoanType.BUSINESS, applicationId);
        switch (req.result()) {
            case APPROVED -> stageEngine.complete(ref, STAGE_DOCUMENTS, normalizedRemarks);
            case CORRECTION -> stageEngine.sendBack(ref, STAGE_DOCUMENTS, STAGE_APPLY, normalizedRemarks);
            case REJECTED -> stageEngine.reject(ref, STAGE_DOCUMENTS, normalizedRemarks);
        }

        return queryService.get(applicationId);
    }

    private static void assertPermissionAndScope(CurrentUser user, BusinessApplication app) {
        if (!user.hasAction(PipelinePermissions.PIPELINE_DOCUMENTS_ACT)) {
            throw new ForbiddenException("Missing permission: " + PipelinePermissions.PIPELINE_DOCUMENTS_ACT);
        }
        ScopeFilter scope = DataScopes.filter(PipelinePermissions.PIPELINE_DOCUMENTS_ACT);
        scope.assertBranch(app.getBranchId());
        if (scope.isOwn() && !user.userId().equals(app.getCreatedBy())) {
            throw new ForbiddenException("Access denied outside own scope");
        }
    }

    private static void assertOpenAndMatchingVersion(BusinessApplication app, DocumentVerifyRequest req) {
        if (app.getStatus() == ApplicationStatus.REJECTED || app.getStatus() == ApplicationStatus.DISBURSED) {
            throw new RuleViolationException(
                "APPLICATION_CLOSED", "Application is already closed with status " + app.getStatus());
        }
        if (!STAGE_DOCUMENTS.equals(app.getCurrentStage())
            || (app.getStageStatus() != StageStatus.PENDING && app.getStageStatus() != StageStatus.SENT_BACK)
            || app.getStatus() != ApplicationStatus.IN_PROGRESS) {
            throw new ConflictException("Application is not in DOCUMENTS stage ready for verification");
        }
        if (req.expectedStage() != null && !STAGE_DOCUMENTS.equals(req.expectedStage())) {
            throw new ConflictException("Expected stage does not match current stage DOCUMENTS");
        }
        if (!Objects.equals(req.version(), app.getVersion())) {
            throw new ConflictException("Application has been modified; reload and try again");
        }
    }

    private static String validateRemarks(DocVerificationResult result, String rawRemarks) {
        if (result == null) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("result", "VALIDATION_FAILED", "result is required")));
        }
        String trimmed = trimToNull(rawRemarks);
        if (result == DocVerificationResult.APPROVED) {
            if (trimmed != null && trimmed.length() > MAX_REMARKS) {
                throw new FieldValidationException(List.of(
                    new FieldValidationError("remarks", "VALIDATION_FAILED",
                        "remarks must be at most " + MAX_REMARKS + " characters")));
            }
            return trimmed;
        }
        if (trimmed == null || trimmed.length() < MIN_REMARKS || trimmed.length() > MAX_REMARKS) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("remarks", "VALIDATION_FAILED",
                    "remarks must be between " + MIN_REMARKS + " and " + MAX_REMARKS + " characters")));
        }
        return trimmed;
    }

    private static void validateChecks(
        List<DocumentCheckInput> checks,
        List<ApplicationFile> activeAppFiles,
        List<CustomerFileSummary> activeCustFiles
    ) {
        Set<Long> validAppFileIds = activeAppFiles.stream()
            .map(ApplicationFile::getId)
            .collect(Collectors.toSet());
        Set<Long> validCustFileIds = activeCustFiles.stream()
            .map(CustomerFileSummary::id)
            .collect(Collectors.toSet());

        Set<FileKey> seen = new HashSet<>();
        for (int i = 0; i < checks.size(); i++) {
            DocumentCheckInput c = checks.get(i);
            if (c.fileSource() == null || c.fileId() == null || c.result() == null) {
                throw new FieldValidationException(List.of(
                    new FieldValidationError("checks[" + i + "]", "VALIDATION_FAILED",
                        "fileSource, fileId, and result are required")));
            }
            String checkRemarks = trimToNull(c.remarks());
            if (checkRemarks != null && checkRemarks.length() > MAX_CHECK_REMARKS) {
                throw new FieldValidationException(List.of(
                    new FieldValidationError("checks[" + i + "].remarks", "VALIDATION_FAILED",
                        "check remarks must be at most " + MAX_CHECK_REMARKS + " characters")));
            }
            FileKey key = new FileKey(c.fileSource(), c.fileId());
            if (!seen.add(key)) {
                throw new FieldValidationException(List.of(
                    new FieldValidationError("checks[" + i + "]", "VALIDATION_FAILED",
                        "Duplicate check for " + c.fileSource() + " #" + c.fileId())));
            }
            boolean valid = switch (c.fileSource()) {
                case APPLICATION_FILE -> validAppFileIds.contains(c.fileId());
                case CUSTOMER_FILE -> validCustFileIds.contains(c.fileId());
            };
            if (!valid) {
                throw new RuleViolationException(
                    "DOCUMENT_CHECK_FILE_INVALID",
                    "File " + c.fileSource() + " #" + c.fileId() + " is not an active file of this application");
            }
        }
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
