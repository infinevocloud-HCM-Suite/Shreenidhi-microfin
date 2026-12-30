package com.shreenidhi.microfin.group.applications.api;

import com.shreenidhi.microfin.core.pipeline.PipelinePermissions;
import com.shreenidhi.microfin.group.applications.GroupDisbursementService;
import com.shreenidhi.microfin.group.applications.GroupFeeService;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** REST endpoints for group loan processing fee and disbursement stages (T-44). */
@RestController
@RequestMapping("/api/group/applications/{id}")
@RequiredArgsConstructor
public class GroupStageActionController {

    private final GroupFeeService groupFeeService;
    private final GroupDisbursementService groupDisbursementService;
    private final Validator validator;

    @GetMapping("/fee")
    @PreAuthorize("hasAuthority('" + PipelinePermissions.PIPELINE_APPLICATION_VIEW + "')")
    public GroupFeeView getFee(@PathVariable Long id) {
        return groupFeeService.get(id);
    }

    @PostMapping("/fee")
    @PreAuthorize("hasAuthority('" + PipelinePermissions.PIPELINE_FEE_ACT + "')")
    public GroupFeeView actOnFee(@PathVariable Long id, @RequestBody GroupFeeActionRequest request) {
        validate(request);
        return groupFeeService.act(id, request);
    }

    @GetMapping("/disbursement")
    @PreAuthorize("hasAuthority('" + PipelinePermissions.PIPELINE_APPLICATION_VIEW + "')")
    public GroupDisbursementView getDisbursement(@PathVariable Long id) {
        return groupDisbursementService.get(id);
    }

    @PostMapping("/disbursement")
    @PreAuthorize("hasAuthority('" + PipelinePermissions.PIPELINE_DISBURSEMENT_ACT + "')")
    public GroupDisbursementResponse disburse(
        @PathVariable Long id,
        @RequestBody GroupDisbursementRequest request
    ) {
        validate(request);
        return groupDisbursementService.disburse(id, request);
    }

    private <T> void validate(T payload) {
        Set<ConstraintViolation<T>> violations = validator.validate(payload);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
    }
}
