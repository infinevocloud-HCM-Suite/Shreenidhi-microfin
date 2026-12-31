package com.shreenidhi.microfin.group.applications;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.security.AccessAuthentications;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.pipeline.ApplicationStatus;
import com.shreenidhi.microfin.core.pipeline.PipelinePermissions;
import com.shreenidhi.microfin.core.pipeline.StageEngine;
import com.shreenidhi.microfin.core.pipeline.StageRef;
import com.shreenidhi.microfin.core.pipeline.StageStatus;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.core.products.api.InterestMethod;
import com.shreenidhi.microfin.core.products.api.RateBasis;
import com.shreenidhi.microfin.core.products.api.RepaymentFrequency;
import com.shreenidhi.microfin.core.settings.LookupService;
import com.shreenidhi.microfin.group.applications.api.GroupFeeAction;
import com.shreenidhi.microfin.group.applications.api.GroupFeeActionRequest;
import com.shreenidhi.microfin.group.applications.api.GroupFeeView;
import com.shreenidhi.microfin.group.applications.domain.GroupApplication;
import com.shreenidhi.microfin.group.applications.domain.GroupApplicationRepository;
import com.shreenidhi.microfin.group.applications.domain.GroupFeeStatus;
import com.shreenidhi.microfin.group.applications.domain.GroupProcessingFee;
import com.shreenidhi.microfin.group.applications.domain.GroupProcessingFeeRepository;
import com.shreenidhi.microfin.ledger.schedule.LoanPermissions;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;

/** Unit tests U1 for {@link GroupFeeService}. */
class GroupFeeServiceTest {

    private final GroupApplicationRepository applicationRepository = mock(GroupApplicationRepository.class);
    private final GroupApplicationQueryService queryService = mock(GroupApplicationQueryService.class);
    private final GroupProcessingFeeRepository feeRepository = mock(GroupProcessingFeeRepository.class);
    private final ProductCatalog productCatalog = mock(ProductCatalog.class);
    private final LookupService lookupService = mock(LookupService.class);
    private final StageEngine stageEngine = mock(StageEngine.class);
    private final AuditLogService auditLogService = mock(AuditLogService.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-04-10T06:00:00Z"), ZoneOffset.UTC);

    private final GroupFeeService service = new GroupFeeService(
        applicationRepository, queryService, feeRepository, productCatalog,
        lookupService, stageEngine, auditLogService, clock);

    @BeforeEach
    void setUp() {
        when(lookupService.exists("PAYMENT_MODE", "CASH")).thenReturn(true);
        when(feeRepository.saveAndFlush(any(GroupProcessingFee.class)))
            .thenAnswer(inv -> inv.getArgument(0));
        doAnswer(inv -> {
            CurrentUser user = inv.getArgument(0);
            String permission = inv.getArgument(1);
            if (!user.hasAction(permission)) {
                throw new ForbiddenException("Missing permission: " + permission);
            }
            return null;
        }).when(queryService).assertScope(any(), anyString(), any());
    }

    @AfterEach
    void clearAuth() {
        SecurityContextHolder.clearContext();
    }

    @Test // U1
    void calculatesFeeGstOtherFeeAndEnforcesOverridesMismatchAndWaiveRules() {
        GroupApplication app = feeApplication(11L, new BigDecimal("10003.00"));
        ProductTerms terms = groupTerms(new BigDecimal("1.5000"), new BigDecimal("18.0000"), 3);
        when(applicationRepository.findByIdForUpdate(11L)).thenReturn(Optional.of(app));
        when(feeRepository.findByApplicationId(11L)).thenReturn(Optional.empty());
        when(productCatalog.termsOf(5L)).thenReturn(terms);

        // Rounding HALF_UP: 10003 * 1.5% = 150.045 -> 150.05; GST = 150.05 * 18% = 27.009 -> 27.01; total = 177.06
        assertThat(GroupFeeService.computeFee(new BigDecimal("10003.00"), new BigDecimal("1.5000")))
            .isEqualByComparingTo("150.05");
        assertThat(GroupFeeService.computeGst(new BigDecimal("150.05"), new BigDecimal("18.0000")))
            .isEqualByComparingTo("27.01");

        // Override feePercent without loan.override_terms -> 403
        setAuth(Set.of(PipelinePermissions.PIPELINE_FEE_ACT));
        assertThatThrownBy(() -> service.act(11L, new GroupFeeActionRequest(
            2L, GroupFeeAction.PAY, new BigDecimal("1.0000"), null,
            new BigDecimal("118.00"), LocalDate.of(2026, 4, 10), "CASH", null, null)))
            .isInstanceOf(ForbiddenException.class);

        // Positive otherFeeAmount without loan.override_terms -> 403
        assertThatThrownBy(() -> service.act(11L, new GroupFeeActionRequest(
            2L, GroupFeeAction.PAY, null, new BigDecimal("50.00"),
            new BigDecimal("227.06"), LocalDate.of(2026, 4, 10), "CASH", null, null)))
            .isInstanceOf(ForbiddenException.class);

        // amountPaid mismatch -> 400 FEE_AMOUNT_MISMATCH
        assertThatThrownBy(() -> service.act(11L, new GroupFeeActionRequest(
            2L, GroupFeeAction.PAY, null, null,
            new BigDecimal("177.00"), LocalDate.of(2026, 4, 10), "CASH", null, null)))
            .isInstanceOf(RuleViolationException.class)
            .satisfies(ex -> assertThat(((RuleViolationException) ex).getCode()).isEqualTo("FEE_AMOUNT_MISMATCH"));

        // WAIVE without pipeline.fee.waive -> 403
        assertThatThrownBy(() -> service.act(11L, new GroupFeeActionRequest(
            2L, GroupFeeAction.WAIVE, null, null, null, null, null, null, "No waive perm")))
            .isInstanceOf(ForbiddenException.class);

        // WAIVE without remarks -> 400 REMARKS_REQUIRED
        setAuth(Set.of(PipelinePermissions.PIPELINE_FEE_ACT, PipelinePermissions.PIPELINE_FEE_WAIVE));
        assertThatThrownBy(() -> service.act(11L, new GroupFeeActionRequest(
            2L, GroupFeeAction.WAIVE, null, null, null, null, null, null, "ok")))
            .isInstanceOf(FieldValidationException.class);

        // Already settled fee -> 409 FEE_ALREADY_SETTLED
        GroupProcessingFee settled = new GroupProcessingFee();
        settled.setStatus(GroupFeeStatus.PAID);
        when(feeRepository.findByApplicationId(11L)).thenReturn(Optional.of(settled));
        assertThatThrownBy(() -> service.act(11L, new GroupFeeActionRequest(
            2L, GroupFeeAction.PAY, null, null,
            new BigDecimal("177.06"), LocalDate.of(2026, 4, 10), "CASH", null, null)))
            .isInstanceOf(ConflictException.class)
            .satisfies(ex -> assertThat(((ConflictException) ex).getCode()).isEqualTo("FEE_ALREADY_SETTLED"));
        when(feeRepository.findByApplicationId(11L)).thenReturn(Optional.empty());

        // PAY with loan.override_terms + otherFeeAmount succeeds and completes FEE stage
        setAuth(Set.of(PipelinePermissions.PIPELINE_FEE_ACT, LoanPermissions.LOAN_OVERRIDE_TERMS));
        GroupFeeView view = service.act(11L, new GroupFeeActionRequest(
            2L, GroupFeeAction.PAY, new BigDecimal("1.5000"), new BigDecimal("25.00"),
            new BigDecimal("202.06"), LocalDate.of(2026, 4, 10), "CASH", "RCP-1", "Collected"));
        assertThat(view.status()).isEqualTo(GroupFeeStatus.PAID);
        assertThat(view.totalDue()).isEqualByComparingTo("202.06");
        verify(stageEngine).complete(eq(new StageRef(LoanType.GROUP, 11L)), eq("FEE"), eq("Collected"));
    }

    private static GroupApplication feeApplication(Long id, BigDecimal amount) {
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
        app.setCurrentStage("FEE");
        app.setStageStatus(StageStatus.PENDING);
        app.setStatus(ApplicationStatus.IN_PROGRESS);
        app.setVersion(2L);
        app.setAppliedOn(LocalDate.of(2026, 4, 5));
        return app;
    }

    private static ProductTerms groupTerms(BigDecimal feePct, BigDecimal gstPct, int backdateDays) {
        return new ProductTerms(
            5L, LoanType.GROUP, "GL-STD", "Group Standard",
            new BigDecimal("2.0000"), RateBasis.MONTHLY, InterestMethod.FLAT,
            Set.of(RepaymentFrequency.WEEKLY, RepaymentFrequency.DAILY),
            new BigDecimal("5000.00"), new BigDecimal("50000.00"),
            feePct, gstPct,
            3, 30, 90, backdateDays, 1,
            false, false, false, true, BigDecimal.ZERO);
    }

    private static void setAuth(Set<String> actions) {
        Map<String, DataScope> scopes = new java.util.HashMap<>();
        actions.forEach(a -> scopes.put(a, DataScope.ALL));
        AccessClaims claims = new AccessClaims(99L, LoanType.GROUP, Set.of(1L), scopes);
        SecurityContextHolder.getContext().setAuthentication(
            AccessAuthentications.from(claims, "tester", "Tester"));
    }
}
