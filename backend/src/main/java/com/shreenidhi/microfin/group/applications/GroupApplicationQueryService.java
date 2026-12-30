package com.shreenidhi.microfin.group.applications;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.pipeline.ApplicationStatus;
import com.shreenidhi.microfin.core.pipeline.PipelinePermissions;
import com.shreenidhi.microfin.core.pipeline.PipelineSettings;
import com.shreenidhi.microfin.core.pipeline.StageStatus;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.core.settings.AppSettings;
import com.shreenidhi.microfin.group.applications.api.GroupApplicationDetail;
import com.shreenidhi.microfin.group.applications.api.GroupApplicationListRow;
import com.shreenidhi.microfin.group.applications.api.GroupDocumentView;
import com.shreenidhi.microfin.group.applications.api.GroupTeleAttemptView;
import com.shreenidhi.microfin.group.applications.api.GroupTeleVerificationView;
import com.shreenidhi.microfin.group.applications.domain.GroupApplication;
import com.shreenidhi.microfin.group.applications.domain.GroupApplicationRepository;
import com.shreenidhi.microfin.group.applications.domain.GroupDocStatus;
import com.shreenidhi.microfin.group.applications.domain.GroupLoanDocument;
import com.shreenidhi.microfin.group.applications.domain.GroupLoanDocumentRepository;
import com.shreenidhi.microfin.group.applications.domain.GroupTeleVerification;
import com.shreenidhi.microfin.group.applications.domain.GroupTeleVerificationRepository;
import com.shreenidhi.microfin.group.centres.CentreReadService;
import com.shreenidhi.microfin.group.centres.CentreReadService.CentreSummary;
import com.shreenidhi.microfin.group.members.MemberReadService;
import com.shreenidhi.microfin.group.members.MemberReadService.MemberBasicInfo;
import com.shreenidhi.microfin.group.members.MemberReadService.MemberFileSnapshot;
import com.shreenidhi.microfin.group.members.api.MemberSummary;
import jakarta.persistence.criteria.Predicate;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Read-only query and projection service for group loan applications (T-43). */
@Service
@RequiredArgsConstructor
public class GroupApplicationQueryService {

    private final GroupApplicationRepository applicationRepository;
    private final GroupLoanDocumentRepository documentRepository;
    private final GroupTeleVerificationRepository teleRepository;
    private final MemberReadService memberReadService;
    private final CentreReadService centreReadService;
    private final BranchReadService branchReadService;
    private final ProductCatalog productCatalog;
    private final StaffReadService staffReadService;
    private final AuditLogService auditLogService;
    private final AppSettings appSettings;

    @Transactional(readOnly = true)
    public Page<GroupApplicationListRow> list(
        String stage,
        String stageStatus,
        String status,
        Long branchId,
        Long centreId,
        Long memberId,
        String q,
        LocalDate from,
        LocalDate to,
        int page,
        int size
    ) {
        CurrentUser user = CurrentUsers.require();
        DataScope scope = user.scopeOf(PipelinePermissions.PIPELINE_APPLICATION_VIEW)
            .orElseThrow(() -> new ForbiddenException("Missing permission: " + PipelinePermissions.PIPELINE_APPLICATION_VIEW));
        Set<Long> allowedBranches = user.branchIds();
        List<Long> heldCentres = scope == DataScope.OWN
            ? centreReadService.activeCentreIdsForAgent(user.userId())
            : List.of();

        Specification<GroupApplication> spec = (root, query, cb) -> {
            List<Predicate> preds = new ArrayList<>();
            if (scope == DataScope.BRANCH) {
                if (allowedBranches.isEmpty()) {
                    preds.add(cb.disjunction());
                } else {
                    preds.add(root.get("branchId").in(allowedBranches));
                }
            } else if (scope == DataScope.OWN) {
                Predicate createdByMe = cb.equal(root.get("createdBy"), user.userId());
                if (heldCentres.isEmpty()) {
                    preds.add(createdByMe);
                } else {
                    preds.add(cb.or(createdByMe, root.get("centreId").in(heldCentres)));
                }
            }
            if (stage != null && !stage.isBlank() && !"ALL".equalsIgnoreCase(stage)) {
                String normalizedStage = stage.trim().toUpperCase(Locale.ROOT);
                if ("APPLY".equals(normalizedStage)) {
                    preds.add(cb.or(
                        cb.isNull(root.get("currentStage")),
                        cb.equal(root.get("currentStage"), "APPLY")));
                } else {
                    preds.add(cb.equal(root.get("currentStage"), normalizedStage));
                }
            }
            if (stageStatus != null && !stageStatus.isBlank()) {
                preds.add(cb.equal(root.get("stageStatus"),
                    StageStatus.valueOf(stageStatus.trim().toUpperCase(Locale.ROOT))));
            }
            if (status != null && !status.isBlank()) {
                preds.add(cb.equal(root.get("status"),
                    ApplicationStatus.valueOf(status.trim().toUpperCase(Locale.ROOT))));
            }
            if (branchId != null) {
                preds.add(cb.equal(root.get("branchId"), branchId));
            }
            if (centreId != null) {
                preds.add(cb.equal(root.get("centreId"), centreId));
            }
            if (memberId != null) {
                preds.add(cb.equal(root.get("memberId"), memberId));
            }
            if (q != null && !q.isBlank()) {
                String like = "%" + q.trim().toLowerCase(Locale.ROOT) + "%";
                preds.add(cb.like(cb.lower(root.get("applicationNumber")), like));
            }
            if (from != null) {
                preds.add(cb.greaterThanOrEqualTo(root.get("appliedOn"), from));
            }
            if (to != null) {
                preds.add(cb.lessThanOrEqualTo(root.get("appliedOn"), to));
            }
            return cb.and(preds.toArray(Predicate[]::new));
        };

        Pageable pageable = PageRequest.of(
            Math.max(0, page),
            Math.min(100, Math.max(1, size)),
            Sort.by(Sort.Direction.DESC, "appliedOn", "id")
        );
        Page<GroupApplication> apps = applicationRepository.findAll(spec, pageable);
        List<GroupApplication> content = apps.getContent();
        Map<Long, ProductTerms> products = productCatalog.productsFor(LoanType.GROUP).stream()
            .collect(Collectors.toMap(ProductTerms::productId, p -> p, (a, b) -> a));
        Set<Long> memberIds = content.stream().map(GroupApplication::getMemberId).collect(Collectors.toSet());
        Set<Long> centreIds = content.stream().map(GroupApplication::getCentreId).collect(Collectors.toSet());
        Set<Long> branchIds = content.stream().map(GroupApplication::getBranchId).collect(Collectors.toSet());

        Map<Long, MemberBasicInfo> members = memberReadService.basicInfoOf(memberIds);
        Map<Long, String> centreNames = centreReadService.namesOf(centreIds);
        Map<Long, String> branchNames = branchReadService.namesOf(branchIds);

        return apps.map(a -> toListRow(
            a,
            products.get(a.getProductId()),
            members.get(a.getMemberId()),
            centreNames.get(a.getCentreId()),
            branchNames.get(a.getBranchId())));
    }

    @Transactional(readOnly = true)
    public GroupApplicationDetail get(Long id) {
        GroupApplication app = loadInViewScope(id);
        return toDetail(app);
    }

    public GroupApplication loadInViewScope(Long id) {
        CurrentUser user = CurrentUsers.require();
        GroupApplication app = applicationRepository.findById(id)
            .orElseThrow(() -> new NotFoundException("GroupApplication", id));
        assertViewScope(user, app);
        return app;
    }

    public void assertViewScope(CurrentUser user, GroupApplication app) {
        assertScope(user, PipelinePermissions.PIPELINE_APPLICATION_VIEW, app);
    }

    public void assertScope(CurrentUser user, String permission, GroupApplication app) {
        DataScope scope = user.scopeOf(permission)
            .orElseThrow(() -> new ForbiddenException("Missing permission: " + permission));
        switch (scope) {
            case ALL -> { }
            case BRANCH -> {
                if (!user.branchIds().contains(app.getBranchId())) {
                    throw new ForbiddenException("Access denied outside branch scope");
                }
            }
            case OWN -> {
                boolean createdByMe = Objects.equals(app.getCreatedBy(), user.userId());
                boolean agentOfCentre = centreReadService.activeCentreIdsForAgent(user.userId())
                    .contains(app.getCentreId());
                if (!createdByMe && !agentOfCentre) {
                    throw new ForbiddenException("SCOPE_DENIED", "You do not have access to this application");
                }
            }
        }
    }

    @Transactional(readOnly = true)
    public List<GroupDocumentView> documentsOf(Long applicationId, Long memberId) {
        CurrentUser user = CurrentUsers.require();
        List<MemberFileSnapshot> activeFiles = memberReadService.activeFilesOf(memberId);
        Map<Long, GroupLoanDocument> docByFile = documentRepository.findByApplicationIdOrderByIdAsc(applicationId)
            .stream()
            .collect(Collectors.toMap(GroupLoanDocument::getMemberFileId, d -> d, (a, b) -> a));

        List<Long> fileIds = activeFiles.stream().map(MemberFileSnapshot::id).toList();
        Set<Long> viewedIds = auditLogService.viewedRowIds("sn_group", "member_file", fileIds, user.userId());

        Set<Long> verifierIds = docByFile.values().stream()
            .map(GroupLoanDocument::getVerifiedBy)
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());
        Map<Long, String> staffNames = staffNames(verifierIds);

        List<GroupDocumentView> views = new ArrayList<>();
        for (MemberFileSnapshot file : activeFiles) {
            GroupLoanDocument doc = docByFile.get(file.id());
            views.add(new GroupDocumentView(
                doc == null ? null : doc.getId(),
                file.id(),
                file.appliesTo(),
                file.fileType(),
                file.fileName(),
                file.contentType(),
                file.sizeBytes(),
                doc == null ? GroupDocStatus.PENDING : doc.getVerificationStatus(),
                doc == null ? null : doc.getVerifiedBy(),
                doc == null || doc.getVerifiedBy() == null ? null : staffNames.get(doc.getVerifiedBy()),
                doc == null ? null : doc.getVerifiedAt(),
                doc == null ? null : doc.getRemarks(),
                viewedIds.contains(file.id())
            ));
        }
        return views;
    }

    @Transactional(readOnly = true)
    public GroupTeleVerificationView teleVerificationOf(GroupApplication app) {
        List<GroupTeleVerification> rows = teleRepository.findByApplicationIdOrderByAttemptNoAsc(app.getId());
        long maxAttempts = appSettings.getLong(PipelineSettings.KEY_TELE_MAX_ATTEMPTS);
        long failed = rows.stream().filter(r -> r.getResult().isFailed()).count();
        long remaining = Math.max(0L, maxAttempts - failed);
        boolean verified = !rows.isEmpty() && !rows.getLast().getResult().isFailed();

        Set<Long> callers = rows.stream().map(GroupTeleVerification::getCalledBy).collect(Collectors.toSet());
        Map<Long, String> names = staffNames(callers);
        String phone = memberReadService.phoneOf(app.getMemberId()).orElse(null);

        List<GroupTeleAttemptView> attempts = rows.stream()
            .map(r -> new GroupTeleAttemptView(
                r.getId(),
                r.getPerson(),
                r.getPhoneCalled(),
                r.getAttemptNo(),
                r.getCallDate(),
                r.getCalledAt(),
                r.getCalledBy(),
                names.get(r.getCalledBy()),
                r.getResult(),
                r.getNextCallOn(),
                r.getRemarks()
            ))
            .toList();

        return new GroupTeleVerificationView(phone, failed, maxAttempts, remaining, verified, attempts);
    }

    private GroupApplicationListRow toListRow(
        GroupApplication app,
        ProductTerms product,
        MemberBasicInfo member,
        String centreName,
        String branchName
    ) {
        return new GroupApplicationListRow(
            app.getId(),
            app.getApplicationNumber(),
            app.getMemberId(),
            member == null ? null : member.memberNumber(),
            member == null ? null : member.name(),
            member == null ? null : member.phone(),
            app.getCentreId(),
            centreName,
            app.getBranchId(),
            branchName,
            app.getProductId(),
            product == null ? null : product.name(),
            app.getRequestedAmount(),
            app.getSanctionedAmount(),
            app.getTenureMonths(),
            app.getRepaymentFrequency(),
            app.getCurrentStage(),
            app.getStageStatus(),
            app.getStatus(),
            app.getAppliedOn()
        );
    }

    private GroupApplicationDetail toDetail(GroupApplication app) {
        MemberSummary member = memberReadService.find(app.getMemberId()).orElse(null);
        CentreSummary centre = centreReadService.summary(app.getCentreId()).orElse(null);
        String branchName = branchReadService.nameOf(app.getBranchId()).orElse(null);
        ProductTerms product = productCatalog.termsOf(app.getProductId());
        return new GroupApplicationDetail(
            app.getId(),
            app.getApplicationNumber(),
            member,
            app.getCentreId(),
            centre == null ? null : centre.centreNumber(),
            centre == null ? null : centre.name(),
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
            app.getTenureMonths(),
            app.getLoanPurpose(),
            app.getCurrentStage(),
            app.getStageStatus(),
            app.getStatus(),
            app.getRejectionReason(),
            app.getAppliedOn(),
            app.getVersion(),
            app.getCreatedAt(),
            app.getCreatedBy(),
            documentsOf(app.getId(), app.getMemberId()),
            teleVerificationOf(app)
        );
    }

    private Map<Long, String> staffNames(Set<Long> userIds) {
        if (userIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, String> names = new HashMap<>();
        staffReadService.displayNames(userIds).forEach(names::put);
        return names;
    }
}
