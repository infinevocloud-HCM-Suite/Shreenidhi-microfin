package com.shreenidhi.microfin.business.applications;

import com.shreenidhi.microfin.business.applications.BusinessApplicationValidator.NormalizedGuarantor;
import com.shreenidhi.microfin.business.applications.api.BusinessApplicationCreateRequest;
import com.shreenidhi.microfin.business.applications.api.BusinessApplicationDetail;
import com.shreenidhi.microfin.business.applications.api.BusinessApplicationUpdateRequest;
import com.shreenidhi.microfin.business.applications.domain.ApplicationFile;
import com.shreenidhi.microfin.business.applications.domain.ApplicationFileRepository;
import com.shreenidhi.microfin.business.applications.domain.BusinessApplication;
import com.shreenidhi.microfin.business.applications.domain.BusinessApplicationRepository;
import com.shreenidhi.microfin.business.applications.domain.Guarantor;
import com.shreenidhi.microfin.business.applications.domain.GuarantorLockRepository;
import com.shreenidhi.microfin.business.applications.domain.GuarantorRepository;
import com.shreenidhi.microfin.business.customers.CustomerReadService;
import com.shreenidhi.microfin.business.customers.CustomerReadService.ApplicantSnapshot;
import com.shreenidhi.microfin.business.customers.domain.CustomerStatus;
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
import com.shreenidhi.microfin.common.security.DataScopes;
import com.shreenidhi.microfin.common.security.RoleLoanType;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.masters.BranchReadService;
import com.shreenidhi.microfin.core.numbers.NumberGenerator;
import com.shreenidhi.microfin.core.numbers.domain.NumberKind;
import com.shreenidhi.microfin.core.pipeline.ApplicationStatus;
import com.shreenidhi.microfin.core.pipeline.PipelinePermissions;
import com.shreenidhi.microfin.core.pipeline.StageEngine;
import com.shreenidhi.microfin.core.pipeline.StageRef;
import com.shreenidhi.microfin.core.pipeline.StageStatus;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.core.products.api.RateBasis;
import com.shreenidhi.microfin.core.products.api.RepaymentFrequency;
import com.shreenidhi.microfin.core.settings.LookupService;
import com.shreenidhi.microfin.ledger.domain.business.BusinessLoanAccountRepository;
import com.shreenidhi.microfin.ledger.schedule.EffectiveRate;
import com.shreenidhi.microfin.ledger.schedule.LedgerEnums;
import com.shreenidhi.microfin.ledger.schedule.RateResolver;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Creates and updates business loan applications (spec §2 rules 1–15, §8.1–8.2). */
@Service
@RequiredArgsConstructor
public class BusinessApplicationService {

    private static final Set<ApplicationStatus> OPEN_APPLICATION_STATUSES = EnumSet.of(
        ApplicationStatus.IN_PROGRESS, ApplicationStatus.APPROVED);

    private final BusinessApplicationRepository applicationRepository;
    private final BusinessApplicationReadService applicationReadService;
    private final GuarantorRepository guarantorRepository;
    private final GuarantorLockRepository guarantorLockRepository;
    private final ApplicationFileRepository applicationFileRepository;
    private final CustomerReadService customerReadService;
    private final BusinessLoanAccountRepository loanAccountRepository;
    private final BranchReadService branchReadService;
    private final ProductCatalog productCatalog;
    private final LookupService lookupService;
    private final NumberGenerator numberGenerator;
    private final StageEngine stageEngine;
    private final AuditLogService auditLogService;
    private final BusinessApplicationQueryService queryService;
    private final jakarta.validation.Validator validator;
    private final Clock clock;

    @Transactional
    public BusinessApplicationDetail create(BusinessApplicationCreateRequest req) {
        validateBean(req);
        CurrentUser user = CurrentUsers.require();
        LocalDate today = AppTime.today(clock);
        LocalDateTime now = AppTime.now(clock);

        // 1. Validate request shape (branch, extra fields, guarantors, product, terms, frequency, rate)
        List<FieldValidationError> errors = new ArrayList<>();
        if (!branchReadService.activeBranchIds(List.of(RoleLoanType.BUSINESS, RoleLoanType.BOTH))
                .contains(req.branchId())) {
            errors.add(new FieldValidationError(
                "branchId", "INACTIVE_BRANCH", "Branch is inactive or does not support business loans"));
        }
        List<NormalizedGuarantor> guarantors = BusinessApplicationValidator.validateGuarantors(
            req.guarantors(), lookupService, errors);
        boolean hasExistingLoan = Boolean.TRUE.equals(req.hasExistingLoan());
        boolean termsAccepted = Boolean.TRUE.equals(req.termsAccepted());
        BusinessApplicationValidator.validateExtraFields(
            termsAccepted,
            hasExistingLoan,
            req.existingLoanAmount(),
            req.monthlyIncome(),
            req.yearsInBusiness(),
            errors);

        DataScopes.filter(PipelinePermissions.PIPELINE_APPLY_ACT).assertBranch(req.branchId());

        ProductTerms terms = BusinessApplicationValidator.requireActiveBusinessProduct(
            productCatalog, req.productId(), today);
        RepaymentFrequency frequency = BusinessApplicationValidator.validateTerms(
            productCatalog, terms, req.requestedAmount(), req.tenureMonths(), req.repaymentFrequency());
        EffectiveRate effectiveRate = RateResolver.resolve(
            terms,
            req.interestRate(),
            req.rateBasis() == null ? null : LedgerEnums.of(req.rateBasis()),
            user);

        // 2. Lock in exact spec order: customer -> guarantor_lock (ascending Aadhaar) -> number_sequence
        ApplicantSnapshot customer = customerReadService.lock(req.customerId())
            .orElseThrow(() -> new NotFoundException("Customer", req.customerId()));
        lockGuarantorsInOrder(guarantors, now, user.userId());

        // 3. Check post-lock rules: customer eligibility, one-in-progress, max active loans, guarantor rules
        checkCustomerEligible(customer);
        if (!applicationRepository.findOpenIdsByCustomerIdForUpdate(customer.id(), OPEN_APPLICATION_STATUSES).isEmpty()) {
            throw new ConflictException(
                "APPLICATION_IN_PROGRESS", "Customer already has an application in progress");
        }
        checkMaxActiveLoans(customer.id(), terms.maxActiveLoansPerPerson(), null);
        List<Long> guarantorCustomerIds = checkGuarantorsPostLock(customer, guarantors, null);

        // 4. Persist application + guarantors, audit, and start StageEngine
        String appNumber = numberGenerator.next(NumberKind.APPLICATION, LoanType.BUSINESS, req.branchId(), today);
        BigDecimal requestedAmount = Money.scale(req.requestedAmount());

        BusinessApplication app = new BusinessApplication();
        app.setApplicationNumber(appNumber);
        app.setCustomerId(customer.id());
        app.setBranchId(req.branchId());
        app.setProductId(terms.productId());
        app.setRequestedAmount(requestedAmount);
        app.setSanctionedAmount(requestedAmount);
        app.setInterestRate(effectiveRate.rate());
        app.setRateBasis(RateBasis.valueOf(effectiveRate.basis().name()));
        app.setInterestMethod(terms.interestMethod());
        app.setRepaymentFrequency(frequency);
        app.setRateOverriddenBy(
            effectiveRate.source() == com.shreenidhi.microfin.ledger.schedule.api.RateSource.OVERRIDE
                ? user.userId()
                : null);
        app.setTenureMonths(req.tenureMonths());
        app.setLoanPurpose(BusinessApplicationValidator.trimToNull(req.loanPurpose()));
        app.setHasExistingLoan(hasExistingLoan);
        app.setExistingLoanAmount(hasExistingLoan ? Money.scale(req.existingLoanAmount()) : null);
        app.setExistingLoanProvider(
            hasExistingLoan ? BusinessApplicationValidator.trimToNull(req.existingLoanProvider()) : null);
        app.setExistingLoanEndDate(hasExistingLoan ? req.existingLoanEndDate() : null);
        app.setShopAddress(BusinessApplicationValidator.trimToNull(req.shopAddress()));
        app.setYearsInBusiness(req.yearsInBusiness());
        app.setMonthlyIncome(req.monthlyIncome() == null ? null : Money.scale(req.monthlyIncome()));
        app.setTermsAccepted(true);
        app.setAppliedOn(today);

        BusinessApplication saved = applicationRepository.saveAndFlush(app);
        for (int i = 0; i < guarantors.size(); i++) {
            insertGuarantor(saved.getId(), guarantors.get(i), guarantorCustomerIds.get(i));
        }

        auditLogService.record(new AuditEvent(
            "sn_business",
            "loan_application",
            saved.getId(),
            AuditAction.INSERT,
            null,
            Map.of(
                "applicationNumber", saved.getApplicationNumber(),
                "customerId", saved.getCustomerId(),
                "branchId", saved.getBranchId(),
                "productId", saved.getProductId(),
                "requestedAmount", saved.getRequestedAmount()
            ),
            null
        ));

        stageEngine.start(new StageRef(LoanType.BUSINESS, saved.getId()));
        return queryService.get(saved.getId());
    }

    @Transactional
    public BusinessApplicationDetail update(Long id, BusinessApplicationUpdateRequest req) {
        validateBean(req);
        CurrentUser user = CurrentUsers.require();
        LocalDate today = AppTime.today(clock);
        LocalDateTime now = AppTime.now(clock);

        // 1. Validate request shape
        List<FieldValidationError> errors = new ArrayList<>();
        List<NormalizedGuarantor> guarantors = BusinessApplicationValidator.validateGuarantors(
            req.guarantors(), lookupService, errors);
        boolean hasExistingLoan = Boolean.TRUE.equals(req.hasExistingLoan());
        boolean termsAccepted = Boolean.TRUE.equals(req.termsAccepted());
        BusinessApplicationValidator.validateExtraFields(
            termsAccepted,
            hasExistingLoan,
            req.existingLoanAmount(),
            req.monthlyIncome(),
            req.yearsInBusiness(),
            errors);

        ProductTerms terms = BusinessApplicationValidator.requireActiveBusinessProduct(
            productCatalog, req.productId(), today);
        RepaymentFrequency frequency = BusinessApplicationValidator.validateTerms(
            productCatalog, terms, req.requestedAmount(), req.tenureMonths(), req.repaymentFrequency());

        // 2. Lock order: customer, then guarantor_lock (ascending Aadhaar), then the application row.
        // guarantor_lock comes before the application row (review 2026-12-23): a concurrent create holding
        // guarantor_lock(G) locks this application's row in its guarantee count, so taking them the other way
        // round here would deadlock.
        Long customerId = applicationRepository.findCustomerIdById(id)
            .orElseThrow(() -> new NotFoundException("BusinessApplication", id));
        ApplicantSnapshot customer = customerReadService.lock(customerId)
            .orElseThrow(() -> new NotFoundException("Customer", customerId));
        lockGuarantorsInOrder(guarantors, now, user.userId());
        BusinessApplication app = applicationReadService.lock(id);

        ScopeFilter scope = DataScopes.filter(PipelinePermissions.PIPELINE_APPLY_ACT);
        scope.assertBranch(app.getBranchId());
        if (scope.isOwn() && !app.getCreatedBy().equals(scope.userId())) {
            throw new ForbiddenException("Access denied outside own application scope");
        }
        if (!Objects.equals(app.getVersion(), req.version())) {
            throw new ConflictException("Application was modified concurrently");
        }
        if (!"APPLY".equals(app.getCurrentStage())
                || app.getStageStatus() != StageStatus.SENT_BACK
                || app.getStatus() != ApplicationStatus.IN_PROGRESS) {
            throw new ConflictException("Application can only be edited when at APPLY / SENT_BACK");
        }
        // Rule 15 re-checks rule 4: the branch must still be active and take business loans.
        if (!branchReadService.activeBranchIds(List.of(RoleLoanType.BUSINESS, RoleLoanType.BOTH))
                .contains(app.getBranchId())) {
            throw new FieldValidationException(List.of(new FieldValidationError(
                "branchId", "INACTIVE_BRANCH", "Branch is inactive or does not support business loans")));
        }

        // Rule 15: preserve stored rate/basis/overriddenBy if rate, basis, and product are unchanged
        boolean rateOrProductChanged = !Objects.equals(app.getProductId(), terms.productId())
            || (req.interestRate() != null && req.interestRate().compareTo(app.getInterestRate()) != 0)
            || (req.rateBasis() != null && req.rateBasis() != app.getRateBasis());
        BigDecimal nextRate = app.getInterestRate();
        RateBasis nextBasis = app.getRateBasis();
        Long nextOverriddenBy = app.getRateOverriddenBy();
        if (rateOrProductChanged) {
            EffectiveRate effectiveRate = RateResolver.resolve(
                terms,
                req.interestRate(),
                req.rateBasis() == null ? null : LedgerEnums.of(req.rateBasis()),
                user);
            nextRate = effectiveRate.rate();
            nextBasis = RateBasis.valueOf(effectiveRate.basis().name());
            nextOverriddenBy =
                effectiveRate.source() == com.shreenidhi.microfin.ledger.schedule.api.RateSource.OVERRIDE
                    ? user.userId()
                    : null;
        }

        // 3. Re-check rules 1, 3, 11-14
        checkCustomerEligible(customer);
        checkMaxActiveLoans(customer.id(), terms.maxActiveLoansPerPerson(), app.getId());
        List<Long> guarantorCustomerIds = checkGuarantorsPostLock(customer, guarantors, app.getId());

        // 4. Update application & match/replace guarantors
        BigDecimal requestedAmount = Money.scale(req.requestedAmount());
        app.setProductId(terms.productId());
        app.setRequestedAmount(requestedAmount);
        app.setSanctionedAmount(requestedAmount);
        app.setInterestRate(nextRate);
        app.setRateBasis(nextBasis);
        app.setInterestMethod(terms.interestMethod());
        app.setRepaymentFrequency(frequency);
        app.setRateOverriddenBy(nextOverriddenBy);
        app.setTenureMonths(req.tenureMonths());
        app.setLoanPurpose(BusinessApplicationValidator.trimToNull(req.loanPurpose()));
        app.setHasExistingLoan(hasExistingLoan);
        app.setExistingLoanAmount(hasExistingLoan ? Money.scale(req.existingLoanAmount()) : null);
        app.setExistingLoanProvider(
            hasExistingLoan ? BusinessApplicationValidator.trimToNull(req.existingLoanProvider()) : null);
        app.setExistingLoanEndDate(hasExistingLoan ? req.existingLoanEndDate() : null);
        app.setShopAddress(BusinessApplicationValidator.trimToNull(req.shopAddress()));
        app.setYearsInBusiness(req.yearsInBusiness());
        app.setMonthlyIncome(req.monthlyIncome() == null ? null : Money.scale(req.monthlyIncome()));
        app.setTermsAccepted(true);

        applicationRepository.saveAndFlush(app);
        reconcileGuarantors(app.getId(), guarantors, guarantorCustomerIds, now, user.userId());

        auditLogService.record(new AuditEvent(
            "sn_business",
            "loan_application",
            app.getId(),
            AuditAction.UPDATE,
            null,
            Map.of(
                "productId", app.getProductId(),
                "requestedAmount", app.getRequestedAmount(),
                "tenureMonths", app.getTenureMonths()
            ),
            null
        ));

        stageEngine.complete(new StageRef(LoanType.BUSINESS, app.getId()), "APPLY", req.remarks());
        return queryService.get(app.getId());
    }

    private void lockGuarantorsInOrder(
        List<NormalizedGuarantor> guarantors,
        LocalDateTime now,
        Long userId
    ) {
        guarantors.stream()
            .map(NormalizedGuarantor::aadhaarNumber)
            .distinct()
            .sorted(Comparator.naturalOrder())
            .forEach(aadhaar -> guarantorLockRepository.lockAadhaar(aadhaar, now, userId));
    }

    private static void checkCustomerEligible(ApplicantSnapshot customer) {
        if (customer.status() != CustomerStatus.ACTIVE) {
            throw new RuleViolationException(
                "CUSTOMER_NOT_ACTIVE", "Customer status must be ACTIVE to apply");
        }
        if (customer.needsReview()) {
            throw new RuleViolationException(
                "CUSTOMER_NEEDS_REVIEW", "Customer profile needs review before applying");
        }
        if (customer.phone() == null || customer.aadhaarNumber() == null) {
            throw new RuleViolationException(
                "CUSTOMER_KYC_INCOMPLETE", "Customer phone and Aadhaar are required before applying");
        }
    }

    private void checkMaxActiveLoans(Long customerId, int maxAllowed, Long excludeAppId) {
        long activeLoans = loanAccountRepository.countByBorrowerIdAndStatusIn(
            customerId, CustomerReadService.ACTIVE_LOAN_STATUSES);
        long openApps = excludeAppId == null
            ? 0L
            : applicationRepository.countByCustomerIdAndStatusInAndIdNot(
                customerId, OPEN_APPLICATION_STATUSES, excludeAppId);
        if (activeLoans + openApps >= maxAllowed) {
            throw new RuleViolationException(
                "MAX_ACTIVE_LOANS_REACHED",
                "Customer already has the maximum allowed active loans (" + maxAllowed + ")");
        }
    }

    private List<Long> checkGuarantorsPostLock(
        ApplicantSnapshot customer,
        List<NormalizedGuarantor> guarantors,
        Long excludeAppId
    ) {
        List<Long> customerIds = new ArrayList<>(guarantors.size());
        for (NormalizedGuarantor g : guarantors) {
            if (g.aadhaarNumber().equals(customer.aadhaarNumber())) {
                throw new RuleViolationException(
                    "SELF_GUARANTOR", "Applicant cannot be a guarantor on their own application");
            }
            if (customerReadService.isBlacklistedAadhaar(g.aadhaarNumber())) {
                throw new RuleViolationException(
                    "GUARANTOR_BLACKLISTED", "A blacklisted customer cannot stand as guarantor");
            }
            long activeCount = guarantorRepository
                .findActiveGuaranteeIdsForUpdate(g.aadhaarNumber(), excludeAppId).size();
            if (activeCount >= ApplicationRules.MAX_ACTIVE_GUARANTEES) {
                throw new RuleViolationException(
                    "GUARANTOR_LIMIT_REACHED",
                    "Guarantor has reached the maximum of " + ApplicationRules.MAX_ACTIVE_GUARANTEES + " active guarantees");
            }
            customerIds.add(customerReadService.findIdByAadhaar(g.aadhaarNumber()).orElse(null));
        }
        return customerIds;
    }

    private void reconcileGuarantors(
        Long applicationId,
        List<NormalizedGuarantor> incoming,
        List<Long> guarantorCustomerIds,
        LocalDateTime now,
        Long userId
    ) {
        List<Guarantor> existing = guarantorRepository.findByApplicationIdAndActiveTrueOrderBySeqNoAsc(applicationId);
        Map<Integer, Guarantor> bySeq = existing.stream()
            .collect(java.util.stream.Collectors.toMap(Guarantor::getSeqNo, g -> g));

        // Deactivate any removed or replaced guarantors first to avoid unique-key collisions
        for (Guarantor old : existing) {
            NormalizedGuarantor match = old.getSeqNo() <= incoming.size()
                ? incoming.get(old.getSeqNo() - 1)
                : null;
            if (match == null || !old.getAadhaarNumber().equals(match.aadhaarNumber())) {
                old.setActive(false);
                old.setDeactivatedAt(now);
                old.setDeactivatedBy(userId);
                guarantorRepository.save(old);
                softRemoveGuarantorFiles(old.getId(), now, userId);
            }
        }
        guarantorRepository.flush();

        for (int i = 0; i < incoming.size(); i++) {
            NormalizedGuarantor g = incoming.get(i);
            Long linkedCustomerId = guarantorCustomerIds.get(i);
            Guarantor old = bySeq.get(g.seqNo());
            if (old != null && old.getAadhaarNumber().equals(g.aadhaarNumber())) {
                old.setCustomerId(linkedCustomerId);
                old.setName(g.name());
                old.setPhone(g.phone());
                old.setPanNumber(g.panNumber());
                old.setRelation(g.relation());
                old.setRelationOther(g.relationOther());
                old.setOccupation(g.occupation());
                old.setAddress(g.address());
                guarantorRepository.save(old);
            } else {
                insertGuarantor(applicationId, g, linkedCustomerId);
            }
        }
    }

    private void softRemoveGuarantorFiles(Long guarantorId, LocalDateTime now, Long userId) {
        List<ApplicationFile> files = applicationFileRepository.findByGuarantorIdAndActiveTrue(guarantorId);
        for (ApplicationFile file : files) {
            file.setActive(false);
            file.setRemovedAt(now);
            file.setRemovedBy(userId);
            file.setRemoveReason("Guarantor replaced on resubmit");
        }
        applicationFileRepository.saveAll(files);
    }

    private void insertGuarantor(Long applicationId, NormalizedGuarantor g, Long linkedCustomerId) {
        Guarantor entity = new Guarantor();
        entity.setApplicationId(applicationId);
        entity.setSeqNo(g.seqNo());
        entity.setCustomerId(linkedCustomerId);
        entity.setName(g.name());
        entity.setPhone(g.phone());
        entity.setAadhaarNumber(g.aadhaarNumber());
        entity.setPanNumber(g.panNumber());
        entity.setRelation(g.relation());
        entity.setRelationOther(g.relationOther());
        entity.setOccupation(g.occupation());
        entity.setAddress(g.address());
        entity.setActive(true);
        guarantorRepository.save(entity);
    }

    private <T> void validateBean(T req) {
        var violations = validator.validate(req);
        if (!violations.isEmpty()) {
            List<FieldValidationError> errors = violations.stream()
                .map(v -> new FieldValidationError(
                    v.getPropertyPath().toString(),
                    "INVALID",
                    v.getMessage()))
                .toList();
            throw new FieldValidationException(errors);
        }
    }
}
