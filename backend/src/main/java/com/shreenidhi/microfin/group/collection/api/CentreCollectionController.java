package com.shreenidhi.microfin.group.collection.api;

import com.shreenidhi.microfin.group.collection.CentreCollectionPermissions;
import com.shreenidhi.microfin.group.collection.CentreCollectionService;
import com.shreenidhi.microfin.ledger.posting.CollectionPermissions;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import java.net.URI;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** REST API for Group Centre Collection Sheet queries and atomic bulk collection (T-53). */
@RestController
@RequestMapping("/api/group/centre-collections")
@RequiredArgsConstructor
public class CentreCollectionController {

    private final CentreCollectionService service;
    private final Validator validator;

    @GetMapping
    @PreAuthorize("hasAuthority('" + CentreCollectionPermissions.VIEW + "')")
    public Page<CentreCollectionSummaryRow> list(
        @RequestParam(required = false) String q,
        @RequestParam(required = false) Long branchId,
        @RequestParam(required = false) String meetingDay,
        @RequestParam(defaultValue = "false") boolean includeInactive,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size
    ) {
        return service.listCentres(q, branchId, meetingDay, includeInactive, page, size);
    }

    @GetMapping("/{centreId}")
    @PreAuthorize("hasAuthority('" + CentreCollectionPermissions.VIEW + "')")
    public CentreCollectionSheetResponse sheet(@PathVariable Long centreId) {
        return service.getSheet(centreId);
    }

    @PostMapping("/{centreId}")
    @PreAuthorize("hasAuthority('" + CollectionPermissions.COLLECTION_RECORD + "')")
    public ResponseEntity<CentreCollectionSubmitResponse> collect(
        @PathVariable Long centreId,
        @RequestBody CentreCollectionRequest request
    ) {
        Set<ConstraintViolation<CentreCollectionRequest>> violations = validator.validate(request);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
        CentreCollectionSubmitResponse response = service.collect(centreId, request);
        if (response.replayed()) {
            return ResponseEntity.ok(response);
        }
        return ResponseEntity.created(URI.create("/api/group/centre-collections/" + centreId)).body(response);
    }
}
