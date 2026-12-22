package com.shreenidhi.microfin.ledger.collection.api;

import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.ledger.collection.CollectionQueryService;
import com.shreenidhi.microfin.ledger.posting.CollectionPermissions;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** REST endpoints for the Collection screen summary, dues, history, and collector filters (T-20 §7). */
@RestController
@RequestMapping("/api/collection")
@RequiredArgsConstructor
public class CollectionController {

    private final CollectionQueryService collectionQueryService;

    @GetMapping("/summary")
    @PreAuthorize("hasAuthority('" + CollectionPermissions.COLLECTION_VIEW + "')")
    public CollectionSummaryDto summary(
        @RequestParam(required = false) Long branchId,
        @RequestParam(required = false) Long heldBy
    ) {
        return collectionQueryService.summary(CurrentUsers.require(), branchId, heldBy);
    }

    @GetMapping("/dues")
    @PreAuthorize("hasAuthority('" + CollectionPermissions.COLLECTION_VIEW + "')")
    public Page<DueLoanRow> dues(
        @RequestParam(required = false) Long branchId,
        @RequestParam(required = false) Long heldBy,
        @RequestParam(required = false) List<String> status,
        @RequestParam(required = false) String q,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size,
        @RequestParam(required = false) String sort
    ) {
        return collectionQueryService.dues(
            CurrentUsers.require(), branchId, heldBy, status, q, page, size, sort);
    }

    @GetMapping("/history")
    @PreAuthorize("hasAuthority('" + CollectionPermissions.COLLECTION_VIEW + "')")
    public Page<CollectionHistoryRow> history(
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
        @RequestParam(required = false) Long branchId,
        @RequestParam(required = false) Long collectedBy,
        @RequestParam(required = false) String mode,
        @RequestParam(required = false) Boolean includeReversed,
        @RequestParam(required = false) String q,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size
    ) {
        return collectionQueryService.history(
            CurrentUsers.require(), from, to, branchId, collectedBy, mode, includeReversed, q, page, size);
    }

    @GetMapping("/filters/collectors")
    @PreAuthorize("hasAuthority('" + CollectionPermissions.COLLECTION_VIEW + "')")
    public List<CollectorOption> collectors(@RequestParam(required = false) Long branchId) {
        return collectionQueryService.collectors(CurrentUsers.require(), branchId);
    }
}

