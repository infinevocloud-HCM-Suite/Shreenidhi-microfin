package com.shreenidhi.microfin.business.applications.api;

import com.shreenidhi.microfin.business.applications.DisbursementService;
import com.shreenidhi.microfin.business.applications.ProcessingFeeService;
import com.shreenidhi.microfin.business.applications.ShopVerificationService;
import com.shreenidhi.microfin.core.pipeline.PipelinePermissions;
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

/** REST endpoints for business loan processing fee, shop verification, and disbursement (T-35). */
@RestController
@RequestMapping("/api/business/applications/{id}")
@RequiredArgsConstructor
public class BusinessStageActionController {

    private final ProcessingFeeService processingFeeService;
    private final ShopVerificationService shopVerificationService;
    private final DisbursementService disbursementService;
    private final Validator validator;

    @GetMapping("/fee")
    @PreAuthorize("hasAuthority('" + PipelinePermissions.PIPELINE_APPLICATION_VIEW + "')")
    public FeeView getFee(@PathVariable Long id) {
        return processingFeeService.get(id);
    }

    @PostMapping("/fee")
    @PreAuthorize("hasAuthority('" + PipelinePermissions.PIPELINE_FEE_ACT + "')")
    public FeeView actOnFee(@PathVariable Long id, @RequestBody FeeActionRequest request) {
        validate(request);
        return processingFeeService.act(id, request);
    }

    @GetMapping("/shop-verification")
    @PreAuthorize("hasAuthority('" + PipelinePermissions.PIPELINE_APPLICATION_VIEW + "')")
    public ShopVerificationView getShopVerification(@PathVariable Long id) {
        return shopVerificationService.get(id);
    }

    @PostMapping("/shop-verification")
    @PreAuthorize("hasAuthority('" + PipelinePermissions.PIPELINE_SHOP_VERIFICATION_ACT + "')")
    public ShopVerificationView recordShopVerification(
        @PathVariable Long id,
        @RequestBody ShopVerificationRequest request
    ) {
        validate(request);
        return shopVerificationService.record(id, request);
    }

    @GetMapping("/disbursement")
    @PreAuthorize("hasAuthority('" + PipelinePermissions.PIPELINE_APPLICATION_VIEW + "')")
    public DisbursementView getDisbursement(@PathVariable Long id) {
        return disbursementService.get(id);
    }

    @PostMapping("/disbursement")
    @PreAuthorize("hasAuthority('" + PipelinePermissions.PIPELINE_DISBURSEMENT_ACT + "')")
    public DisbursementResponse disburse(
        @PathVariable Long id,
        @RequestBody DisbursementRequest request
    ) {
        validate(request);
        return disbursementService.disburse(id, request);
    }

    private <T> void validate(T payload) {
        Set<ConstraintViolation<T>> violations = validator.validate(payload);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
    }
}
