package com.shreenidhi.microfin.group.applications;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.money.Money;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.files.FileLinks;
import com.shreenidhi.microfin.core.files.FileRef;
import com.shreenidhi.microfin.core.files.FileViewLink;
import com.shreenidhi.microfin.core.numbers.NumberGenerator;
import com.shreenidhi.microfin.core.numbers.domain.NumberKind;
import com.shreenidhi.microfin.core.pipeline.ApplicationStatus;
import com.shreenidhi.microfin.core.pipeline.PipelinePermissions;
import com.shreenidhi.microfin.core.pipeline.StageEngine;
import com.shreenidhi.microfin.core.pipeline.StageRef;
import com.shreenidhi.microfin.core.pipeline.StageStatus;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.products.ProductCatalog.DocumentRequirement;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.core.products.api.DocumentAppliesTo;
import com.shreenidhi.microfin.core.products.api.RateBasis;
import com.shreenidhi.microfin.core.products.api.RepaymentFrequency;
import com.shreenidhi.microfin.group.applications.api.GroupApplicationCreateRequest;
import com.shreenidhi.microfin.group.applications.api.GroupApplicationDetail;
import com.shreenidhi.microfin.group.applications.api.GroupApplicationUpdateRequest;
import com.shreenidhi.microfin.group.applications.domain.GroupApplication;
import com.shreenidhi.microfin.group.applications.domain.GroupApplicationRepository;
import com.shreenidhi.microfin.group.applications.domain.GroupDocStatus;
import com.shreenidhi.microfin.group.applications.domain.GroupLoanDocument;
import com.shreenidhi.microfin.group.applications.domain.GroupLoanDocumentRepository;
import com.shreenidhi.microfin.group.centres.CentreReadService;
import com.shreenidhi.microfin.group.centres.CentreReadService.CentreSummary;
import com.shreenidhi.microfin.group.centres.domain.CentreStatus;
import com.shreenidhi.microfin.group.members.MemberReadService;
import com.shreenidhi.microfin.group.members.MemberReadService.MemberFileSnapshot;
import com.shreenidhi.microfin.group.members.domain.MemberFileAppliesTo;
import com.shreenidhi.microfin.ledger.domain.LoanStatus;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccountRepository;
import com.shreenidhi.microfin.ledger.schedule.EffectiveRate;
import com.shreenidhi.microfin.ledger.schedule.RateResolver;
import com.shreenidhi.microfin.ledger.schedule.api.RateSource;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Creates, updates, and submits group member loan applications at the {@code APPLY} stage (T-43). */
@Service
@RequiredArgsConstructor
public class GroupApplicationService {

    private static final String STAGE_APPLY = "APPLY";
    private static final Set<ApplicationStatus> OPEN_STATUSES =
        EnumSet.of(ApplicationStatus.IN_PROGRESS, ApplicationStatus.APPROVED);
    private static final Set<LoanStatus> ACTIVE_LOAN_STATUSES =
        EnumSet.of(LoanStatus.ACTIVE, LoanStatus.OVERDUE, LoanStatus.NPA);

    private final GroupApplicationRepository applicationRepository;
    private final GroupLoanDocumentRepository documentRepository;
    private final GroupApplicationQueryService queryService;
    private final MemberReadService memberReadService;
    private final CentreReadService centreReadService;
    private final GroupLoanAccountRepository loanAccountRepository;
    private final ProductCatalog productCatalog;
    private final NumberGenerator numberGenerator;
    private final StageEngine stageEngine;
    private final AuditLogService auditLogService;
    private final FileLinks fileLinks;
    private final Clock clock;

    @Transactional
    public GroupApplicationDetail create(GroupApplicationCreateRequest req) {
        CurrentUser user = CurrentUsers.require();
        LocalDate today = AppTime.today(clock);

        CentreSummary centre = validateEligibility(req.memberId(), user);
        if (applicationRepository.existsByMemberIdAndStatusIn(req.memberId(), OPEN_STATUSES)) {
            throw new ConflictException("OPEN_APPLICATION_EXISTS",
                "Member already has an open loan application");
        }

        ProductTerms terms = validateProductAndTerms(
            req.productId(), req.requestedAmount(), req.tenureMonths(), req.repaymentFrequency(), req.memberId());
        EffectiveRate effectiveRate = RateResolver.resolve(terms, req.interestRate(), null, user);
        validateMandatoryDocuments(req.memberId(), terms.productId());

        String appNumber = numberGenerator.next(NumberKind.APPLICATION, LoanType.GROUP, centre.branchId(), today);

        GroupApplication app = new GroupApplication();
        app.setApplicationNumber(appNumber);
        app.setMemberId(req.memberId());
        app.setCentreId(centre.id());
        app.setBranchId(centre.branchId());
        app.setProductId(terms.productId());
        app.setRequestedAmount(Money.scale(req.requestedAmount()));
        app.setSanctionedAmount(Money.scale(req.requestedAmount()));
        app.setInterestRate(effectiveRate.rate());
        app.setRateBasis(RateBasis.valueOf(effectiveRate.basis().name()));
        app.setInterestMethod(terms.interestMethod());
        app.setRepaymentFrequency(req.repaymentFrequency());
        app.setRateOverriddenBy(effectiveRate.source() == RateSource.OVERRIDE ? user.userId() : null);
        app.setTenureMonths(req.tenureMonths());
        app.setLoanPurpose(trimToNull(req.loanPurpose()));
        app.setAppliedOn(today);

        GroupApplication saved = applicationRepository.saveAndFlush(app);

        auditLogService.record(new AuditEvent(
            "sn_group", "member_loan_application", saved.getId(), AuditAction.INSERT,
            null,
            Map.of(
                "applicationNumber", saved.getApplicationNumber(),
                "memberId", saved.getMemberId(),
                "centreId", saved.getCentreId(),
                "productId", saved.getProductId(),
                "requestedAmount", saved.getRequestedAmount()
            ),
            null
        ));

        return queryService.get(saved.getId());
    }

    @Transactional
    public GroupApplicationDetail update(Long id, GroupApplicationUpdateRequest req) {
        CurrentUser user = CurrentUsers.require();
        GroupApplication app = applicationRepository.findByIdForUpdate(id)
            .orElseThrow(() -> new NotFoundException("GroupApplication", id));
        assertBranch(user, PipelinePermissions.PIPELINE_APPLY_ACT, app.getBranchId());

        if (!Objects.equals(app.getVersion(), req.version())) {
            throw new ConflictException("STALE_VERSION", "Application was updated by another user");
        }
        assertEditableApplyStage(app);

        validateEligibility(app.getMemberId(), user);
        ProductTerms terms = validateProductAndTerms(
            req.productId(), req.requestedAmount(), req.tenureMonths(), req.repaymentFrequency(), app.getMemberId());
        validateMandatoryDocuments(app.getMemberId(), terms.productId());

        boolean rateOrProductChanged = !Objects.equals(app.getProductId(), terms.productId())
            || (req.interestRate() != null && req.interestRate().compareTo(app.getInterestRate()) != 0);
        if (rateOrProductChanged) {
            EffectiveRate effectiveRate = RateResolver.resolve(terms, req.interestRate(), null, user);
            app.setInterestRate(effectiveRate.rate());
            app.setRateBasis(RateBasis.valueOf(effectiveRate.basis().name()));
            app.setRateOverriddenBy(effectiveRate.source() == RateSource.OVERRIDE ? user.userId() : null);
        }

        app.setProductId(terms.productId());
        app.setRequestedAmount(Money.scale(req.requestedAmount()));
        app.setSanctionedAmount(Money.scale(req.requestedAmount()));
        app.setInterestMethod(terms.interestMethod());
        app.setRepaymentFrequency(req.repaymentFrequency());
        app.setTenureMonths(req.tenureMonths());
        app.setLoanPurpose(trimToNull(req.loanPurpose()));

        applicationRepository.saveAndFlush(app);

        auditLogService.record(new AuditEvent(
            "sn_group", "member_loan_application", app.getId(), AuditAction.UPDATE,
            null,
            Map.of(
                "productId", app.getProductId(),
                "requestedAmount", app.getRequestedAmount(),
                "tenureMonths", app.getTenureMonths()
            ),
            null
        ));

        return queryService.get(app.getId());
    }

    @Transactional
    public GroupApplicationDetail submit(Long id) {
        CurrentUser user = CurrentUsers.require();
        GroupApplication app = applicationRepository.findByIdForUpdate(id)
            .orElseThrow(() -> new NotFoundException("GroupApplication", id));
        assertBranch(user, PipelinePermissions.PIPELINE_APPLY_ACT, app.getBranchId());
        assertEditableApplyStage(app);

        validateEligibility(app.getMemberId(), user);
        ProductTerms terms = validateProductAndTerms(
            app.getProductId(), app.getRequestedAmount(), app.getTenureMonths(),
            app.getRepaymentFrequency(), app.getMemberId());
        validateMandatoryDocuments(app.getMemberId(), terms.productId());

        syncLoanDocuments(app.getId(), app.getMemberId());
        StageRef ref = new StageRef(LoanType.GROUP, app.getId());
        if (app.getCurrentStage() == null) {
            stageEngine.start(ref);
        } else {
            stageEngine.complete(ref, STAGE_APPLY, null);
        }

        return queryService.get(app.getId());
    }

    @Transactional
    public FileViewLink fileLink(Long applicationId, Long memberFileId) {
        GroupApplication app = queryService.loadInViewScope(applicationId);
        FileRef ref = memberReadService.activeFileRef(app.getMemberId(), memberFileId)
            .orElseThrow(() -> new NotFoundException("MemberFile", memberFileId));
        return fileLinks.issue(ref);
    }

    void syncLoanDocuments(Long applicationId, Long memberId) {
        Set<Long> existingFileIds = documentRepository.findByApplicationIdOrderByIdAsc(applicationId).stream()
            .map(GroupLoanDocument::getMemberFileId)
            .collect(Collectors.toSet());
        for (MemberFileSnapshot file : memberReadService.activeFilesOf(memberId)) {
            if (!existingFileIds.contains(file.id())) {
                GroupLoanDocument doc = new GroupLoanDocument();
                doc.setApplicationId(applicationId);
                doc.setMemberFileId(file.id());
                doc.setVerificationStatus(GroupDocStatus.PENDING);
                documentRepository.save(doc);
            }
        }
        documentRepository.flush();
    }

    private CentreSummary validateEligibility(Long memberId, CurrentUser user) {
        if (!memberReadService.canApply(memberId)) {
            throw new ConflictException("MEMBER_NOT_ACTIVE", "Member must be ACTIVE to apply for a loan");
        }
        if (!memberReadService.hasNominee(memberId)) {
            throw new ConflictException("NOMINEE_REQUIRED", "Member must have a nominee before applying");
        }
        Long centreId = centreReadService.activeCentreIdForMember(memberId)
            .orElseThrow(() -> new ConflictException("MEMBER_NOT_IN_CENTRE",
                "Member must belong to an active centre"));
        CentreSummary centre = centreReadService.summary(centreId)
            .orElseThrow(() -> new ConflictException("MEMBER_NOT_IN_CENTRE", "Centre not found"));
        if (centre.status() != CentreStatus.ACTIVE) {
            throw new ConflictException("CENTRE_NOT_ACTIVE", "Member's centre must be ACTIVE");
        }
        if (!centreReadService.meetsMinMembers(centreId)) {
            throw new ConflictException("CENTRE_BELOW_MIN_MEMBERS",
                "Centre does not meet its minimum member requirement");
        }
        assertBranch(user, PipelinePermissions.PIPELINE_APPLY_ACT, centre.branchId());
        return centre;
    }

    static void assertBranch(CurrentUser user, String permission, Long branchId) {
        DataScope scope = user.scopeOf(permission)
            .orElseThrow(() -> new ForbiddenException("Missing permission: " + permission));
        if (scope != DataScope.ALL && (branchId == null || !user.branchIds().contains(branchId))) {
            throw new ForbiddenException("Access denied outside branch scope");
        }
    }

    private ProductTerms validateProductAndTerms(
        Long productId,
        BigDecimal requestedAmount,
        Integer tenureMonths,
        RepaymentFrequency frequency,
        Long memberId
    ) {
        ProductTerms terms = productCatalog.termsOf(productId);
        if (!terms.active() || terms.loanType() != LoanType.GROUP) {
            throw new FieldValidationException(List.of(new FieldValidationError(
                "productId", "INVALID_PRODUCT", "Product must be an active GROUP loan product")));
        }
        BigDecimal scaledAmount = Money.scale(requestedAmount);
        if (scaledAmount.compareTo(terms.minAmount()) < 0 || scaledAmount.compareTo(terms.maxAmount()) > 0) {
            throw new FieldValidationException(List.of(new FieldValidationError(
                "requestedAmount", "AMOUNT_OUT_OF_RANGE",
                "Amount must be between " + terms.minAmount() + " and " + terms.maxAmount())));
        }
        if (!productCatalog.tenuresFor(productId, scaledAmount).contains(tenureMonths)) {
            throw new FieldValidationException(List.of(new FieldValidationError(
                "tenureMonths", "INVALID_TENURE", "Tenure is not allowed for this product and amount")));
        }
        if (!terms.allowedFrequencies().contains(frequency)) {
            throw new FieldValidationException(List.of(new FieldValidationError(
                "repaymentFrequency", "INVALID_FREQUENCY", "Repayment frequency is not allowed for this product")));
        }
        if (terms.maxActiveLoansPerPerson() > 0) {
            long activeLoans = loanAccountRepository.countByBorrowerIdAndStatusIn(memberId, ACTIVE_LOAN_STATUSES);
            if (activeLoans >= terms.maxActiveLoansPerPerson()) {
                throw new ConflictException("MAX_ACTIVE_LOANS_REACHED",
                    "Member already has the maximum allowed active loans (" + terms.maxActiveLoansPerPerson() + ")");
            }
        }
        return terms;
    }

    private void validateMandatoryDocuments(Long memberId, Long productId) {
        List<DocumentRequirement> required = productCatalog.documentsFor(productId, STAGE_APPLY).stream()
            .filter(DocumentRequirement::mandatory)
            .toList();
        if (required.isEmpty()) {
            return;
        }
        List<MemberFileSnapshot> files = memberReadService.activeFilesOf(memberId);
        for (DocumentRequirement req : required) {
            MemberFileAppliesTo target = mapAppliesTo(req.appliesTo());
            boolean present = files.stream()
                .anyMatch(f -> f.appliesTo() == target && req.documentType().equalsIgnoreCase(f.fileType()));
            if (!present) {
                throw new RuleViolationException("MISSING_MANDATORY_DOCUMENT",
                    "Missing mandatory " + req.appliesTo() + " document: " + req.documentType());
            }
        }
    }

    static MemberFileAppliesTo mapAppliesTo(DocumentAppliesTo appliesTo) {
        return appliesTo == DocumentAppliesTo.NOMINEE
            ? MemberFileAppliesTo.NOMINEE
            : MemberFileAppliesTo.MEMBER;
    }

    private static void assertEditableApplyStage(GroupApplication app) {
        if (app.getStatus() != ApplicationStatus.IN_PROGRESS) {
            throw new ConflictException("STAGE_NOT_EDITABLE",
                "Application can only be edited or submitted while IN_PROGRESS");
        }
        boolean isDraft = app.getCurrentStage() == null && app.getStageStatus() == StageStatus.PENDING;
        boolean isEditableApply = STAGE_APPLY.equals(app.getCurrentStage())
            && (app.getStageStatus() == StageStatus.PENDING || app.getStageStatus() == StageStatus.SENT_BACK);
        if (!isDraft && !isEditableApply) {
            throw new ConflictException("STAGE_NOT_EDITABLE",
                "Application can only be edited or submitted while in draft or APPLY stage");
        }
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
