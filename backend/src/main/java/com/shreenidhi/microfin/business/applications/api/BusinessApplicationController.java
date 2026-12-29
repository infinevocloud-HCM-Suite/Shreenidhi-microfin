package com.shreenidhi.microfin.business.applications.api;

import com.shreenidhi.microfin.business.applications.ApplicationFileService;
import com.shreenidhi.microfin.business.applications.BusinessApplicationQueryService;
import com.shreenidhi.microfin.business.applications.BusinessApplicationService;
import com.shreenidhi.microfin.business.applications.DocumentVerificationService;
import com.shreenidhi.microfin.business.applications.TeleVerificationService;
import com.shreenidhi.microfin.business.applications.VerificationSummaryService;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.core.files.FileViewLink;
import com.shreenidhi.microfin.core.pipeline.ApplicationStatus;
import com.shreenidhi.microfin.core.pipeline.PipelinePermissions;
import com.shreenidhi.microfin.core.pipeline.StageStatus;
import com.shreenidhi.microfin.core.products.api.DocumentAppliesTo;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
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
import org.springframework.web.multipart.MultipartFile;

/** REST endpoints for business loan applications and application files (T-34 spec §7). */
@RestController
@RequestMapping("/api/business/applications")
@RequiredArgsConstructor
public class BusinessApplicationController {

    private final BusinessApplicationService applicationService;
    private final BusinessApplicationQueryService queryService;
    private final ApplicationFileService fileService;
    private final DocumentVerificationService documentVerificationService;
    private final TeleVerificationService teleVerificationService;
    private final VerificationSummaryService verificationSummaryService;

    @GetMapping
    @PreAuthorize("hasAuthority('" + PipelinePermissions.PIPELINE_APPLICATION_VIEW + "')")
    public Page<BusinessApplicationListRow> list(
        @RequestParam(required = false) String stage,
        @RequestParam(required = false) String stageStatus,
        @RequestParam(required = false) String status,
        @RequestParam(required = false) Long branchId,
        @RequestParam(required = false) Long customerId,
        @RequestParam(required = false) String q,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size,
        @RequestParam(required = false) String sort
    ) {
        String sortBy = null;
        String sortDir = null;
        if (sort != null && !sort.isBlank()) {
            String[] parts = sort.split(",");
            sortBy = parts[0].trim();
            if (parts.length > 1) {
                sortDir = parts[1].trim();
            }
        }
        return queryService.list(
            stage,
            parseEnum(StageStatus.class, stageStatus, "stageStatus"),
            parseEnum(ApplicationStatus.class, status, "status"),
            branchId,
            customerId,
            q,
            from,
            to,
            page,
            size,
            sortBy,
            sortDir
        );
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + PipelinePermissions.PIPELINE_APPLICATION_VIEW + "')")
    public BusinessApplicationDetail get(@PathVariable Long id) {
        return queryService.get(id);
    }

    @PostMapping
    @PreAuthorize("hasAuthority('" + PipelinePermissions.PIPELINE_APPLY_ACT + "')")
    public ResponseEntity<BusinessApplicationDetail> create(
        @RequestBody BusinessApplicationCreateRequest req
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(applicationService.create(req));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + PipelinePermissions.PIPELINE_APPLY_ACT + "')")
    public BusinessApplicationDetail update(
        @PathVariable Long id,
        @RequestBody BusinessApplicationUpdateRequest req
    ) {
        return applicationService.update(id, req);
    }

    @PostMapping("/{id}/files")
    @PreAuthorize("hasAnyAuthority('" + PipelinePermissions.PIPELINE_APPLY_ACT + "', '"
        + PipelinePermissions.PIPELINE_DOCUMENTS_ACT + "', '"
        + PipelinePermissions.PIPELINE_SHOP_VERIFICATION_ACT + "', '"
        + PipelinePermissions.PIPELINE_DISBURSEMENT_ACT + "')")
    public ResponseEntity<ApplicationFileView> uploadFile(
        @PathVariable Long id,
        @RequestParam(required = false) DocumentAppliesTo appliesTo,
        @RequestParam(required = false) String fileType,
        @RequestParam(required = false) Long guarantorId,
        @RequestParam(value = "file", required = false) MultipartFile file
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(fileService.upload(id, appliesTo, fileType, guarantorId, file));
    }

    @GetMapping("/{id}/files/{fileId}/link")
    @PreAuthorize("hasAuthority('" + PipelinePermissions.PIPELINE_APPLICATION_VIEW + "')")
    public FileViewLink fileLink(
        @PathVariable Long id,
        @PathVariable Long fileId,
        @RequestParam(defaultValue = "APPLICATION_FILE") String source
    ) {
        ApplicationFileSource parsedSource = parseEnum(ApplicationFileSource.class, source, "source");
        return fileService.link(id, fileId, parsedSource);
    }

    @PostMapping("/{id}/files/{fileId}/remove")
    @PreAuthorize("hasAnyAuthority('" + PipelinePermissions.PIPELINE_APPLY_ACT + "', '"
        + PipelinePermissions.PIPELINE_DOCUMENTS_ACT + "', '"
        + PipelinePermissions.PIPELINE_SHOP_VERIFICATION_ACT + "', '"
        + PipelinePermissions.PIPELINE_DISBURSEMENT_ACT + "')")
    public ApplicationFileView removeFile(
        @PathVariable Long id,
        @PathVariable Long fileId,
        @Valid @RequestBody ApplicationFileRemoveRequest req
    ) {
        return fileService.remove(id, fileId, req.reason());
    }

    @PostMapping("/{id}/documents/verify")
    @PreAuthorize("hasAuthority('" + PipelinePermissions.PIPELINE_DOCUMENTS_ACT + "')")
    public BusinessApplicationDetail verifyDocuments(
        @PathVariable Long id,
        @RequestBody DocumentVerifyRequest req
    ) {
        return documentVerificationService.verify(id, req);
    }

    @PostMapping("/{id}/tele-verification")
    @PreAuthorize("hasAuthority('" + PipelinePermissions.PIPELINE_TELE_VERIFICATION_ACT + "')")
    public BusinessApplicationDetail recordTeleVerification(
        @PathVariable Long id,
        @RequestBody TeleVerificationRequest req
    ) {
        return teleVerificationService.record(id, req);
    }

    @GetMapping("/{id}/verification")
    @PreAuthorize("hasAuthority('" + PipelinePermissions.PIPELINE_APPLICATION_VIEW + "')")
    public VerificationSummary verificationSummary(@PathVariable Long id) {
        return verificationSummaryService.getSummary(id);
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> type, String raw, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Enum.valueOf(type, raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new RuleViolationException("INVALID_FILTER", "Invalid " + field + ": " + raw);
        }
    }
}
