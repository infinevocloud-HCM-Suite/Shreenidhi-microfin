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
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.masters.domain.Branch;
import com.shreenidhi.microfin.core.masters.domain.BranchRepository;
import com.shreenidhi.microfin.core.masters.domain.Region;
import com.shreenidhi.microfin.core.masters.domain.RegionRepository;
import com.shreenidhi.microfin.core.pipeline.ApplicationStatus;
import com.shreenidhi.microfin.core.pipeline.PipelinePermissions;
import com.shreenidhi.microfin.core.pipeline.StageEngine;
import com.shreenidhi.microfin.core.pipeline.StageRef;
import com.shreenidhi.microfin.core.pipeline.StageStatus;
import com.shreenidhi.microfin.core.pipeline.api.StageView;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.core.products.api.RepaymentFrequency;
import com.shreenidhi.microfin.core.settings.CalendarService;
import com.shreenidhi.microfin.core.settings.LookupService;
import com.shreenidhi.microfin.group.applications.api.GroupDisbursementRequest;
import com.shreenidhi.microfin.group.applications.api.GroupDisbursementResponse;
import com.shreenidhi.microfin.group.applications.api.GroupDisbursementView;
import com.shreenidhi.microfin.group.applications.domain.GroupApplication;
import com.shreenidhi.microfin.group.applications.domain.GroupApplicationRepository;
import com.shreenidhi.microfin.group.applications.domain.GroupDisbursement;
import com.shreenidhi.microfin.group.applications.domain.GroupDisbursementRepository;
import com.shreenidhi.microfin.group.applications.domain.GroupFeeStatus;
import com.shreenidhi.microfin.group.applications.domain.GroupProcessingFee;
import com.shreenidhi.microfin.group.applications.domain.GroupProcessingFeeRepository;
import com.shreenidhi.microfin.group.centres.CentreReadService;
import com.shreenidhi.microfin.group.centres.CentreReadService.CentreSummary;
import com.shreenidhi.microfin.group.centres.domain.CentreStatus;
import com.shreenidhi.microfin.group.centres.domain.MeetingDay;
import com.shreenidhi.microfin.group.members.MemberReadService;
import com.shreenidhi.microfin.ledger.domain.PaymentMode;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccount;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanInstallment;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.posting.DisbursementCommand;
import com.shreenidhi.microfin.ledger.posting.DisbursementPosted;
import com.shreenidhi.microfin.ledger.posting.PostingService;
import com.shreenidhi.microfin.ledger.schedule.CalendarServiceCollectionCalendar;
import com.shreenidhi.microfin.ledger.schedule.LedgerEnums;
import com.shreenidhi.microfin.ledger.schedule.LoanPermissions;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Atomic group loan disbursement: re-checks member, centre, and fee settlement; derives {@code firstDueDate} from
 * centre meeting day; creates loan, schedule, and ledger entries; and completes {@code DISBURSEMENT} (spec T-44 rules 5–9).
 */
@Service
@RequiredArgsConstructor
public class GroupDisbursementService {

    private static final String STAGE_DISBURSEMENT = "DISBURSEMENT";

    private final GroupApplicationRepository applicationRepository;
    private final GroupApplicationQueryService queryService;
    private final GroupDisbursementRepository disbursementRepository;
    private final GroupProcessingFeeRepository feeRepository;
    private final GroupLoanAccountRepository loanAccountRepository;
    private final GroupLoanInstallmentRepository installmentRepository;
    private final MemberReadService memberReadService;
    private final CentreReadService centreReadService;
    private final StaffReadService staffReadService;
    private final ProductCatalog productCatalog;
    private final LookupService lookupService;
    private final BranchRepository branchRepository;
    private final RegionRepository regionRepository;
    private final CalendarService calendarService;
    private final PostingService postingService;
    private final StageEngine stageEngine;
    private final AuditLogService auditLogService;
    private final Clock clock;

    @Transactional(readOnly = true)
    public GroupDisbursementView get(Long applicationId) {
        GroupApplication app = queryService.loadInViewScope(applicationId);
        ProductTerms terms = productCatalog.termsOf(app.getProductId());
        BigDecimal sanctioned = effectiveAmount(app);
        CentreSummary centre = centreReadService.summary(app.getCentreId())
            .orElseThrow(() -> new NotFoundException("Centre", app.getCentreId()));
        Long centreAgentId = centreReadService.currentAgentId(app.getCentreId()).orElse(null);
        String centreAgentName = centreAgentId == null
            ? null
            : staffReadService.displayNames(Set.of(centreAgentId)).get(centreAgentId);

        GroupDisbursement existing = disbursementRepository.findByApplicationId(applicationId).orElse(null);
        if (existing != null) {
            GroupLoanAccount loan = existing.getLoanId() == null
                ? null
                : loanAccountRepository.findById(existing.getLoanId()).orElse(null);
            LocalDate firstDueDate = loan == null
                ? null
                : installmentRepository.findByLoanIdOrderBySeqNo(loan.getId()).stream()
                    .findFirst()
                    .map(GroupLoanInstallment::getDueDate)
                    .orElse(null);
            return new GroupDisbursementView(
                app.getId(),
                app.getVersion(),
                sanctioned,
                terms.backdateLimitDays(),
                centre.id(),
                centre.name(),
                centre.meetingDay(),
                centreAgentId,
                centreAgentName,
                app.getRepaymentFrequency(),
                firstDueDate,
                true,
                existing.getLoanId(),
                loan == null ? null : loan.getLoanNumber(),
                existing.getDisbursedAmount(),
                existing.getDisbursedOn(),
                firstDueDate,
                existing.getMode(),
                existing.getReference(),
                existing.getRemarks(),
                existing.getDisbursedBy()
            );
        }

        LocalDate today = AppTime.today(clock);
        LocalDate defaultFirstDueDate = computeDefaultFirstDueDate(
            centre.meetingDay(), app.getRepaymentFrequency(), today);

        return new GroupDisbursementView(
            app.getId(),
            app.getVersion(),
            sanctioned,
            terms.backdateLimitDays(),
            centre.id(),
            centre.name(),
            centre.meetingDay(),
            centreAgentId,
            centreAgentName,
            app.getRepaymentFrequency(),
            defaultFirstDueDate,
            false,
            null,
            null,
            sanctioned,
            today,
            defaultFirstDueDate,
            null,
            null,
            null,
            null
        );
    }

    @Transactional
    public GroupDisbursementResponse disburse(Long applicationId, GroupDisbursementRequest req) {
        CurrentUser user = CurrentUsers.require();
        GroupApplication app = applicationRepository.findByIdForUpdate(applicationId)
            .orElseThrow(() -> new NotFoundException("GroupApplication", applicationId));
        queryService.assertScope(user, PipelinePermissions.PIPELINE_DISBURSEMENT_ACT, app);

        if (req == null || req.version() == null || req.disbursedAmount() == null
            || req.disbursedAmount().compareTo(BigDecimal.ZERO) <= 0
            || req.disbursedOn() == null || req.mode() == null || req.mode().isBlank()) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("request", "VALIDATION_FAILED", "Missing required disbursement fields")));
        }

        if ((app.getStatus() != ApplicationStatus.APPROVED && app.getStatus() != ApplicationStatus.IN_PROGRESS)
            || !STAGE_DISBURSEMENT.equals(app.getCurrentStage())
            || (app.getStageStatus() != StageStatus.PENDING && app.getStageStatus() != StageStatus.SENT_BACK)) {
            throw new ConflictException(
                "INVALID_STAGE",
                "Disbursement can only be performed at stage DISBURSEMENT");
        }
        if (!req.version().equals(app.getVersion())) {
            throw new ConflictException("STALE_VERSION", "Application has been modified; refresh and retry");
        }
        if (disbursementRepository.existsByApplicationId(applicationId)
            || loanAccountRepository.findByApplicationId(applicationId).isPresent()) {
            throw new ConflictException("ALREADY_DISBURSED", "Application has already been disbursed");
        }

        if (!memberReadService.canApply(app.getMemberId()) || !memberReadService.hasNominee(app.getMemberId())) {
            throw new ConflictException("MEMBER_NOT_ACTIVE", "Member must be ACTIVE with a nominee");
        }
        CentreSummary centre = centreReadService.summary(app.getCentreId())
            .orElseThrow(() -> new ConflictException("CENTRE_NOT_ACTIVE", "Centre not found"));
        if (centre.status() != CentreStatus.ACTIVE) {
            throw new ConflictException("CENTRE_NOT_ACTIVE", "Member's centre must be ACTIVE");
        }
        if (!centreReadService.meetsMinMembers(app.getCentreId())) {
            throw new ConflictException("CENTRE_BELOW_MIN_MEMBERS",
                "Centre does not meet its minimum member requirement");
        }
        Long centreAgentUserId = centreReadService.currentAgentId(app.getCentreId())
            .orElseThrow(() -> new ConflictException(
                "CENTRE_NO_ACTIVE_AGENT", "Centre has no active collection agent assigned"));

        GroupProcessingFee fee = feeRepository.findByApplicationId(applicationId)
            .filter(f -> f.getStatus() == GroupFeeStatus.PAID || f.getStatus() == GroupFeeStatus.WAIVED)
            .orElseThrow(() -> new RuleViolationException(
                "PROCESSING_FEE_NOT_SETTLED", "Processing fee must be paid or waived before disbursement"));

        ProductTerms terms = productCatalog.termsOf(app.getProductId());
        BigDecimal sanctioned = effectiveAmount(app);
        BigDecimal disbursedAmount = Money.scale(req.disbursedAmount());
        if (disbursedAmount.compareTo(sanctioned) > 0) {
            throw new RuleViolationException(
                "DISBURSED_AMOUNT_EXCEEDS_SANCTIONED",
                "Disbursed amount cannot exceed sanctioned amount " + sanctioned);
        }
        if (disbursedAmount.compareTo(sanctioned) < 0 && !user.hasAction(LoanPermissions.LOAN_OVERRIDE_TERMS)) {
            throw new ForbiddenException("Missing permission " + LoanPermissions.LOAN_OVERRIDE_TERMS);
        }

        LocalDate today = AppTime.today(clock);
        if (req.disbursedOn().isAfter(today)) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("disbursedOn", "INVALID_DATE", "disbursedOn cannot be in the future")));
        }
        if (terms.backdateLimitDays() >= 0 && req.disbursedOn().isBefore(today.minusDays(terms.backdateLimitDays()))) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("disbursedOn", "BACKDATE_EXCEEDED", "disbursedOn exceeds backdate limit")));
        }

        String modeCode = req.mode().trim().toUpperCase(Locale.ROOT);
        if (!lookupService.exists("PAYMENT_MODE", modeCode)) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("mode", "INVALID_PAYMENT_MODE", "Invalid payment mode")));
        }
        PaymentMode paymentMode = parsePaymentMode(modeCode);

        LocalDate firstDueDate = resolveFirstDueDate(
            centre.meetingDay(),
            app.getRepaymentFrequency(),
            req.disbursedOn(),
            app.getTenureMonths(),
            req.firstDueDate());

        Branch branch = branchRepository.findById(app.getBranchId())
            .orElseThrow(() -> new NotFoundException("Branch", app.getBranchId()));
        Region region = regionRepository.findById(branch.getRegionId())
            .orElseThrow(() -> new NotFoundException("Region", branch.getRegionId()));

        DisbursementCommand.FeePosting feePosting = buildFeePosting(
            fee, req.disbursedOn(), today, terms.backdateLimitDays(), user.userId());

        DisbursementPosted posted = postingService.postDisbursement(new DisbursementCommand(
            LoanType.GROUP,
            applicationId,
            app.getMemberId(),
            app.getBranchId(),
            app.getProductId(),
            disbursedAmount,
            app.getInterestRate(),
            LedgerEnums.of(app.getRateBasis()),
            LedgerEnums.of(app.getInterestMethod()),
            app.getTenureMonths(),
            LedgerEnums.of(app.getRepaymentFrequency()),
            req.disbursedOn(),
            firstDueDate,
            paymentMode,
            terms.skipSundays(),
            terms.skipHolidays(),
            new CalendarServiceCollectionCalendar(calendarService, region.getStateId()),
            feePosting
        ));

        if (posted.feeChargeId() != null || posted.feeReceiptId() != null) {
            fee.setChargeId(posted.feeChargeId());
            fee.setReceiptId(posted.feeReceiptId());
            feeRepository.saveAndFlush(fee);
        }

        GroupDisbursement disbursement = new GroupDisbursement();
        disbursement.setApplicationId(applicationId);
        disbursement.setLoanId(posted.loanId());
        disbursement.setDisbursedAmount(disbursedAmount);
        disbursement.setDisbursedOn(req.disbursedOn());
        disbursement.setMode(modeCode);
        disbursement.setReference(req.reference() == null ? null : req.reference().trim());
        disbursement.setRemarks(req.remarks() == null ? null : req.remarks().trim());
        disbursement.setDisbursedBy(user.userId());
        GroupDisbursement saved = disbursementRepository.saveAndFlush(disbursement);

        StageView stageView = stageEngine.complete(
            new StageRef(LoanType.GROUP, applicationId),
            STAGE_DISBURSEMENT,
            req.remarks()
        );

        auditLogService.record(new AuditEvent(
            "sn_group",
            "disbursement",
            saved.getId(),
            AuditAction.INSERT,
            null,
            Map.of(
                "applicationId", applicationId,
                "loanId", posted.loanId(),
                "loanNumber", posted.loanNumber(),
                "disbursedAmount", disbursedAmount,
                "centreId", centre.id(),
                "centreAgentUserId", centreAgentUserId
            ),
            null
        ));

        LocalDate persistedFirstDue = firstDueDate != null
            ? firstDueDate
            : installmentRepository.findByLoanIdOrderBySeqNo(posted.loanId()).stream()
                .findFirst()
                .map(GroupLoanInstallment::getDueDate)
                .orElse(null);

        return new GroupDisbursementResponse(
            applicationId,
            posted.loanId(),
            posted.loanNumber(),
            disbursedAmount,
            req.disbursedOn(),
            persistedFirstDue,
            modeCode,
            centreAgentUserId,
            stageView.currentStage(),
            stageView.stageStatus().name(),
            stageView.status().name()
        );
    }

    static LocalDate computeDefaultFirstDueDate(
        MeetingDay meetingDay,
        RepaymentFrequency frequency,
        LocalDate disbursedOn
    ) {
        if (meetingDay == null || frequency == null || disbursedOn == null) {
            return null;
        }
        if (frequency == RepaymentFrequency.DAILY) {
            return meetingDay == MeetingDay.DAILY ? null : null;
        }
        if (meetingDay == MeetingDay.DAILY) {
            return null;
        }
        return disbursedOn.with(TemporalAdjusters.next(toDayOfWeek(meetingDay)));
    }

    static LocalDate resolveFirstDueDate(
        MeetingDay meetingDay,
        RepaymentFrequency frequency,
        LocalDate disbursedOn,
        int tenureMonths,
        LocalDate overrideFirstDueDate
    ) {
        if (frequency == RepaymentFrequency.DAILY) {
            if (meetingDay != MeetingDay.DAILY) {
                throw new ConflictException(
                    "MEETING_DAY_FREQUENCY_MISMATCH",
                    "DAILY repayment frequency requires a DAILY centre meeting schedule");
            }
            if (overrideFirstDueDate != null) {
                throw new FieldValidationException(List.of(new FieldValidationError(
                    "firstDueDate", "FIRST_DUE_INVALID", "firstDueDate is not applicable for DAILY frequency")));
            }
            return null;
        }

        if (meetingDay == MeetingDay.DAILY) {
            throw new ConflictException(
                "MEETING_DAY_FREQUENCY_MISMATCH",
                frequency + " repayment frequency requires a weekday centre meeting day (MON..SUN)");
        }

        LocalDate candidate = overrideFirstDueDate != null
            ? overrideFirstDueDate
            : disbursedOn.with(TemporalAdjusters.next(toDayOfWeek(meetingDay)));

        LocalDate endDate = disbursedOn.plusMonths(tenureMonths);
        if (!candidate.isAfter(disbursedOn) || candidate.isAfter(endDate)) {
            throw new FieldValidationException(List.of(new FieldValidationError(
                "firstDueDate", "FIRST_DUE_INVALID",
                "firstDueDate must be after disbursedOn and on or before " + endDate)));
        }
        return candidate;
    }

    private static DayOfWeek toDayOfWeek(MeetingDay meetingDay) {
        return switch (meetingDay) {
            case MON -> DayOfWeek.MONDAY;
            case TUE -> DayOfWeek.TUESDAY;
            case WED -> DayOfWeek.WEDNESDAY;
            case THU -> DayOfWeek.THURSDAY;
            case FRI -> DayOfWeek.FRIDAY;
            case SAT -> DayOfWeek.SATURDAY;
            case SUN -> DayOfWeek.SUNDAY;
            case DAILY -> throw new IllegalArgumentException("DAILY has no DayOfWeek");
        };
    }

    private static DisbursementCommand.FeePosting buildFeePosting(
        GroupProcessingFee fee,
        LocalDate disbursedOn,
        LocalDate today,
        int backdateLimitDays,
        Long recordedByUserId
    ) {
        if (fee.getStatus() != GroupFeeStatus.PAID) {
            return null;
        }
        BigDecimal totalFee = Money.scale(
            fee.getFeeAmount().add(fee.getGstAmount()).add(fee.getOtherFeeAmount()));
        if (totalFee.compareTo(BigDecimal.ZERO) <= 0) {
            return null;
        }
        LocalDate receiptDate = fee.getPaidOn();
        if (receiptDate == null
            || (backdateLimitDays >= 0 && receiptDate.isBefore(today.minusDays(backdateLimitDays)))) {
            receiptDate = disbursedOn;
        }
        return new DisbursementCommand.FeePosting(
            fee.getFeeAmount(),
            fee.getGstAmount(),
            fee.getOtherFeeAmount(),
            receiptDate,
            fee.getPaymentMode(),
            fee.getPaymentReference(),
            fee.getCollectedBy(),
            recordedByUserId
        );
    }

    private static PaymentMode parsePaymentMode(String modeCode) {
        try {
            return PaymentMode.valueOf(modeCode);
        } catch (IllegalArgumentException ex) {
            throw new FieldValidationException(List.of(
                new FieldValidationError("mode", "INVALID_PAYMENT_MODE", "Unsupported payment mode: " + modeCode)));
        }
    }

    private static BigDecimal effectiveAmount(GroupApplication app) {
        return app.getSanctionedAmount() != null ? app.getSanctionedAmount() : app.getRequestedAmount();
    }
}
