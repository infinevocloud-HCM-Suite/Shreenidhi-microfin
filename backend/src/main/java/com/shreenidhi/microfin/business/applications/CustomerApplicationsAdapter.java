package com.shreenidhi.microfin.business.applications;

import com.shreenidhi.microfin.business.applications.domain.BusinessApplication;
import com.shreenidhi.microfin.business.applications.domain.BusinessApplicationRepository;
import com.shreenidhi.microfin.business.applications.domain.GuarantorRepository;
import com.shreenidhi.microfin.business.customers.CustomerApplicationsPort;
import com.shreenidhi.microfin.business.customers.api.CustomerApplicationRow;
import com.shreenidhi.microfin.business.customers.api.CustomerGuaranteeRow;
import com.shreenidhi.microfin.common.security.DataScopes;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.core.pipeline.PipelinePermissions;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/** Implements {@link CustomerApplicationsPort} with {@code pipeline.application.view} scope filtering (rule 19). */
@Component
@RequiredArgsConstructor
public class CustomerApplicationsAdapter implements CustomerApplicationsPort {

    private final BusinessApplicationRepository applicationRepository;
    private final GuarantorRepository guarantorRepository;
    private final ProductCatalog productCatalog;

    @Override
    @Transactional(readOnly = true)
    public List<CustomerApplicationRow> applicationsOf(Long customerId) {
        ScopeFilter scope = DataScopes.filter(PipelinePermissions.PIPELINE_APPLICATION_VIEW);
        List<BusinessApplication> apps = applicationRepository.findByCustomerIdOrderByAppliedOnDescIdDesc(customerId)
            .stream()
            .filter(a -> allows(scope, a.getBranchId(), a.getCreatedBy()))
            .toList();
        Map<Long, String> productNames = new HashMap<>();
        return apps.stream()
            .map(a -> new CustomerApplicationRow(
                a.getId(),
                a.getApplicationNumber(),
                productNames.computeIfAbsent(a.getProductId(), pid -> productCatalog.termsOf(pid).name()),
                a.getRequestedAmount(),
                a.getCurrentStage(),
                a.getStageStatus().name(),
                a.getStatus().name(),
                a.getAppliedOn()
            ))
            .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<CustomerGuaranteeRow> guaranteesOf(String aadhaar) {
        ScopeFilter scope = DataScopes.filter(PipelinePermissions.PIPELINE_APPLICATION_VIEW);
        return guarantorRepository.findActiveGuaranteesByAadhaar(aadhaar).stream()
            .filter(g -> allows(scope, g.getBranchId(), g.getCreatedBy()))
            .map(g -> new CustomerGuaranteeRow(
                g.getApplicationId(),
                g.getApplicationNumber(),
                g.getBorrowerName(),
                g.getSeqNo(),
                g.getStatus(),
                g.getCurrentStage(),
                g.getAppliedOn() == null ? null : g.getAppliedOn().toLocalDate()
            ))
            .toList();
    }

    private static boolean allows(ScopeFilter scope, Long branchId, Long createdBy) {
        if (!scope.allowsBranch(branchId)) {
            return false;
        }
        return !scope.isOwn() || (createdBy != null && createdBy.equals(scope.userId()));
    }
}
