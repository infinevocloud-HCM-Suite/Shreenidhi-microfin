package com.shreenidhi.microfin.business.applications;

import com.shreenidhi.microfin.business.applications.api.ApplicationFileSource;
import com.shreenidhi.microfin.business.applications.api.ApplicationFileView;
import com.shreenidhi.microfin.business.applications.api.BusinessApplicationDetail;
import com.shreenidhi.microfin.business.applications.api.BusinessApplicationListRow;
import com.shreenidhi.microfin.business.applications.api.GuarantorView;
import com.shreenidhi.microfin.business.applications.domain.ApplicationFile;
import com.shreenidhi.microfin.business.applications.domain.ApplicationFileRepository;
import com.shreenidhi.microfin.business.applications.domain.BusinessApplication;
import com.shreenidhi.microfin.business.applications.domain.BusinessApplicationRepository;
import com.shreenidhi.microfin.business.applications.domain.Guarantor;
import com.shreenidhi.microfin.business.applications.domain.GuarantorRepository;
import com.shreenidhi.microfin.business.customers.CustomerPermissions;
import com.shreenidhi.microfin.business.customers.CustomerReadService;
import com.shreenidhi.microfin.business.customers.api.CustomerFileSummary;
import com.shreenidhi.microfin.business.customers.api.CustomerSummary;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.security.DataScopes;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.security.ScopeSpecifications;
import com.shreenidhi.microfin.common.text.Mask;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.pipeline.ApplicationStatus;
import com.shreenidhi.microfin.core.pipeline.PipelinePermissions;
import com.shreenidhi.microfin.core.pipeline.StageStatus;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.core.products.api.DocumentAppliesTo;
import com.shreenidhi.microfin.core.settings.LookupService;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only query service for business loan applications with scope filtering and ID masking. */
@Service
@RequiredArgsConstructor
public class BusinessApplicationQueryService {

    private static final int MAX_PAGE_SIZE = 100;

    private final BusinessApplicationRepository applicationRepository;
    private final GuarantorRepository guarantorRepository;
    private final ApplicationFileRepository applicationFileRepository;
    private final CustomerReadService customerReadService;
    private final BranchReadService branchReadService;
    private final ProductCatalog productCatalog;
    private final StaffReadService staffReadService;
    private final LookupService lookupService;

    @Transactional(readOnly = true)
    public Page<BusinessApplicationListRow> list(
        String stage,
        StageStatus stageStatus,
        ApplicationStatus status,
        Long branchId,
        Long customerId,
        String q,
        LocalDate from,
        LocalDate to,
        int page,
        int size,
        String sortBy,
        String sortDir
    ) {
        if (from != null && to != null && from.isAfter(to)) {
            throw new RuleViolationException("INVALID_FILTER", "from date cannot be after to date");
        }
        ScopeFilter scope = DataScopes.filter(PipelinePermissions.PIPELINE_APPLICATION_VIEW)
            .narrowToBranch(branchId);

        Specification<BusinessApplication> spec = ScopeSpecifications.of(
            scope, "branchId", f -> (root, query, cb) -> cb.equal(root.get("createdBy"), f.userId()));

        if (stage != null && !stage.isBlank()) {
            String normalizedStage = stage.trim().toUpperCase(Locale.ROOT);
            spec = spec.and((root, query, cb) -> cb.equal(root.get("currentStage"), normalizedStage));
        }
        if (stageStatus != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("stageStatus"), stageStatus));
        }
        if (status != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("status"), status));
        }
        if (customerId != null) {
            spec = spec.and((root, query, cb) -> cb.equal(root.get("customerId"), customerId));
        }
        if (from != null) {
            spec = spec.and((root, query, cb) -> cb.greaterThanOrEqualTo(root.get("appliedOn"), from));
        }
        if (to != null) {
            spec = spec.and((root, query, cb) -> cb.lessThanOrEqualTo(root.get("appliedOn"), to));
        }
        if (q != null && !q.isBlank()) {
            String like = "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
            spec = spec.and((root, query, cb) -> cb.like(cb.lower(root.get("applicationNumber")), like));
        }

        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), MAX_PAGE_SIZE);
        Sort sort = buildSort(sortBy, sortDir);
        Page<BusinessApplication> results = applicationRepository.findAll(spec, PageRequest.of(safePage, safeSize, sort));

        Set<Long> customerIds = new HashSet<>();
        Set<Long> branchIds = new HashSet<>();
        Set<Long> userIds = new HashSet<>();
        Map<Long, String> productNames = new HashMap<>();
        for (BusinessApplication a : results.getContent()) {
            customerIds.add(a.getCustomerId());
            branchIds.add(a.getBranchId());
            userIds.add(a.getCreatedBy());
            productNames.computeIfAbsent(a.getProductId(), pid -> productCatalog.termsOf(pid).name());
        }
        Map<Long, String> customerNames = customerReadService.namesOf(customerIds);
        Map<Long, String> branchNames = branchReadService.namesOf(branchIds);
        Map<Long, String> staffNames = staffReadService.displayNames(userIds);

        return results.map(a -> new BusinessApplicationListRow(
            a.getId(),
            a.getApplicationNumber(),
            a.getCustomerId(),
            customerNames.getOrDefault(a.getCustomerId(), ""),
            a.getBranchId(),
            branchNames.getOrDefault(a.getBranchId(), ""),
            a.getProductId(),
            productNames.getOrDefault(a.getProductId(), ""),
            a.getRequestedAmount(),
            a.getTenureMonths(),
            a.getCurrentStage(),
            a.getStageStatus(),
            a.getStatus(),
            a.getAppliedOn(),
            a.getCreatedBy(),
            staffNames.getOrDefault(a.getCreatedBy(), "")
        ));
    }

    @Transactional(readOnly = true)
    public BusinessApplicationDetail get(Long id) {
        BusinessApplication app = loadInViewScope(id);
        return toDetail(app);
    }

    @Transactional(readOnly = true)
    public BusinessApplication loadInViewScope(Long id) {
        BusinessApplication app = applicationRepository.findById(id)
            .orElseThrow(() -> new NotFoundException("BusinessApplication", id));
        ScopeFilter scope = DataScopes.filter(PipelinePermissions.PIPELINE_APPLICATION_VIEW);
        scope.assertBranch(app.getBranchId());
        if (scope.isOwn() && !app.getCreatedBy().equals(scope.userId())) {
            throw new ForbiddenException("Access denied outside own application scope");
        }
        return app;
    }

    BusinessApplicationDetail toDetail(BusinessApplication app) {
        CurrentUser user = CurrentUsers.require();
        boolean fullId = user.hasAction(CustomerPermissions.VIEW_FULL_ID);

        CustomerSummary customer = customerReadService.find(app.getCustomerId()).orElse(null);
        String branchName = branchReadService.nameOf(app.getBranchId()).orElse("");
        ProductTerms product = productCatalog.termsOf(app.getProductId());

        Set<Long> userIds = new HashSet<>();
        userIds.add(app.getCreatedBy());
        if (app.getRateOverriddenBy() != null) {
            userIds.add(app.getRateOverriddenBy());
        }
        List<ApplicationFile> appFiles = applicationFileRepository
            .findByApplicationIdAndActiveTrueOrderByUploadedAtDescIdDesc(app.getId());
        appFiles.forEach(f -> userIds.add(f.getCreatedBy()));
        Map<Long, String> staffNames = staffReadService.displayNames(userIds);

        Map<String, String> relationLabels = lookupLabels("RELATION");
        Map<String, String> fileTypeLabels = lookupLabels("FILE_TYPE");

        List<GuarantorView> guarantors = guarantorRepository
            .findByApplicationIdAndActiveTrueOrderBySeqNoAsc(app.getId())
            .stream()
            .map(g -> new GuarantorView(
                g.getId(),
                g.getSeqNo(),
                g.getCustomerId(),
                g.getName(),
                g.getPhone(),
                fullId ? g.getAadhaarNumber() : Mask.aadhaar(g.getAadhaarNumber()),
                g.getPanNumber() == null ? null : (fullId ? g.getPanNumber() : Mask.pan(g.getPanNumber())),
                g.getRelation(),
                relationLabels.getOrDefault(g.getRelation(), g.getRelation()),
                g.getRelationOther(),
                g.getOccupation(),
                g.getAddress()
            ))
            .toList();

        List<ApplicationFileView> applicantFiles = customerReadService.activeFilesOf(app.getCustomerId())
            .stream()
            .map(cf -> toApplicantFileView(cf, fileTypeLabels))
            .toList();

        List<ApplicationFileView> files = appFiles.stream()
            .map(f -> toAppFileView(f, fileTypeLabels, staffNames))
            .toList();

        return new BusinessApplicationDetail(
            app.getId(),
            app.getVersion(),
            app.getApplicationNumber(),
            app.getCustomerId(),
            customer == null ? "" : customer.name(),
            customer == null ? "" : customer.phone(),
            customer == null ? "" : customer.aadhaarNumber(),
            app.getBranchId(),
            branchName,
            app.getProductId(),
            product.code(),
            product.name(),
            app.getRequestedAmount(),
            app.getSanctionedAmount(),
            app.getInterestRate(),
            app.getRateBasis(),
            app.getInterestMethod(),
            app.getRepaymentFrequency(),
            app.getRateOverriddenBy(),
            app.getRateOverriddenBy() == null ? null : staffNames.get(app.getRateOverriddenBy()),
            app.getTenureMonths(),
            app.getLoanPurpose(),
            app.isHasExistingLoan(),
            app.getExistingLoanAmount(),
            app.getExistingLoanProvider(),
            app.getExistingLoanEndDate(),
            app.getShopAddress(),
            app.getYearsInBusiness(),
            app.getMonthlyIncome(),
            app.isTermsAccepted(),
            app.getCurrentStage(),
            app.getStageStatus(),
            app.getStatus(),
            app.getRejectionReason(),
            app.getAppliedOn(),
            app.getCreatedBy(),
            staffNames.getOrDefault(app.getCreatedBy(), ""),
            app.getCreatedAt(),
            guarantors,
            applicantFiles,
            files
        );
    }

    private ApplicationFileView toApplicantFileView(CustomerFileSummary cf, Map<String, String> fileTypeLabels) {
        return new ApplicationFileView(
            cf.id(),
            ApplicationFileSource.CUSTOMER_FILE,
            null,
            DocumentAppliesTo.APPLICANT,
            cf.fileType(),
            cf.fileTypeLabel() != null ? cf.fileTypeLabel() : fileTypeLabels.getOrDefault(cf.fileType(), cf.fileType()),
            cf.fileName(),
            cf.contentType(),
            cf.sizeBytes(),
            cf.uploadedAt(),
            cf.uploadedByName(),
            true,
            null,
            null
        );
    }

    ApplicationFileView toAppFileView(
        ApplicationFile f,
        Map<String, String> fileTypeLabels,
        Map<Long, String> staffNames
    ) {
        return new ApplicationFileView(
            f.getId(),
            ApplicationFileSource.APPLICATION_FILE,
            f.getGuarantorId(),
            f.getAppliesTo(),
            f.getFileType(),
            fileTypeLabels.getOrDefault(f.getFileType(), f.getFileType()),
            f.getFileName(),
            f.getContentType(),
            f.getSizeBytes(),
            f.getUploadedAt(),
            staffNames.getOrDefault(f.getCreatedBy(), ""),
            f.isActive(),
            f.getRemovedAt(),
            f.getRemoveReason()
        );
    }

    private Map<String, String> lookupLabels(String type) {
        Map<String, String> map = new HashMap<>();
        lookupService.values(type, false).forEach(v -> map.put(v.code(), v.label()));
        return map;
    }

    private static Sort buildSort(String sortBy, String sortDir) {
        String field = switch (sortBy == null ? "" : sortBy) {
            case "applicationNumber", "requestedAmount", "appliedOn", "currentStage", "status" -> sortBy;
            default -> "id";
        };
        Sort.Direction dir = "asc".equalsIgnoreCase(sortDir) ? Sort.Direction.ASC : Sort.Direction.DESC;
        return Sort.by(dir, field);
    }
}
