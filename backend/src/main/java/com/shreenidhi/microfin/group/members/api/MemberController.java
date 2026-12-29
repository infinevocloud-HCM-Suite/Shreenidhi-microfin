package com.shreenidhi.microfin.group.members.api;

import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.core.files.FileViewLink;
import com.shreenidhi.microfin.group.members.MemberFileService;
import com.shreenidhi.microfin.group.members.MemberPermissions;
import com.shreenidhi.microfin.group.members.MemberQueryService;
import com.shreenidhi.microfin.group.members.MemberService;
import com.shreenidhi.microfin.group.members.domain.MemberFileAppliesTo;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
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
import org.springframework.web.multipart.MultipartFile;

/** REST API for group member master, nominee, lookup, profile, and KYC files (T-41). */
@RestController
@RequestMapping("/api/group/members")
@RequiredArgsConstructor
public class MemberController {

    private final MemberService memberService;
    private final MemberQueryService queryService;
    private final MemberFileService fileService;
    private final Validator validator;

    @GetMapping
    @PreAuthorize("hasAuthority('" + MemberPermissions.VIEW + "')")
    public Page<MemberListRow> list(
        @RequestParam(required = false) String q,
        @RequestParam(required = false) Long branchId,
        @RequestParam(required = false) Set<String> status,
        @RequestParam(required = false) Boolean needsReview,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size,
        @RequestParam(defaultValue = "firstName") String sort
    ) {
        return queryService.list(
            q, branchId, MemberQueryService.parseStatuses(status), needsReview, page, size, sort);
    }

    @GetMapping("/lookup")
    @PreAuthorize("hasAuthority('" + MemberPermissions.LOOKUP + "')")
    public MemberLookupResponse lookup(
        @RequestParam(required = false) String aadhaar,
        @RequestParam(required = false) String phone
    ) {
        return queryService.lookup(aadhaar, phone);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + MemberPermissions.VIEW + "')")
    public MemberResponse get(@PathVariable Long id) {
        return queryService.get(id);
    }

    @PostMapping
    @PreAuthorize("hasAuthority('" + MemberPermissions.CREATE + "')")
    public ResponseEntity<MemberResponse> create(@RequestBody MemberCreateRequest request) {
        validateBody(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(memberService.create(request));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + MemberPermissions.EDIT + "')")
    public MemberResponse update(
        @PathVariable Long id,
        @RequestBody MemberUpdateRequest request
    ) {
        validateBody(request);
        return memberService.update(id, request);
    }

    @PutMapping("/{id}/identity")
    @PreAuthorize("hasAuthority('" + MemberPermissions.EDIT_IDENTITY + "')")
    public MemberResponse updateIdentity(
        @PathVariable Long id,
        @RequestBody MemberIdentityRequest request
    ) {
        validateBody(request);
        return memberService.updateIdentity(id, request);
    }

    @PutMapping("/{id}/status")
    @PreAuthorize("hasAuthority('" + MemberPermissions.STATUS + "')")
    public MemberResponse changeStatus(
        @PathVariable Long id,
        @RequestBody MemberStatusRequest request
    ) {
        validateBody(request);
        return memberService.changeStatus(id, request);
    }

    @GetMapping("/{id}/profile")
    @PreAuthorize("hasAuthority('" + MemberPermissions.VIEW + "')")
    public MemberProfileResponse profile(@PathVariable Long id) {
        return queryService.profile(id);
    }

    @GetMapping("/{id}/files")
    @PreAuthorize("hasAuthority('" + MemberPermissions.VIEW + "')")
    public List<MemberFileResponse> listFiles(
        @PathVariable Long id,
        @RequestParam(defaultValue = "false") boolean includeRemoved
    ) {
        return fileService.list(id, includeRemoved);
    }

    @PostMapping("/{id}/files")
    @PreAuthorize("hasAuthority('" + MemberPermissions.EDIT + "')")
    public ResponseEntity<MemberFileResponse> uploadFile(
        @PathVariable Long id,
        @RequestParam(value = "file", required = false) MultipartFile file,
        @RequestParam(value = "fileType", required = false) String fileType,
        @RequestParam(value = "appliesTo", defaultValue = "MEMBER") MemberFileAppliesTo appliesTo
    ) {
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(fileService.upload(id, fileType, appliesTo, file));
    }

    @GetMapping("/{id}/files/{fileId}/link")
    @PreAuthorize("hasAuthority('" + MemberPermissions.VIEW + "')")
    public FileViewLink fileLink(@PathVariable Long id, @PathVariable Long fileId) {
        return fileService.link(id, fileId);
    }

    @PostMapping("/{id}/files/{fileId}/remove")
    @PreAuthorize("hasAuthority('" + MemberPermissions.EDIT + "')")
    public MemberFileResponse removeFile(
        @PathVariable Long id,
        @PathVariable Long fileId,
        @RequestBody(required = false) MemberRemoveFileRequest request
    ) {
        String reason = request == null ? null : request.reason();
        return fileService.remove(id, fileId, reason);
    }

    private <T> void validateBody(T body) {
        Set<ConstraintViolation<T>> violations = validator.validate(body);
        if (!violations.isEmpty()) {
            List<FieldValidationError> errors = violations.stream()
                .map(v -> new FieldValidationError(
                    v.getPropertyPath().toString(),
                    "VALIDATION_FAILED",
                    v.getMessage()))
                .toList();
            throw new FieldValidationException(errors);
        }
    }
}
