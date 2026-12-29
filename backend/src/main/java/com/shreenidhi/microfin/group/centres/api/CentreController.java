package com.shreenidhi.microfin.group.centres.api;

import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.core.identity.StaffReadService.StaffRef;
import com.shreenidhi.microfin.group.centres.CentrePermissions;
import com.shreenidhi.microfin.group.centres.CentreQueryService;
import com.shreenidhi.microfin.group.centres.CentreService;
import com.shreenidhi.microfin.group.centres.domain.CentreStatus;
import com.shreenidhi.microfin.group.centres.domain.MeetingDay;
import com.shreenidhi.microfin.group.centres.domain.SizeRequestStatus;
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

/** REST API for group centres, agent history, member roster, and size requests (T-42). */
@RestController
@RequestMapping("/api/group")
@RequiredArgsConstructor
public class CentreController {

    private final CentreService centreService;
    private final CentreQueryService queryService;
    private final Validator validator;

    @GetMapping("/centres")
    @PreAuthorize("hasAuthority('" + CentrePermissions.VIEW + "')")
    public Page<CentreListRow> list(
        @RequestParam(required = false) String q,
        @RequestParam(required = false) Long branchId,
        @RequestParam(required = false) Set<String> status,
        @RequestParam(required = false) MeetingDay meetingDay,
        @RequestParam(required = false) Long agentUserId,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size,
        @RequestParam(defaultValue = "name") String sort
    ) {
        Set<CentreStatus> statuses = status == null ? Set.of() : status.stream()
            .filter(s -> s != null && !s.isBlank())
            .flatMap(s -> java.util.Arrays.stream(s.split(",")))
            .map(String::trim)
            .filter(s -> !s.isEmpty())
            .map(s -> CentreStatus.valueOf(s.toUpperCase()))
            .collect(java.util.stream.Collectors.toSet());
        return queryService.list(q, branchId, statuses, meetingDay, agentUserId, page, size, sort);
    }

    @GetMapping("/centres/{id}")
    @PreAuthorize("hasAuthority('" + CentrePermissions.VIEW + "')")
    public CentreDetailResponse get(@PathVariable Long id) {
        return queryService.get(id);
    }

    @GetMapping("/centres/eligible-agents")
    @PreAuthorize("hasAuthority('" + CentrePermissions.VIEW + "')")
    public List<StaffRef> eligibleAgents(@RequestParam Long branchId) {
        return queryService.eligibleAgents(branchId);
    }

    @PostMapping("/centres")
    @PreAuthorize("hasAuthority('" + CentrePermissions.CREATE + "')")
    public ResponseEntity<CentreDetailResponse> create(@RequestBody CentreCreateRequest request) {
        validateBody(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(centreService.create(request));
    }

    @PutMapping("/centres/{id}")
    @PreAuthorize("hasAuthority('" + CentrePermissions.EDIT + "')")
    public CentreDetailResponse update(@PathVariable Long id, @RequestBody CentreUpdateRequest request) {
        validateBody(request);
        return centreService.update(id, request);
    }

    @PutMapping("/centres/{id}/status")
    @PreAuthorize("hasAuthority('" + CentrePermissions.EDIT + "')")
    public CentreDetailResponse changeStatus(@PathVariable Long id, @RequestBody CentreStatusRequest request) {
        validateBody(request);
        return centreService.changeStatus(id, request);
    }

    @PostMapping("/centres/{id}/agent")
    @PreAuthorize("hasAuthority('" + CentrePermissions.EDIT + "')")
    public CentreDetailResponse changeAgent(@PathVariable Long id, @RequestBody CentreAgentChangeRequest request) {
        validateBody(request);
        return centreService.changeAgent(id, request);
    }

    @PostMapping("/centres/{id}/members")
    @PreAuthorize("hasAuthority('" + CentrePermissions.MANAGE_MEMBERS + "')")
    public CentreDetailResponse addMember(@PathVariable Long id, @RequestBody CentreAddMemberRequest request) {
        validateBody(request);
        return centreService.addMember(id, request);
    }

    @PostMapping("/centres/{id}/members/{memberId}/remove")
    @PreAuthorize("hasAuthority('" + CentrePermissions.MANAGE_MEMBERS + "')")
    public CentreDetailResponse removeMember(
        @PathVariable Long id,
        @PathVariable Long memberId,
        @RequestBody CentreRemoveMemberRequest request
    ) {
        validateBody(request);
        return centreService.removeMember(id, memberId, request);
    }

    @PutMapping("/centres/{id}/leader")
    @PreAuthorize("hasAuthority('" + CentrePermissions.MANAGE_MEMBERS + "')")
    public CentreDetailResponse setLeader(@PathVariable Long id, @RequestBody CentreLeaderRequest request) {
        validateBody(request);
        return centreService.setLeader(id, request);
    }

    @GetMapping("/centre-size-requests")
    @PreAuthorize("hasAnyAuthority('" + CentrePermissions.VIEW + "', '" + CentrePermissions.SIZE_APPROVE + "')")
    public Page<CentreSizeRequestRow> listSizeRequests(
        @RequestParam(defaultValue = "false") boolean mineOnly,
        @RequestParam(required = false) SizeRequestStatus status,
        @RequestParam(required = false) Long branchId,
        @RequestParam(required = false) Long centreId,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "20") int size
    ) {
        return queryService.listSizeRequests(mineOnly, status, branchId, centreId, page, size);
    }

    @PostMapping("/centres/{id}/size-requests")
    @PreAuthorize("hasAuthority('" + CentrePermissions.SIZE_REQUEST + "')")
    public ResponseEntity<CentreSizeRequestRow> requestSizeIncrease(
        @PathVariable Long id,
        @RequestBody CentreSizeRequestCreate request
    ) {
        validateBody(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(centreService.requestSizeIncrease(id, request));
    }

    @PostMapping("/centre-size-requests/{requestId}/approve")
    @PreAuthorize("hasAuthority('" + CentrePermissions.SIZE_APPROVE + "')")
    public CentreSizeRequestRow approveSizeRequest(
        @PathVariable Long requestId,
        @RequestBody(required = false) CentreSizeRequestDecision request
    ) {
        if (request != null) {
            validateBody(request);
        }
        return centreService.approveSizeRequest(requestId, request);
    }

    @PostMapping("/centre-size-requests/{requestId}/reject")
    @PreAuthorize("hasAuthority('" + CentrePermissions.SIZE_APPROVE + "')")
    public CentreSizeRequestRow rejectSizeRequest(
        @PathVariable Long requestId,
        @RequestBody(required = false) CentreSizeRequestDecision request
    ) {
        if (request != null) {
            validateBody(request);
        }
        return centreService.rejectSizeRequest(requestId, request);
    }

    private <T> void validateBody(T body) {
        Set<ConstraintViolation<T>> violations = validator.validate(body);
        if (!violations.isEmpty()) {
            List<FieldValidationError> errors = violations.stream()
                .map(v -> new FieldValidationError(v.getPropertyPath().toString(), "VALIDATION_ERROR", v.getMessage()))
                .toList();
            throw new FieldValidationException(errors);
        }
    }
}
