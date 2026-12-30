package com.shreenidhi.microfin.group.applications.api;

import com.shreenidhi.microfin.core.files.FileViewLink;
import com.shreenidhi.microfin.core.pipeline.PipelinePermissions;
import com.shreenidhi.microfin.group.applications.GroupApplicationQueryService;
import com.shreenidhi.microfin.group.applications.GroupApplicationService;
import com.shreenidhi.microfin.group.applications.GroupDocumentService;
import com.shreenidhi.microfin.group.applications.GroupTeleVerificationService;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import java.time.LocalDate;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** REST endpoints for group loan applications, document verification, and tele-verification (T-43). */
@RestController
@RequestMapping("/api/group/applications")
@RequiredArgsConstructor
public class GroupApplicationController {

    private final GroupApplicationService applicationService;
    private final GroupApplicationQueryService queryService;
    private final GroupDocumentService documentService;
    private final GroupTeleVerificationService teleService;
    private final Validator validator;

    @GetMapping
    @PreAuthorize("hasAuthority('" + PipelinePermissions.PIPELINE_APPLICATION_VIEW + "')")
    public Page<GroupApplicationListRow> list(
        @RequestParam(required = false) String stage,
        @RequestParam(required = false) String stageStatus,
        @RequestParam(required = false) String status,
        @RequestParam(required = false) Long branchId,
        @RequestParam(required = false) Long centreId,
        @RequestParam(required = false) Long memberId,
        @RequestParam(required = false) String q,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size
    ) {
        return queryService.list(stage, stageStatus, status, branchId, centreId, memberId, q, from, to, page, size);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + PipelinePermissions.PIPELINE_APPLICATION_VIEW + "')")
    public GroupApplicationDetail get(@PathVariable Long id) {
        return queryService.get(id);
    }

    @PostMapping
    @PreAuthorize("hasAuthority('" + PipelinePermissions.PIPELINE_APPLY_ACT + "')")
    public ResponseEntity<GroupApplicationDetail> create(@RequestBody GroupApplicationCreateRequest request) {
        validate(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(applicationService.create(request));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + PipelinePermissions.PIPELINE_APPLY_ACT + "')")
    public GroupApplicationDetail update(
        @PathVariable Long id,
        @RequestBody GroupApplicationUpdateRequest request
    ) {
        validate(request);
        return applicationService.update(id, request);
    }

    @PostMapping("/{id}/submit")
    @PreAuthorize("hasAuthority('" + PipelinePermissions.PIPELINE_APPLY_ACT + "')")
    public GroupApplicationDetail submit(@PathVariable Long id) {
        return applicationService.submit(id);
    }

    @GetMapping("/{id}/files/{memberFileId}/link")
    @PreAuthorize("hasAuthority('" + PipelinePermissions.PIPELINE_APPLICATION_VIEW + "')")
    public FileViewLink fileLink(@PathVariable Long id, @PathVariable Long memberFileId) {
        return applicationService.fileLink(id, memberFileId);
    }

    @GetMapping("/{id}/documents")
    @PreAuthorize("hasAuthority('" + PipelinePermissions.PIPELINE_APPLICATION_VIEW + "')")
    public java.util.List<GroupDocumentView> documents(@PathVariable Long id) {
        return documentService.list(id);
    }

    @PostMapping("/{id}/documents/verify")
    @PreAuthorize("hasAuthority('" + PipelinePermissions.PIPELINE_DOCUMENTS_ACT + "')")
    public GroupApplicationDetail verifyDocuments(
        @PathVariable Long id,
        @RequestBody GroupDocumentVerifyRequest request
    ) {
        validate(request);
        return documentService.verify(id, request);
    }

    @GetMapping("/{id}/tele-verification")
    @PreAuthorize("hasAuthority('" + PipelinePermissions.PIPELINE_APPLICATION_VIEW + "')")
    public GroupTeleVerificationView getTeleVerification(@PathVariable Long id) {
        return teleService.get(id);
    }

    @PostMapping("/{id}/tele-verification")
    @PreAuthorize("hasAuthority('" + PipelinePermissions.PIPELINE_TELE_VERIFICATION_ACT + "')")
    public GroupTeleVerificationView actTeleVerification(
        @PathVariable Long id,
        @RequestBody GroupTeleVerificationRequest request
    ) {
        validate(request);
        return teleService.act(id, request);
    }

    private <T> void validate(T payload) {
        Set<ConstraintViolation<T>> violations = validator.validate(payload);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
    }
}
