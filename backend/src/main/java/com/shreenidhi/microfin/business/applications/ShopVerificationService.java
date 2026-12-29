package com.shreenidhi.microfin.business.applications;

import com.shreenidhi.microfin.business.applications.api.ApplicationFileView;
import com.shreenidhi.microfin.business.applications.api.ShopVerificationRequest;
import com.shreenidhi.microfin.business.applications.api.ShopVerificationRoundView;
import com.shreenidhi.microfin.business.applications.api.ShopVerificationView;
import com.shreenidhi.microfin.business.applications.domain.ApplicationFileRepository;
import com.shreenidhi.microfin.business.applications.domain.BusinessApplication;
import com.shreenidhi.microfin.business.applications.domain.ShopVerification;
import com.shreenidhi.microfin.business.applications.domain.ShopVerificationRepository;
import com.shreenidhi.microfin.business.applications.domain.ShopVerificationResult;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.security.DataScopes;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.pipeline.ApplicationStatus;
import com.shreenidhi.microfin.core.pipeline.PipelinePermissions;
import com.shreenidhi.microfin.core.pipeline.StageEngine;
import com.shreenidhi.microfin.core.pipeline.StageRef;
import com.shreenidhi.microfin.core.pipeline.StageStatus;
import com.shreenidhi.microfin.core.products.api.DocumentAppliesTo;
import com.shreenidhi.microfin.core.settings.LookupService;
import java.time.Clock;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Insert-only shop verification visit recording and stage transition (spec §2 rules 5–6). */
@Service
@RequiredArgsConstructor
public class ShopVerificationService {

    private static final String STAGE_SHOP = "SHOP_VERIFICATION";

    private final BusinessApplicationReadService applicationReadService;
    private final BusinessApplicationQueryService applicationQueryService;
    private final ShopVerificationRepository shopVerificationRepository;
    private final ApplicationFileRepository applicationFileRepository;
    private final LookupService lookupService;
    private final StaffReadService staffReadService;
    private final StageEngine stageEngine;
    private final AuditLogService auditLogService;
    private final Clock clock;

    @Transactional(readOnly = true)
    public ShopVerificationView get(Long applicationId) {
        BusinessApplication app = applicationQueryService.loadInViewScope(applicationId);
        return buildView(app);
    }

    @Transactional
    public ShopVerificationView record(Long applicationId, ShopVerificationRequest req) {
        CurrentUser user = CurrentUsers.require();
        BusinessApplication app = applicationReadService.lock(applicationId);
        assertScope(PipelinePermissions.PIPELINE_SHOP_VERIFICATION_ACT, app);

        if (req == null || req.version() == null || req.result() == null
            || req.addressVerified() == null || req.activityVerified() == null || req.existenceVerified() == null) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("request", "VALIDATION_FAILED", "Missing required shop verification fields")));
        }
        String rawRemarks = req.remarks() == null ? "" : req.remarks().trim();
        if (rawRemarks.length() < 5 || rawRemarks.length() > 500) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("remarks", "REMARKS_LENGTH", "Remarks must be between 5 and 500 characters")));
        }

        if (app.getStatus() != ApplicationStatus.IN_PROGRESS
            || !STAGE_SHOP.equals(app.getCurrentStage())
            || (app.getStageStatus() != StageStatus.PENDING && app.getStageStatus() != StageStatus.SENT_BACK)) {
            throw new ConflictException(
                "INVALID_STAGE",
                "Shop verification can only be recorded at stage SHOP_VERIFICATION when IN_PROGRESS");
        }
        if (!req.version().equals(app.getVersion())) {
            throw new ConflictException("STALE_VERSION", "Application has been modified; refresh and retry");
        }

        LocalDate today = AppTime.today(clock);
        LocalDate visitDate = req.visitDate() != null ? req.visitDate() : today;
        if (visitDate.isAfter(today)) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("visitDate", "INVALID_DATE", "visitDate cannot be in the future")));
        }

        String remarks = req.remarks().trim();
        if (req.result() == ShopVerificationResult.APPROVED) {
            if (req.rejectCause() != null) {
                throw new FieldValidationException(List.of(
                    new FieldValidationError("rejectCause", "INVALID_CAUSE", "rejectCause must be null when APPROVED")));
            }
            if (!Boolean.TRUE.equals(req.addressVerified())
                || !Boolean.TRUE.equals(req.activityVerified())
                || !Boolean.TRUE.equals(req.existenceVerified())) {
                throw new RuleViolationException(
                    "SHOP_CHECKS_INCOMPLETE",
                    "All shop verification checks (address, activity, existence) must be verified to approve");
            }
            boolean hasShopPhoto = !applicationFileRepository
                .findByApplicationIdAndAppliesToAndActiveTrueOrderByIdAsc(applicationId, DocumentAppliesTo.SHOP)
                .isEmpty();
            if (!hasShopPhoto) {
                throw new RuleViolationException(
                    "SHOP_PHOTOS_MISSING",
                    "At least one active SHOP photo is required to approve shop verification");
            }
        } else {
            if (req.rejectCause() == null) {
                throw new FieldValidationException(List.of(
                    new FieldValidationError("rejectCause", "CAUSE_REQUIRED", "rejectCause is required when REJECTED")));
            }
        }

        int nextRound = shopVerificationRepository.findMaxRoundNo(applicationId) + 1;
        ShopVerification entity = new ShopVerification();
        entity.setApplicationId(applicationId);
        entity.setRoundNo(nextRound);
        entity.setVisitDate(visitDate);
        entity.setVisitedBy(user.userId());
        entity.setVisitedAt(AppTime.now(clock));
        entity.setAddressVerified(req.addressVerified());
        entity.setActivityVerified(req.activityVerified());
        entity.setExistenceVerified(req.existenceVerified());
        entity.setResult(req.result());
        entity.setRejectCause(req.rejectCause());
        entity.setRemarks(remarks);
        entity.setLatitude(req.latitude());
        entity.setLongitude(req.longitude());

        ShopVerification saved = shopVerificationRepository.saveAndFlush(entity);

        if (req.result() == ShopVerificationResult.APPROVED) {
            stageEngine.complete(new StageRef(LoanType.BUSINESS, applicationId), STAGE_SHOP, remarks);
        } else {
            stageEngine.reject(new StageRef(LoanType.BUSINESS, applicationId), STAGE_SHOP, remarks);
        }

        auditLogService.record(new AuditEvent(
            "sn_business",
            "shop_verification",
            saved.getId(),
            AuditAction.INSERT,
            null,
            Map.of(
                "applicationId", applicationId,
                "roundNo", saved.getRoundNo(),
                "result", saved.getResult().name()
            ),
            null
        ));

        return buildView(app);
    }

    private ShopVerificationView buildView(BusinessApplication app) {
        List<ShopVerification> rounds = shopVerificationRepository
            .findByApplicationIdOrderByRoundNoAsc(app.getId());
        var files = applicationFileRepository
            .findByApplicationIdAndAppliesToAndActiveTrueOrderByIdAsc(app.getId(), DocumentAppliesTo.SHOP);

        List<Long> userIds = rounds.stream().map(ShopVerification::getVisitedBy).distinct().toList();
        Map<Long, String> names = userIds.isEmpty() ? Map.of() : staffReadService.displayNames(userIds);

        Map<String, String> fileLabels = new HashMap<>();
        lookupService.values("FILE_TYPE", false).forEach(v -> fileLabels.put(v.code(), v.label()));
        List<Long> uploaderIds = files.stream().map(f -> f.getCreatedBy()).distinct().toList();
        Map<Long, String> uploaderNames = uploaderIds.isEmpty()
            ? Map.of()
            : staffReadService.displayNames(uploaderIds);

        List<ShopVerificationRoundView> roundViews = rounds.stream()
            .map(r -> new ShopVerificationRoundView(
                r.getId(),
                r.getRoundNo(),
                r.getVisitDate(),
                r.getVisitedBy(),
                names.getOrDefault(r.getVisitedBy(), ""),
                r.getVisitedAt(),
                r.isAddressVerified(),
                r.isActivityVerified(),
                r.isExistenceVerified(),
                r.getResult(),
                r.getRejectCause(),
                r.getRemarks(),
                r.getLatitude(),
                r.getLongitude()
            ))
            .toList();

        List<ApplicationFileView> fileViews = files.stream()
            .map(f -> applicationQueryService.toAppFileView(f, fileLabels, uploaderNames))
            .toList();

        return new ShopVerificationView(app.getId(), app.getVersion(), roundViews, fileViews);
    }

    private static void assertScope(String permissionCode, BusinessApplication app) {
        CurrentUser user = CurrentUsers.require();
        if (!user.hasAction(permissionCode)) {
            throw new ForbiddenException("Missing permission " + permissionCode);
        }
        ScopeFilter scope = DataScopes.filter(permissionCode);
        scope.assertBranch(app.getBranchId());
        if (scope.isOwn() && !app.getCreatedBy().equals(scope.userId())) {
            throw new ForbiddenException("Access denied outside own scope");
        }
    }
}
