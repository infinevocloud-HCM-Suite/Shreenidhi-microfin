package com.shreenidhi.microfin.business.agents.api;

import com.shreenidhi.microfin.business.agents.AgentAssignmentPermissions;
import com.shreenidhi.microfin.business.agents.AgentAssignmentQueryService;
import com.shreenidhi.microfin.business.agents.AgentAssignmentService;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** REST API for business agent-to-loan assignments (T-36). */
@RestController
@RequestMapping("/api/business/agent-assignments")
@RequiredArgsConstructor
public class AgentAssignmentController {

    private final AgentAssignmentService assignmentService;
    private final AgentAssignmentQueryService queryService;

    @GetMapping("/agents")
    @PreAuthorize("hasAuthority('" + AgentAssignmentPermissions.VIEW + "')")
    public List<AgentSummary> agents(@RequestParam(required = false) Long branchId) {
        return queryService.listAgents(branchId);
    }

    @GetMapping("/loans")
    @PreAuthorize("hasAuthority('" + AgentAssignmentPermissions.VIEW + "')")
    public Page<AssignmentLoanRow> loans(
        @RequestParam(required = false) Long branchId,
        @RequestParam(required = false) Long agentUserId,
        @RequestParam(defaultValue = "ALL") String filter,
        @RequestParam(required = false) String q,
        @RequestParam(defaultValue = "0") int page,
        @RequestParam(defaultValue = "50") int size
    ) {
        return queryService.listLoans(branchId, agentUserId, filter, q, page, size);
    }

    @GetMapping("/loans/{loanId}/history")
    @PreAuthorize("hasAuthority('" + AgentAssignmentPermissions.VIEW + "')")
    public List<AssignmentHistoryRow> history(@PathVariable Long loanId) {
        return queryService.history(loanId);
    }

    @GetMapping("/eligible-agents")
    @PreAuthorize("hasAuthority('" + AgentAssignmentPermissions.MANAGE + "')")
    public List<EligibleAgent> eligibleAgents(
        @RequestParam(required = false) Long loanId,
        @RequestParam(required = false) Long branchId
    ) {
        return queryService.eligibleAgents(loanId, branchId);
    }

    @PostMapping("/assign")
    @PreAuthorize("hasAuthority('" + AgentAssignmentPermissions.MANAGE + "')")
    public BatchResult assign(@Valid @RequestBody AssignRequest request) {
        return assignmentService.assign(request);
    }

    @PostMapping("/move")
    @PreAuthorize("hasAuthority('" + AgentAssignmentPermissions.MANAGE + "')")
    public BatchResult move(@Valid @RequestBody MoveRequest request) {
        return assignmentService.move(request);
    }

    @PostMapping("/remove")
    @PreAuthorize("hasAuthority('" + AgentAssignmentPermissions.MANAGE + "')")
    public BatchResult remove(@Valid @RequestBody RemoveRequest request) {
        return assignmentService.remove(request);
    }

    @PostMapping("/loans/{loanId}/end-cover")
    @PreAuthorize("hasAuthority('" + AgentAssignmentPermissions.MANAGE + "')")
    public AssignmentLoanRow endCover(
        @PathVariable Long loanId,
        @Valid @RequestBody(required = false) EndCoverRequest request
    ) {
        return assignmentService.endCover(loanId, request);
    }
}
