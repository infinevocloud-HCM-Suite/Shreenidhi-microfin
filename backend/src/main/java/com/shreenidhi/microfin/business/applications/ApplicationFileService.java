package com.shreenidhi.microfin.business.applications;

import com.shreenidhi.microfin.business.applications.api.ApplicationFileSource;
import com.shreenidhi.microfin.business.applications.api.ApplicationFileView;
import com.shreenidhi.microfin.business.applications.domain.ApplicationFile;
import com.shreenidhi.microfin.business.applications.domain.ApplicationFileRepository;
import com.shreenidhi.microfin.business.applications.domain.BusinessApplication;
import com.shreenidhi.microfin.business.applications.domain.GuarantorRepository;
import com.shreenidhi.microfin.business.customers.CustomerFileService;
import com.shreenidhi.microfin.business.customers.api.CustomerFileResponse;
import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.files.FileCategory;
import com.shreenidhi.microfin.common.files.FileUploadService;
import com.shreenidhi.microfin.common.files.UploadedFile;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.security.DataScopes;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.files.FileLinks;
import com.shreenidhi.microfin.core.files.FileRef;
import com.shreenidhi.microfin.core.files.FileViewLink;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.pipeline.ApplicationStatus;
import com.shreenidhi.microfin.core.pipeline.PipelinePermissions;
import com.shreenidhi.microfin.core.products.api.DocumentAppliesTo;
import com.shreenidhi.microfin.core.settings.LookupService;
import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/** Stage-gated upload, removal, and viewing of business application files (spec §2 rules 16–17). */
@Service
@RequiredArgsConstructor
public class ApplicationFileService {

    private static final Set<String> GUARANTOR_FILE_TYPES = Set.of("AADHAAR", "SIGNATURE", "PHOTO", "OTHER");
    private static final Set<String> SHOP_FILE_TYPES = Set.of("SHOP_FRONT", "SHOP_INSIDE", "OTHER");
    private static final Set<String> DISBURSEMENT_FILE_TYPES = Set.of("DISBURSEMENT_PROOF", "OTHER");

    private final BusinessApplicationReadService applicationReadService;
    private final BusinessApplicationQueryService queryService;
    private final GuarantorRepository guarantorRepository;
    private final ApplicationFileRepository applicationFileRepository;
    private final CustomerFileService customerFileService;
    private final FileUploadService fileUploadService;
    private final FileLinks fileLinks;
    private final LookupService lookupService;
    private final StaffReadService staffReadService;
    private final AuditLogService auditLogService;
    private final Clock clock;

    @Transactional
    public ApplicationFileView upload(
        Long applicationId,
        DocumentAppliesTo appliesTo,
        String fileType,
        Long guarantorId,
        MultipartFile file
    ) {
        if (appliesTo == null) {
            throw new RuleViolationException("FILE_TYPE_NOT_ALLOWED_HERE", "appliesTo is required");
        }
        BusinessApplication app = applicationReadService.lock(applicationId);
        assertStageGate(app, appliesTo);

        String normalizedType = fileType == null ? "" : fileType.trim().toUpperCase(Locale.ROOT);
        if ("BUSINESS_PROOF_FILE".equals(normalizedType)) {
            normalizedType = "OTHER";
        }

        if (appliesTo == DocumentAppliesTo.APPLICANT) {
            CustomerFileResponse cf = customerFileService.uploadForApplication(
                app.getCustomerId(), normalizedType, file);
            return new ApplicationFileView(
                cf.id(),
                ApplicationFileSource.CUSTOMER_FILE,
                null,
                DocumentAppliesTo.APPLICANT,
                cf.fileType(),
                cf.fileTypeLabel(),
                cf.fileName(),
                cf.contentType(),
                cf.sizeBytes(),
                cf.uploadedAt(),
                cf.uploadedByName(),
                true,
                null,
                null
            );
        }

        validateApplicationFileType(appliesTo, normalizedType);
        if (appliesTo == DocumentAppliesTo.GUARANTOR) {
            if (guarantorId == null
                    || guarantorRepository.findByIdAndApplicationIdAndActiveTrue(guarantorId, applicationId).isEmpty()) {
                throw new RuleViolationException(
                    "FILE_TYPE_NOT_ALLOWED_HERE", "guarantorId must be an active guarantor of this application");
            }
        }
        if (applicationFileRepository.countByApplicationIdAndActiveTrue(applicationId) >= ApplicationRules.MAX_ACTIVE_FILES) {
            throw new RuleViolationException(
                "APPLICATION_FILE_LIMIT",
                "Application already has the maximum of " + ApplicationRules.MAX_ACTIVE_FILES + " active files");
        }

        UploadedFile uploaded = fileUploadService.store(FileCategory.LOAN_DOCUMENT, file);
        ApplicationFile entity = new ApplicationFile();
        entity.setApplicationId(applicationId);
        entity.setGuarantorId(appliesTo == DocumentAppliesTo.GUARANTOR ? guarantorId : null);
        entity.setAppliesTo(appliesTo);
        entity.setFileType(normalizedType);
        entity.setStorageKey(uploaded.stored().key());
        entity.setFileName(uploaded.fileName());
        entity.setContentType(uploaded.contentType());
        entity.setSizeBytes(uploaded.sizeBytes());
        entity.setOriginalSizeBytes(uploaded.originalSizeBytes());
        entity.setSha256(uploaded.stored().sha256());
        entity.setUploadedAt(AppTime.now(clock));
        entity.setActive(true);

        ApplicationFile saved = applicationFileRepository.saveAndFlush(entity);
        auditLogService.record(new AuditEvent(
            "sn_business",
            "application_file",
            saved.getId(),
            AuditAction.INSERT,
            null,
            Map.of(
                "applicationId", applicationId,
                "appliesTo", appliesTo.name(),
                "fileType", normalizedType,
                "fileName", saved.getFileName()
            ),
            null
        ));

        return toView(saved);
    }

    @Transactional
    public ApplicationFileView remove(Long applicationId, Long fileId, String rawReason) {
        BusinessApplication app = applicationReadService.lock(applicationId);
        ApplicationFile file = applicationFileRepository.findByIdAndApplicationId(fileId, applicationId)
            .orElseThrow(() -> new NotFoundException("ApplicationFile", fileId));
        assertStageGate(app, file.getAppliesTo());
        if (!file.isActive()) {
            throw new RuleViolationException("FILE_ALREADY_REMOVED", "File has already been removed");
        }

        String reason = rawReason == null ? "" : rawReason.trim();
        if (reason.length() < 5 || reason.length() > 200) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("reason", "REASON_LENGTH", "Reason must be between 5 and 200 characters")));
        }
        file.setActive(false);
        file.setRemovedAt(AppTime.now(clock));
        file.setRemovedBy(CurrentUsers.require().userId());
        file.setRemoveReason(reason);

        ApplicationFile saved = applicationFileRepository.saveAndFlush(file);
        auditLogService.record(new AuditEvent(
            "sn_business",
            "application_file",
            saved.getId(),
            AuditAction.UPDATE,
            Map.of("active", true),
            Map.of("active", false, "removeReason", reason),
            null
        ));
        return toView(saved);
    }

    @Transactional
    public FileViewLink link(Long applicationId, Long fileId, ApplicationFileSource source) {
        BusinessApplication app = queryService.loadInViewScope(applicationId);
        ApplicationFileSource effectiveSource = source == null ? ApplicationFileSource.APPLICATION_FILE : source;
        if (effectiveSource == ApplicationFileSource.CUSTOMER_FILE) {
            return customerFileService.linkForApplication(app.getCustomerId(), fileId);
        }
        ApplicationFile file = applicationFileRepository.findByIdAndApplicationId(fileId, applicationId)
            .orElseThrow(() -> new NotFoundException("ApplicationFile", fileId));
        if (!file.isActive()) {
            throw new NotFoundException("ApplicationFile", fileId);
        }
        return fileLinks.issue(new FileRef(
            "sn_business",
            "application_file",
            file.getId(),
            file.getStorageKey(),
            file.getFileName(),
            file.getContentType()
        ));
    }

    private void assertStageGate(BusinessApplication app, DocumentAppliesTo appliesTo) {
        if (app.getStatus() != ApplicationStatus.IN_PROGRESS
                && !(app.getStatus() == ApplicationStatus.APPROVED && "DISBURSEMENT".equals(app.getCurrentStage()))) {
            throw new RuleViolationException(
                "APPLICATION_CLOSED", "Files cannot be modified on a closed application");
        }
        String stage = app.getCurrentStage();
        if ("APPLY".equals(stage)) {
            assertActionInScope(app, PipelinePermissions.PIPELINE_APPLY_ACT);
            return;
        }
        if ("DOCUMENTS".equals(stage)) {
            CurrentUser user = CurrentUsers.require();
            if (user.hasAction(PipelinePermissions.PIPELINE_APPLY_ACT)
                    && allowsScope(PipelinePermissions.PIPELINE_APPLY_ACT, app)) {
                return;
            }
            if (user.hasAction(PipelinePermissions.PIPELINE_DOCUMENTS_ACT)
                    && allowsScope(PipelinePermissions.PIPELINE_DOCUMENTS_ACT, app)) {
                return;
            }
            throw new ForbiddenException("Access denied for stage DOCUMENTS file action");
        }
        if ("SHOP_VERIFICATION".equals(stage)) {
            if (appliesTo != DocumentAppliesTo.SHOP) {
                throw new RuleViolationException(
                    "STAGE_FILES_LOCKED", "Only SHOP files may be modified at SHOP_VERIFICATION");
            }
            assertActionInScope(app, PipelinePermissions.PIPELINE_SHOP_VERIFICATION_ACT);
            return;
        }
        if ("DISBURSEMENT".equals(stage)) {
            if (appliesTo != DocumentAppliesTo.DISBURSEMENT) {
                throw new RuleViolationException(
                    "STAGE_FILES_LOCKED", "Only DISBURSEMENT files may be modified at DISBURSEMENT");
            }
            assertActionInScope(app, PipelinePermissions.PIPELINE_DISBURSEMENT_ACT);
            return;
        }
        throw new RuleViolationException(
            "STAGE_FILES_LOCKED", "Files cannot be modified at stage " + stage);
    }

    private static void assertActionInScope(BusinessApplication app, String permissionCode) {
        CurrentUser user = CurrentUsers.require();
        if (!user.hasAction(permissionCode)) {
            throw new ForbiddenException("Missing permission " + permissionCode);
        }
        ScopeFilter scope = DataScopes.filter(permissionCode);
        scope.assertBranch(app.getBranchId());
        if (scope.isOwn() && !app.getCreatedBy().equals(scope.userId())) {
            throw new ForbiddenException("Access denied outside own scope");
        }
    }

    private static boolean allowsScope(String permissionCode, BusinessApplication app) {
        ScopeFilter scope = DataScopes.filter(permissionCode);
        if (!scope.allowsBranch(app.getBranchId())) {
            return false;
        }
        return !scope.isOwn() || app.getCreatedBy().equals(scope.userId());
    }

    private void validateApplicationFileType(DocumentAppliesTo appliesTo, String normalizedType) {
        boolean allowed = switch (appliesTo) {
            case GUARANTOR -> GUARANTOR_FILE_TYPES.contains(normalizedType);
            case SHOP -> SHOP_FILE_TYPES.contains(normalizedType);
            case DISBURSEMENT -> DISBURSEMENT_FILE_TYPES.contains(normalizedType);
            default -> false;
        };
        if (!allowed || !lookupService.exists("FILE_TYPE", normalizedType)) {
            throw new RuleViolationException(
                "FILE_TYPE_NOT_ALLOWED_HERE", "File type " + normalizedType + " is not allowed for " + appliesTo);
        }
    }

    private ApplicationFileView toView(ApplicationFile f) {
        Map<String, String> labels = new HashMap<>();
        lookupService.values("FILE_TYPE", false).forEach(v -> labels.put(v.code(), v.label()));
        Map<Long, String> names = staffReadService.displayNames(List.of(f.getCreatedBy()));
        return queryService.toAppFileView(f, labels, names);
    }
}
