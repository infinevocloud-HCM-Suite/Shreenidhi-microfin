package com.shreenidhi.microfin.group.applications;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.pipeline.ApplicationStatus;
import com.shreenidhi.microfin.core.pipeline.CommandOrigin;
import com.shreenidhi.microfin.core.pipeline.PipelinePermissions;
import com.shreenidhi.microfin.core.pipeline.StageEngine;
import com.shreenidhi.microfin.core.pipeline.StageRef;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.products.ProductCatalog.DocumentRequirement;
import com.shreenidhi.microfin.group.applications.api.GroupApplicationDetail;
import com.shreenidhi.microfin.group.applications.api.GroupDocumentCheckInput;
import com.shreenidhi.microfin.group.applications.api.GroupDocumentVerifyRequest;
import com.shreenidhi.microfin.group.applications.api.GroupDocumentView;
import com.shreenidhi.microfin.group.applications.domain.GroupApplication;
import com.shreenidhi.microfin.group.applications.domain.GroupApplicationRepository;
import com.shreenidhi.microfin.group.applications.domain.GroupDocAction;
import com.shreenidhi.microfin.group.applications.domain.GroupDocStatus;
import com.shreenidhi.microfin.group.applications.domain.GroupLoanDocument;
import com.shreenidhi.microfin.group.applications.domain.GroupLoanDocumentRepository;
import com.shreenidhi.microfin.group.members.MemberReadService;
import com.shreenidhi.microfin.group.members.MemberReadService.MemberFileSnapshot;
import com.shreenidhi.microfin.group.members.domain.MemberFileAppliesTo;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Group {@code DOCUMENTS} stage verification service (T-43 rules 10–13). */
@Service
@RequiredArgsConstructor
public class GroupDocumentService {

    private static final String STAGE_DOCUMENTS = "DOCUMENTS";
    private static final String STAGE_APPLY = "APPLY";
    private static final int MIN_REMARKS = 5;
    private static final int MAX_REMARKS = 500;

    private final GroupApplicationRepository applicationRepository;
    private final GroupLoanDocumentRepository documentRepository;
    private final GroupApplicationService applicationService;
    private final GroupApplicationQueryService queryService;
    private final MemberReadService memberReadService;
    private final ProductCatalog productCatalog;
    private final AuditLogService auditLogService;
    private final StageEngine stageEngine;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<GroupDocumentView> list(Long applicationId) {
        GroupApplication app = queryService.loadInViewScope(applicationId);
        return queryService.documentsOf(app.getId(), app.getMemberId());
    }

    @Transactional
    public GroupApplicationDetail verify(Long applicationId, GroupDocumentVerifyRequest req) {
        CurrentUser user = CurrentUsers.require();
        GroupApplication app = applicationRepository.findByIdForUpdate(applicationId)
            .orElseThrow(() -> new NotFoundException("GroupApplication", applicationId));
        applicationService.assertActScope(user, PipelinePermissions.PIPELINE_DOCUMENTS_ACT,
            app.getBranchId(), app.getCentreId(), app.getCreatedBy());

        if (app.getStatus() != ApplicationStatus.IN_PROGRESS || !STAGE_DOCUMENTS.equals(app.getCurrentStage())) {
            throw new ConflictException("STAGE_NOT_DOCUMENTS",
                "Document verification is only allowed at the DOCUMENTS stage");
        }

        applicationService.syncLoanDocuments(app.getId(), app.getMemberId());

        List<MemberFileSnapshot> activeFiles = memberReadService.activeFilesOf(app.getMemberId());
        Map<Long, GroupLoanDocument> docByFileId = documentRepository.findByApplicationIdOrderByIdAsc(app.getId())
            .stream()
            .collect(Collectors.toMap(GroupLoanDocument::getMemberFileId, d -> d, (a, b) -> a));

        List<GroupDocumentCheckInput> checks = req.checks() == null ? List.of() : req.checks();
        Set<Long> activeFileIds = activeFiles.stream().map(MemberFileSnapshot::id).collect(Collectors.toSet());
        Set<Long> viewedIds = auditLogService.viewedRowIds(
            "sn_group", "member_file", activeFileIds, user.userId());

        LocalDateTime now = AppTime.now(clock);
        for (int i = 0; i < checks.size(); i++) {
            GroupDocumentCheckInput check = checks.get(i);
            GroupLoanDocument doc = docByFileId.get(check.memberFileId());
            if (doc == null) {
                throw new FieldValidationException(List.of(new FieldValidationError(
                    "checks[" + i + "].memberFileId", "VALIDATION_FAILED",
                    "File does not belong to this member")));
            }
            if (check.status() == GroupDocStatus.REJECTED && (check.remarks() == null || check.remarks().isBlank())) {
                throw new FieldValidationException(List.of(new FieldValidationError(
                    "checks[" + i + "].remarks", "VALIDATION_FAILED",
                    "Remarks are required when rejecting a document")));
            }
            if (check.status() == GroupDocStatus.OK && !viewedIds.contains(check.memberFileId())) {
                throw new ConflictException("FILE_NOT_VIEWED",
                    "Cannot mark document OK without opening the file first");
            }
            GroupDocStatus beforeStatus = doc.getVerificationStatus();
            doc.setVerificationStatus(check.status());
            if (check.status() == GroupDocStatus.PENDING) {
                doc.setVerifiedBy(null);
                doc.setVerifiedAt(null);
                doc.setRemarks(null);
            } else {
                doc.setVerifiedBy(user.userId());
                doc.setVerifiedAt(now);
                doc.setRemarks(check.remarks() == null ? null : check.remarks().trim());
            }
            documentRepository.save(doc);
            if (beforeStatus != check.status()) {
                auditLogService.record(new AuditEvent(
                    "sn_group",
                    "loan_document",
                    doc.getId(),
                    AuditAction.UPDATE,
                    Map.of("verificationStatus", beforeStatus.name()),
                    Map.of("verificationStatus", check.status().name()),
                    doc.getRemarks()
                ));
            }
        }
        documentRepository.flush();

        String normalizedRemarks = validateRemarks(req.action(), req.remarks());
        StageRef ref = new StageRef(LoanType.GROUP, app.getId());

        switch (req.action()) {
            case APPROVE -> {
                for (MemberFileSnapshot file : activeFiles) {
                    if (!viewedIds.contains(file.id())) {
                        throw new ConflictException("FILE_NOT_VIEWED",
                            "Every active file must be opened before approving documents");
                    }
                    GroupLoanDocument doc = docByFileId.get(file.id());
                    if (doc == null || doc.getVerificationStatus() != GroupDocStatus.OK) {
                        throw new ConflictException("DOCUMENTS_INCOMPLETE",
                            "All active documents must be marked OK before approving");
                    }
                }
                List<DocumentRequirement> mandatory = productCatalog.documentsFor(app.getProductId(), STAGE_APPLY)
                    .stream()
                    .filter(DocumentRequirement::mandatory)
                    .toList();
                for (DocumentRequirement reqDoc : mandatory) {
                    MemberFileAppliesTo target = GroupApplicationService.mapAppliesTo(reqDoc.appliesTo());
                    boolean hasOk = activeFiles.stream()
                        .filter(f -> f.appliesTo() == target && reqDoc.documentType().equalsIgnoreCase(f.fileType()))
                        .anyMatch(f -> {
                            GroupLoanDocument d = docByFileId.get(f.id());
                            return d != null && d.getVerificationStatus() == GroupDocStatus.OK;
                        });
                    if (!hasOk) {
                        throw new ConflictException("DOCUMENTS_INCOMPLETE",
                            "Missing verified mandatory document: " + reqDoc.documentType());
                    }
                }
                stageEngine.complete(ref, STAGE_DOCUMENTS, normalizedRemarks);
            }
            case SEND_BACK -> stageEngine.sendBack(
                ref, STAGE_DOCUMENTS, STAGE_APPLY, normalizedRemarks, CommandOrigin.STAGE_SERVICE);
            case REJECT -> stageEngine.reject(
                ref, STAGE_DOCUMENTS, normalizedRemarks, CommandOrigin.STAGE_SERVICE);
        }

        return queryService.get(app.getId());
    }

    private static String validateRemarks(GroupDocAction action, String rawRemarks) {
        String trimmed = rawRemarks == null ? null : rawRemarks.trim();
        if (action == GroupDocAction.SEND_BACK || action == GroupDocAction.REJECT) {
            if (trimmed == null || trimmed.length() < MIN_REMARKS || trimmed.length() > MAX_REMARKS) {
                throw new FieldValidationException(List.of(new FieldValidationError(
                    "remarks", "VALIDATION_FAILED",
                    "Remarks must be between " + MIN_REMARKS + " and " + MAX_REMARKS + " characters")));
            }
        }
        return trimmed == null || trimmed.isEmpty() ? null : trimmed;
    }
}
