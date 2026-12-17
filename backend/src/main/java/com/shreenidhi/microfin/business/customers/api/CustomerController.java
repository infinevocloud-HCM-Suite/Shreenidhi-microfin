package com.shreenidhi.microfin.business.customers.api;

import com.shreenidhi.microfin.business.customers.CustomerFileService;
import com.shreenidhi.microfin.business.customers.CustomerPermissions;
import com.shreenidhi.microfin.business.customers.CustomerQueryService;
import com.shreenidhi.microfin.business.customers.CustomerService;
import com.shreenidhi.microfin.business.customers.domain.CustomerStatus;
import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.core.files.FileViewLink;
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

/** REST API for business customer master, profile, lookup, and KYC files (T-33). */
@RestController
@RequestMapping("/api/business/customers")
@RequiredArgsConstructor
public class CustomerController {

    private final CustomerService customerService;
    private final CustomerQueryService queryService;
    private final CustomerFileService fileService;
    private final Validator validator;

    @GetMapping
    @PreAuthorize("hasAuthority('" + CustomerPermissions.VIEW + "')")
    public Page<CustomerListRow> list(
        @RequestParam(required = false) String q,
        @RequestParam(required = false) Long branchId,
        @RequestParam(required = false) Set<CustomerStatus> status,
        @RequestParam(required = false) Boolean needsReview,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size,
        @RequestParam(defaultValue = "name") String sort
    ) {
        return queryService.list(q, branchId, status, needsReview, page, size, sort);
    }

    @GetMapping("/lookup")
    @PreAuthorize("hasAuthority('" + CustomerPermissions.LOOKUP + "')")
    public CustomerLookupResponse lookup(
        @RequestParam(required = false) String aadhaar,
        @RequestParam(required = false) String phone
    ) {
        return queryService.lookup(aadhaar, phone);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('" + CustomerPermissions.VIEW + "')")
    public CustomerResponse get(@PathVariable Long id) {
        return queryService.get(id);
    }

    @PostMapping
    @PreAuthorize("hasAuthority('" + CustomerPermissions.CREATE + "')")
    public ResponseEntity<CustomerResponse> create(@RequestBody CustomerCreateRequest request) {
        validateBody(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(customerService.create(request));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('" + CustomerPermissions.EDIT + "')")
    public CustomerResponse update(
        @PathVariable Long id,
        @RequestBody CustomerUpdateRequest request
    ) {
        validateBody(request);
        return customerService.update(id, request);
    }

    @PutMapping("/{id}/identity")
    @PreAuthorize("hasAuthority('" + CustomerPermissions.EDIT_IDENTITY + "')")
    public CustomerResponse updateIdentity(
        @PathVariable Long id,
        @RequestBody CustomerIdentityRequest request
    ) {
        validateBody(request);
        return customerService.updateIdentity(id, request);
    }

    @PutMapping("/{id}/status")
    @PreAuthorize("hasAuthority('" + CustomerPermissions.STATUS + "')")
    public CustomerResponse changeStatus(
        @PathVariable Long id,
        @RequestBody CustomerStatusRequest request
    ) {
        validateBody(request);
        return customerService.changeStatus(id, request);
    }

    @GetMapping("/{id}/profile")
    @PreAuthorize("hasAuthority('" + CustomerPermissions.VIEW + "')")
    public CustomerProfileResponse profile(@PathVariable Long id) {
        return queryService.profile(id);
    }

    @GetMapping("/{id}/files")
    @PreAuthorize("hasAuthority('" + CustomerPermissions.VIEW + "')")
    public List<CustomerFileResponse> listFiles(
        @PathVariable Long id,
        @RequestParam(defaultValue = "false") boolean includeRemoved
    ) {
        return fileService.list(id, includeRemoved);
    }

    @PostMapping("/{id}/files")
    @PreAuthorize("hasAuthority('" + CustomerPermissions.EDIT + "')")
    public ResponseEntity<CustomerFileResponse> uploadFile(
        @PathVariable Long id,
        @RequestParam(value = "file", required = false) MultipartFile file,
        @RequestParam(value = "fileType", required = false) String fileType
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(fileService.upload(id, fileType, file));
    }

    @GetMapping("/{id}/files/{fileId}/link")
    @PreAuthorize("hasAuthority('" + CustomerPermissions.VIEW + "')")
    public FileViewLink fileLink(@PathVariable Long id, @PathVariable Long fileId) {
        return fileService.link(id, fileId);
    }

    @PostMapping("/{id}/files/{fileId}/remove")
    @PreAuthorize("hasAuthority('" + CustomerPermissions.EDIT + "')")
    public CustomerFileResponse removeFile(
        @PathVariable Long id,
        @PathVariable Long fileId,
        @RequestBody(required = false) CustomerRemoveFileRequest request
    ) {
        String reason = request == null ? null : request.reason();
        return fileService.remove(id, fileId, reason);
    }

    private <T> void validateBody(T body) {
        Set<ConstraintViolation<T>> violations = validator.validate(body);
        if (!violations.isEmpty()) {
            List<FieldValidationError> errors = violations.stream()
                .map(v -> new FieldValidationError(v.getPropertyPath().toString(), "INVALID", v.getMessage()))
                .toList();
            throw new FieldValidationException(errors);
        }
    }
}
