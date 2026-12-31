package com.shreenidhi.microfin.group.applications;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.security.AccessAuthentications;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.masters.domain.BranchRepository;
import com.shreenidhi.microfin.core.masters.domain.RegionRepository;
import com.shreenidhi.microfin.core.pipeline.ApplicationStatus;
import com.shreenidhi.microfin.core.pipeline.PipelinePermissions;
import com.shreenidhi.microfin.core.pipeline.StageEngine;
import com.shreenidhi.microfin.core.pipeline.StageStatus;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.core.products.api.InterestMethod;
import com.shreenidhi.microfin.core.products.api.RateBasis;
import com.shreenidhi.microfin.core.products.api.RepaymentFrequency;
import com.shreenidhi.microfin.core.settings.CalendarService;
import com.shreenidhi.microfin.core.settings.LookupService;
import com.shreenidhi.microfin.group.applications.api.GroupDisbursementRequest;
import com.shreenidhi.microfin.group.applications.domain.GroupApplication;
import com.shreenidhi.microfin.group.applications.domain.GroupApplicationRepository;
import com.shreenidhi.microfin.group.applications.domain.GroupDisbursementRepository;
import com.shreenidhi.microfin.group.applications.domain.GroupFeeStatus;
import com.shreenidhi.microfin.group.applications.domain.GroupProcessingFee;
import com.shreenidhi.microfin.group.applications.domain.GroupProcessingFeeRepository;
import com.shreenidhi.microfin.group.centres.CentreReadService;
import com.shreenidhi.microfin.group.centres.CentreReadService.CentreSummary;
import com.shreenidhi.microfin.group.centres.domain.CentreStatus;
import com.shreenidhi.microfin.group.centres.domain.MeetingDay;
import com.shreenidhi.microfin.group.members.MemberReadService;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccountRepository;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanInstallmentRepository;
import com.shreenidhi.microfin.ledger.posting.PostingService;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;

/** Unit tests U2 for {@link GroupDisbursementService}. */
class GroupDisbursementServiceTest {

    private final GroupApplicationRepository applicationRepository = mock(GroupApplicationRepository.class);
    private final GroupApplicationQueryService queryService = mock(GroupApplicationQueryService.class);
    private final GroupDisbursementRepository disbursementRepository = mock(GroupDisbursementRepository.class);
    private final GroupProcessingFeeRepository feeRepository = mock(GroupProcessingFeeRepository.class);
    private final GroupLoanAccountRepository loanAccountRepository = mock(GroupLoanAccountRepository.class);
    private final GroupLoanInstallmentRepository installmentRepository = mock(GroupLoanInstallmentRepository.class);
    private final MemberReadService memberReadService = mock(MemberReadService.class);
    private final CentreReadService centreReadService = mock(CentreReadService.class);
    private final StaffReadService staffReadService = mock(StaffReadService.class);
    private final ProductCatalog productCatalog = mock(ProductCatalog.class);
    private final LookupService lookupService = mock(LookupService.class);
    private final BranchRepository branchRepository = mock(BranchRepository.class);
    private final RegionRepository regionRepository = mock(RegionRepository.class);
    private final CalendarService calendarService = mock(CalendarService.class);
    private final PostingService postingService = mock(PostingService.class);
    private final StageEngine stageEngine = mock(StageEngine.class);
    private final AuditLogService auditLogService = mock(AuditLogService.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-04-10T06:00:00Z"), ZoneOffset.UTC);

    private final GroupDisbursementService service = new GroupDisbursementService(
        applicationRepository, queryService, disbursementRepository, feeRepository,
        loanAccountRepository, installmentRepository, memberReadService, centreReadService,
        staffReadService, productCatalog, lookupService, branchRepository, regionRepository,
        calendarService, postingService, stageEngine, auditLogService, clock);

    @AfterEach
    void clearAuth() {
        SecurityContextHolder.clearContext();
    }

    @Test // U2: meeting-day firstDueDate & mismatch rules
    void derivesFirstDueDateOnNextCentreMeetingDayAndRejectsMismatchedFrequency() {
        // 2026-04-10 is FRIDAY; centre WED -> next WED 2026-04-15
        LocalDate nextWed = GroupDisbursementService.resolveFirstDueDate(
            MeetingDay.WED, RepaymentFrequency.WEEKLY, LocalDate.of(2026, 4, 10), 12, null);
        assertThat(nextWed).isEqualTo(LocalDate.of(2026, 4, 15));

        // If disbursedOn is itself WEDNESDAY (2026-04-08), strict next Wednesday is +7 days (2026-04-15)
        LocalDate sameDayStrictNext = GroupDisbursementService.resolveFirstDueDate(
            MeetingDay.WED, RepaymentFrequency.MONTHLY, LocalDate.of(2026, 4, 8), 12, null);
        assertThat(sameDayStrictNext).isEqualTo(LocalDate.of(2026, 4, 15));

        // DAILY with DAILY centre returns null
        assertThat(GroupDisbursementService.resolveFirstDueDate(
            MeetingDay.DAILY, RepaymentFrequency.DAILY, LocalDate.of(2026, 4, 10), 12, null)).isNull();

        // DAILY on weekday centre -> 409 MEETING_DAY_FREQUENCY_MISMATCH
        assertThatThrownBy(() -> GroupDisbursementService.resolveFirstDueDate(
            MeetingDay.MON, RepaymentFrequency.DAILY, LocalDate.of(2026, 4, 10), 12, null))
            .isInstanceOf(ConflictException.class)
            .satisfies(ex -> assertThat(((ConflictException) ex).getCode())
                .isEqualTo("MEETING_DAY_FREQUENCY_MISMATCH"));

        // WEEKLY on DAILY centre -> 409 MEETING_DAY_FREQUENCY_MISMATCH
        assertThatThrownBy(() -> GroupDisbursementService.resolveFirstDueDate(
            MeetingDay.DAILY, RepaymentFrequency.FORTNIGHTLY, LocalDate.of(2026, 4, 10), 12, null))
            .isInstanceOf(ConflictException.class)
            .satisfies(ex -> assertThat(((ConflictException) ex).getCode())
                .isEqualTo("MEETING_DAY_FREQUENCY_MISMATCH"));

        // Explicit firstDueDate <= disbursedOn -> 400 FIRST_DUE_INVALID
        assertThatThrownBy(() -> GroupDisbursementService.resolveFirstDueDate(
            MeetingDay.WED, RepaymentFrequency.WEEKLY, LocalDate.of(2026, 4, 10), 12, LocalDate.of(2026, 4, 10)))
            .isInstanceOf(FieldValidationException.class);

        // Explicit firstDueDate > disbursedOn.plusMonths(tenureMonths) -> 400 FIRST_DUE_INVALID
        assertThatThrownBy(() -> GroupDisbursementService.resolveFirstDueDate(
            MeetingDay.WED, RepaymentFrequency.WEEKLY, LocalDate.of(2026, 4, 10), 12, LocalDate.of(2027, 4, 11)))
            .isInstanceOf(FieldValidationException.class);

        // Valid custom firstDueDate within (disbursedOn, endDate]
        assertThat(GroupDisbursementService.resolveFirstDueDate(
            MeetingDay.WED, RepaymentFrequency.WEEKLY, LocalDate.of(2026, 4, 10), 12, LocalDate.of(2026, 4, 17)))
            .isEqualTo(LocalDate.of(2026, 4, 17));
    }

    @Test // U2: lower amount requires loan.override_terms; higher throws 400
    void enforcesDisbursedAmountAndOverrideTermsPermission() {
        GroupApplication app = disbApplication(21L, new BigDecimal("20000.00"));
        when(applicationRepository.findByIdForUpdate(21L)).thenReturn(Optional.of(app));
        when(disbursementRepository.existsByApplicationId(21L)).thenReturn(false);
        when(loanAccountRepository.findByApplicationId(21L)).thenReturn(Optional.empty());
        when(memberReadService.canApply(101L)).thenReturn(true);
        when(memberReadService.hasNominee(101L)).thenReturn(true);
        when(centreReadService.summary(201L)).thenReturn(Optional.of(
            new CentreSummary(201L, "G01/26-27/00001", "Shakti", 1L, MeetingDay.WED, CentreStatus.ACTIVE)));
        when(centreReadService.meetsMinMembers(201L)).thenReturn(true);
        when(centreReadService.currentAgentId(201L)).thenReturn(Optional.of(77L));

        GroupProcessingFee fee = new GroupProcessingFee();
        fee.setStatus(GroupFeeStatus.WAIVED);
        when(feeRepository.findByApplicationId(21L)).thenReturn(Optional.of(fee));
        when(productCatalog.termsOf(5L)).thenReturn(new ProductTerms(
            5L, LoanType.GROUP, "GL-STD", "Group Standard",
            new BigDecimal("2.0000"), RateBasis.MONTHLY, InterestMethod.FLAT,
            Set.of(RepaymentFrequency.WEEKLY),
            new BigDecimal("5000.00"), new BigDecimal("50000.00"),
            new BigDecimal("1.0000"), BigDecimal.ZERO,
            3, 30, 90, 3, 1,
            false, false, false, true, BigDecimal.ZERO));

        AccessClaims claims = new AccessClaims(99L, LoanType.GROUP, Set.of(1L),
            Map.of(PipelinePermissions.PIPELINE_DISBURSEMENT_ACT, DataScope.ALL));
        SecurityContextHolder.getContext().setAuthentication(
            AccessAuthentications.from(claims, "disb", "Disb Officer"));

        // Lower amount without loan.override_terms -> 403
        assertThatThrownBy(() -> service.disburse(21L, new GroupDisbursementRequest(
            3L, new BigDecimal("18000.00"), LocalDate.of(2026, 4, 10), null, "CASH", null, null)))
            .isInstanceOf(ForbiddenException.class);

        // Higher amount -> 400 DISBURSED_AMOUNT_EXCEEDS_SANCTIONED
        assertThatThrownBy(() -> service.disburse(21L, new GroupDisbursementRequest(
            3L, new BigDecimal("21000.00"), LocalDate.of(2026, 4, 10), null, "CASH", null, null)))
            .isInstanceOf(RuleViolationException.class)
            .satisfies(ex -> assertThat(((RuleViolationException) ex).getCode())
                .isEqualTo("DISBURSED_AMOUNT_EXCEEDS_SANCTIONED"));
    }

    private static GroupApplication disbApplication(Long id, BigDecimal amount) {
        GroupApplication app = new GroupApplication();
        app.setId(id);
        app.setMemberId(101L);
        app.setCentreId(201L);
        app.setBranchId(1L);
        app.setProductId(5L);
        app.setRequestedAmount(amount);
        app.setSanctionedAmount(amount);
        app.setInterestRate(new BigDecimal("2.0000"));
        app.setRateBasis(RateBasis.MONTHLY);
        app.setInterestMethod(InterestMethod.FLAT);
        app.setRepaymentFrequency(RepaymentFrequency.WEEKLY);
        app.setTenureMonths(12);
        app.setCurrentStage("DISBURSEMENT");
        app.setStageStatus(StageStatus.PENDING);
        app.setStatus(ApplicationStatus.IN_PROGRESS);
        app.setVersion(3L);
        app.setAppliedOn(LocalDate.of(2026, 4, 5));
        return app;
    }
}
