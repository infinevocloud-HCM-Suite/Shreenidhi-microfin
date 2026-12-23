package com.shreenidhi.microfin.core.pipeline.api;

import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.core.pipeline.CommandOrigin;
import com.shreenidhi.microfin.core.pipeline.PipelinePermissions;
import com.shreenidhi.microfin.core.pipeline.StageEngine;
import com.shreenidhi.microfin.core.pipeline.StageRef;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Pipeline stage metadata, history, send-back, and rejection endpoints. */
@RestController
@RequestMapping("/api/pipeline")
@RequiredArgsConstructor
public class PipelineController {

    private static final String ANY_STAGE_ACT =
        "hasAnyAuthority('"
            + PipelinePermissions.PIPELINE_APPLY_ACT + "', '"
            + PipelinePermissions.PIPELINE_DOCUMENTS_ACT + "', '"
            + PipelinePermissions.PIPELINE_TELE_VERIFICATION_ACT + "', '"
            + PipelinePermissions.PIPELINE_FEE_ACT + "', '"
            + PipelinePermissions.PIPELINE_SHOP_VERIFICATION_ACT + "', '"
            + PipelinePermissions.PIPELINE_DISBURSEMENT_ACT + "')";

    private final StageEngine stageEngine;
    private final Validator validator;

    @GetMapping("/stages")
    @PreAuthorize("hasAuthority('" + PipelinePermissions.PIPELINE_STAGE_VIEW + "')")
    public List<StageInfo> stages() {
        return stageEngine.stages();
    }

    @GetMapping("/applications/{id}/history")
    @PreAuthorize("hasAuthority('" + PipelinePermissions.PIPELINE_HISTORY_VIEW + "')")
    public List<StageEventView> history(@PathVariable Long id) {
        return stageEngine.history(id);
    }

    @PostMapping("/applications/{id}/send-back")
    @PreAuthorize(ANY_STAGE_ACT)
    public StageView sendBack(@PathVariable Long id, @RequestBody SendBackRequest request) {
        validate(request);
        StageRef ref = new StageRef(CurrentUsers.require().loanType(), id);
        return stageEngine.sendBack(
            ref, request.expectedStage(), request.toStage(), request.reason(), CommandOrigin.GENERIC_ENDPOINT);
    }

    @PostMapping("/applications/{id}/reject")
    @PreAuthorize(ANY_STAGE_ACT)
    public StageView reject(@PathVariable Long id, @RequestBody RejectRequest request) {
        validate(request);
        StageRef ref = new StageRef(CurrentUsers.require().loanType(), id);
        return stageEngine.reject(ref, request.expectedStage(), request.reason(), CommandOrigin.GENERIC_ENDPOINT);
    }

    private <T> void validate(T payload) {
        Set<ConstraintViolation<T>> violations = validator.validate(payload);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
    }
}
