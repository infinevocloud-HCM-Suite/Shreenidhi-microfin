package com.shreenidhi.microfin.group.applications;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.security.AccessAuthentications;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.files.FileLinks;
import com.shreenidhi.microfin.core.numbers.NumberGenerator;
import com.shreenidhi.microfin.core.numbers.domain.NumberKind;
import com.shreenidhi.microfin.core.pipeline.ApplicationStatus;
import com.shreenidhi.microfin.core.pipeline.PipelinePermissions;
import com.shreenidhi.microfin.core.pipeline.StageEngine;
import com.shreenidhi.microfin.core.pipeline.StageStatus;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.products.ProductCatalog.DocumentRequirement;
import com.shreenidhi.microfin.core.products.ProductCatalog.ProductTerms;
import com.shreenidhi.microfin.core.products.api.DocumentAppliesTo;
import com.shreenidhi.microfin.core.products.api.InterestMethod;
import com.shreenidhi.microfin.core.products.api.RateBasis;
import com.shreenidhi.microfin.core.products.api.RepaymentFrequency;
import com.shreenidhi.microfin.group.applications.api.GroupApplicationCreateRequest;
import com.shreenidhi.microfin.group.applications.api.GroupApplicationUpdateRequest;
import com.shreenidhi.microfin.group.applications.domain.GroupApplication;
import com.shreenidhi.microfin.group.applications.domain.GroupApplicationRepository;
import com.shreenidhi.microfin.group.applications.domain.GroupLoanDocumentRepository;
import com.shreenidhi.microfin.group.centres.CentreReadService;
import com.shreenidhi.microfin.group.centres.CentreReadService.CentreSummary;
import com.shreenidhi.microfin.group.centres.domain.CentreStatus;
import com.shreenidhi.microfin.group.centres.domain.MeetingDay;
import com.shreenidhi.microfin.group.members.MemberReadService;
import com.shreenidhi.microfin.group.members.MemberReadService.MemberFileSnapshot;
import com.shreenidhi.microfin.group.members.domain.MemberFileAppliesTo;
import com.shreenidhi.microfin.ledger.domain.group.GroupLoanAccountRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.core.context.SecurityContextHolder;

/** Unit tests U1 for {@link GroupApplicationService}. */
class GroupApplicationServiceTest {

    private final GroupApplicationRepository applicationRepository = mock(GroupApplicationRepository.class);
    private final GroupLoanDocumentRepository documentRepository = mock(GroupLoanDocumentRepository.class);
    private final GroupApplicationQueryService queryService = mock(GroupApplicationQueryService.class);
    private final MemberReadService memberReadService = mock(MemberReadService.class);
    private final CentreReadService centreReadService = mock(CentreReadService.class);
    private final GroupLoanAccountRepository loanAccountRepository = mock(GroupLoanAccountRepository.class);
    private final ProductCatalog productCatalog = mock(ProductCatalog.class);
    private final NumberGenerator numberGenerator = mock(NumberGenerator.class);
    private final StageEngine stageEngine = mock(StageEngine.class);
    private final AuditLogService auditLogService = mock(AuditLogService.class);
    private final FileLinks fileLinks = mock(FileLinks.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-04-10T06:00:00Z"), ZoneOffset.UTC);

    private GroupApplicationService service;

    @BeforeEach
    void setUp() {
        service = new GroupApplicationService(
            applicationRepository, documentRepository, queryService, memberReadService,
            centreReadService, loanAccountRepository, productCatalog, numberGenerator,
            stageEngine, auditLogService, fileLinks, clock);

        var auth = AccessAuthentications.from(new AccessClaims(
            10L, LoanType.GROUP, Set.of(1L),
            Map.of(PipelinePermissions.PIPELINE_APPLY_ACT, DataScope.ALL)),
            "staff", "Staff");
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void createRejectsInactiveMemberMissingNomineeMissingCentreAndInactiveCentre() {
        var req = new GroupApplicationCreateRequest(
            1L, 2L, new BigDecimal("25000.00"), 12, RepaymentFrequency.WEEKLY, null, "Dairy");

        when(memberReadService.canApply(1L)).thenReturn(false);
        assertThatThrownBy(() -> service.create(req))
            .isInstanceOf(ConflictException.class)
            .extracting("code").isEqualTo("MEMBER_NOT_ACTIVE");

        when(memberReadService.canApply(1L)).thenReturn(true);
        when(memberReadService.hasNominee(1L)).thenReturn(false);
        assertThatThrownBy(() -> service.create(req))
            .isInstanceOf(ConflictException.class)
            .extracting("code").isEqualTo("NOMINEE_REQUIRED");

        when(memberReadService.hasNominee(1L)).thenReturn(true);
        when(centreReadService.activeCentreIdForMember(1L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.create(req))
            .isInstanceOf(ConflictException.class)
            .extracting("code").isEqualTo("MEMBER_NOT_IN_CENTRE");

        when(centreReadService.activeCentreIdForMember(1L)).thenReturn(Optional.of(5L));
        when(centreReadService.summary(5L)).thenReturn(Optional.of(
            new CentreSummary(5L, "G01/26-27/C00001", "C1", 1L, MeetingDay.MON, CentreStatus.INACTIVE)));
        assertThatThrownBy(() -> service.create(req))
            .isInstanceOf(ConflictException.class)
            .extracting("code").isEqualTo("CENTRE_NOT_ACTIVE");
    }

    @Test
    void createRejectsCentreBelowMinOpenAppMaxLoansAndMissingDocs() {
        var req = new GroupApplicationCreateRequest(
            1L, 2L, new BigDecimal("25000.00"), 12, RepaymentFrequency.WEEKLY, null, "Dairy");
        when(memberReadService.canApply(1L)).thenReturn(true);
        when(memberReadService.hasNominee(1L)).thenReturn(true);
        when(centreReadService.activeCentreIdForMember(1L)).thenReturn(Optional.of(5L));
        when(centreReadService.summary(5L)).thenReturn(Optional.of(
            new CentreSummary(5L, "G01/26-27/C00001", "C1", 1L, MeetingDay.MON, CentreStatus.ACTIVE)));
        when(centreReadService.meetsMinMembers(5L)).thenReturn(false);

        assertThatThrownBy(() -> service.create(req))
            .isInstanceOf(ConflictException.class)
            .extracting("code").isEqualTo("CENTRE_BELOW_MIN_MEMBERS");

        when(centreReadService.meetsMinMembers(5L)).thenReturn(true);
        when(applicationRepository.existsByMemberIdAndStatusIn(1L,
            Set.of(ApplicationStatus.IN_PROGRESS, ApplicationStatus.APPROVED))).thenReturn(true);
        assertThatThrownBy(() -> service.create(req))
            .isInstanceOf(ConflictException.class)
            .extracting("code").isEqualTo("OPEN_APPLICATION_EXISTS");

        when(applicationRepository.existsByMemberIdAndStatusIn(1L,
            Set.of(ApplicationStatus.IN_PROGRESS, ApplicationStatus.APPROVED))).thenReturn(false);
        when(productCatalog.termsOf(2L)).thenReturn(groupTerms());
        when(productCatalog.tenuresFor(2L, new BigDecimal("25000.00"))).thenReturn(List.of(12));
        when(loanAccountRepository.countByBorrowerIdAndStatusIn(any(), any())).thenReturn(1L);
        assertThatThrownBy(() -> service.create(req))
            .isInstanceOf(ConflictException.class)
            .extracting("code").isEqualTo("MAX_ACTIVE_LOANS_REACHED");

        when(loanAccountRepository.countByBorrowerIdAndStatusIn(any(), any())).thenReturn(0L);
        when(productCatalog.documentsFor(2L, "APPLY")).thenReturn(List.of(
            new DocumentRequirement("APPLY", "AADHAAR", DocumentAppliesTo.APPLICANT, true)));
        when(memberReadService.activeFilesOf(1L)).thenReturn(List.of());

        assertThatThrownBy(() -> service.create(req))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("MISSING_MANDATORY_DOCUMENT");
    }

    @Test
    void updateAndSubmitEnforceStaleVersionAndStageNotEditable() {
        GroupApplication app = new GroupApplication();
        app.setId(42L);
        app.setBranchId(1L);
        app.setVersion(3L);
        app.setStatus(ApplicationStatus.IN_PROGRESS);
        app.setCurrentStage("DOCUMENTS");
        app.setStageStatus(StageStatus.PENDING);
        when(applicationRepository.findByIdForUpdate(42L)).thenReturn(Optional.of(app));

        var staleReq = new GroupApplicationUpdateRequest(
            2L, new BigDecimal("25000.00"), 12, RepaymentFrequency.WEEKLY, null, "Dairy", 2L);
        assertThatThrownBy(() -> service.update(42L, staleReq))
            .isInstanceOf(ConflictException.class)
            .extracting("code").isEqualTo("STALE_VERSION");

        var wrongStageReq = new GroupApplicationUpdateRequest(
            2L, new BigDecimal("25000.00"), 12, RepaymentFrequency.WEEKLY, null, "Dairy", 3L);
        assertThatThrownBy(() -> service.update(42L, wrongStageReq))
            .isInstanceOf(ConflictException.class)
            .extracting("code").isEqualTo("STAGE_NOT_EDITABLE");

        assertThatThrownBy(() -> service.submit(42L))
            .isInstanceOf(ConflictException.class)
            .extracting("code").isEqualTo("STAGE_NOT_EDITABLE");
    }

    @Test
    void createSavesDraftAndRecordsAuditInsert() {
        var req = new GroupApplicationCreateRequest(
            1L, 2L, new BigDecimal("25000.00"), 12, RepaymentFrequency.WEEKLY, null, "Dairy");
        when(memberReadService.canApply(1L)).thenReturn(true);
        when(memberReadService.hasNominee(1L)).thenReturn(true);
        when(centreReadService.activeCentreIdForMember(1L)).thenReturn(Optional.of(5L));
        when(centreReadService.summary(5L)).thenReturn(Optional.of(
            new CentreSummary(5L, "G01/26-27/C00001", "C1", 1L, MeetingDay.MON, CentreStatus.ACTIVE)));
        when(centreReadService.meetsMinMembers(5L)).thenReturn(true);
        when(applicationRepository.existsByMemberIdAndStatusIn(any(), any())).thenReturn(false);
        when(productCatalog.termsOf(2L)).thenReturn(groupTerms());
        when(productCatalog.tenuresFor(2L, new BigDecimal("25000.00"))).thenReturn(List.of(12));
        when(loanAccountRepository.countByBorrowerIdAndStatusIn(any(), any())).thenReturn(0L);
        when(productCatalog.documentsFor(2L, "APPLY")).thenReturn(List.of(
            new DocumentRequirement("APPLY", "AADHAAR", DocumentAppliesTo.APPLICANT, true)));
        when(memberReadService.activeFilesOf(1L)).thenReturn(List.of(
            new MemberFileSnapshot(99L, MemberFileAppliesTo.MEMBER, "AADHAAR", "a.pdf",
                "application/pdf", 1024L, LocalDateTime.now())));
        when(numberGenerator.next(NumberKind.APPLICATION, LoanType.GROUP, 1L, LocalDate.of(2026, 4, 10)))
            .thenReturn("G01/26-27/00001");
        when(applicationRepository.saveAndFlush(any(GroupApplication.class))).thenAnswer(inv -> {
            GroupApplication app = inv.getArgument(0);
            app.setId(42L);
            return app;
        });

        service.create(req);

        ArgumentCaptor<GroupApplication> appCaptor = ArgumentCaptor.forClass(GroupApplication.class);
        verify(applicationRepository).saveAndFlush(appCaptor.capture());
        GroupApplication saved = appCaptor.getValue();
        assertThat(saved.getApplicationNumber()).isEqualTo("G01/26-27/00001");
        assertThat(saved.getCentreId()).isEqualTo(5L);
        assertThat(saved.getBranchId()).isEqualTo(1L);
        assertThat(saved.getInterestRate()).isEqualByComparingTo("1.5000");
        assertThat(saved.getRateOverriddenBy()).isNull();
        assertThat(saved.getAppliedOn()).isEqualTo(LocalDate.of(2026, 4, 10));
        assertThat(saved.getCurrentStage()).isNull();
        assertThat(saved.getStageStatus()).isEqualTo(StageStatus.PENDING);

        ArgumentCaptor<AuditEvent> auditCaptor = ArgumentCaptor.forClass(AuditEvent.class);
        verify(auditLogService).record(auditCaptor.capture());
        assertThat(auditCaptor.getValue().action()).isEqualTo(AuditAction.INSERT);
        assertThat(auditCaptor.getValue().table()).isEqualTo("member_loan_application");
    }

    private static ProductTerms groupTerms() {
        return new ProductTerms(
            2L, LoanType.GROUP, "GL-STD", "Group loan",
            new BigDecimal("1.5000"), RateBasis.MONTHLY, InterestMethod.FLAT,
            Set.of(RepaymentFrequency.DAILY, RepaymentFrequency.WEEKLY, RepaymentFrequency.MONTHLY),
            new BigDecimal("1.00"), new BigDecimal("300000.00"),
            new BigDecimal("3.0000"), null, 0, 1, 90, 0, 1, false, false, true, true);
    }
}
