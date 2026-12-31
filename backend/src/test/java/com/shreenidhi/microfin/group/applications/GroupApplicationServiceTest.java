package com.shreenidhi.microfin.group.applications;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.error.ForbiddenException;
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
import com.shreenidhi.microfin.core.pipeline.StageRef;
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
import com.shreenidhi.microfin.group.applications.domain.GroupLoanDocument;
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

/** Unit tests U1–U2 for {@link GroupApplicationService}. */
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

        setAuth(DataScope.ALL, Set.of(1L));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test // U1 scope before any lookup
    void create_outsideScopeRefuses403BeforeAnyMemberLookup() {
        setAuth(DataScope.BRANCH, Set.of(2L));
        when(centreReadService.activeCentreIdForMember(1L)).thenReturn(Optional.of(5L));
        when(centreReadService.summary(5L)).thenReturn(Optional.of(
            new CentreSummary(5L, "G01/26-27/C00001", "C1", 1L, MeetingDay.MON, CentreStatus.ACTIVE)));

        var req = new GroupApplicationCreateRequest(
            1L, 2L, new BigDecimal("25000"), 12, RepaymentFrequency.WEEKLY, null, "Dairy");
        assertThatThrownBy(() -> service.create(req))
            .isInstanceOf(ForbiddenException.class);
        verifyNoInteractions(memberReadService, productCatalog);
    }

    @Test // U1 member and centre refusals
    void create_memberAndCentreRefusals() {
        var req = new GroupApplicationCreateRequest(
            1L, 2L, new BigDecimal("25000"), 12, RepaymentFrequency.WEEKLY, null, "Dairy");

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

        when(centreReadService.summary(5L)).thenReturn(Optional.of(
            new CentreSummary(5L, "G01/26-27/C00001", "C1", 1L, MeetingDay.MON, CentreStatus.ACTIVE)));
        when(centreReadService.meetsMinMembers(5L)).thenReturn(false);
        assertThatThrownBy(() -> service.create(req))
            .isInstanceOf(ConflictException.class)
            .extracting("code").isEqualTo("CENTRE_BELOW_MIN_MEMBERS");

        when(centreReadService.meetsMinMembers(5L)).thenReturn(true);
        when(applicationRepository.existsByMemberIdAndStatusIn(any(), any())).thenReturn(true);
        assertThatThrownBy(() -> service.create(req))
            .isInstanceOf(ConflictException.class)
            .extracting("code").isEqualTo("OPEN_APPLICATION_EXISTS");
    }

    @Test // U1 product, terms, active loans, and mandatory document refusals
    void create_productTermsAndDocumentRefusals() {
        setupEligibleMemberAndCentre();
        when(applicationRepository.existsByMemberIdAndStatusIn(any(), any())).thenReturn(false);

        when(productCatalog.termsOf(99L)).thenReturn(new ProductTerms(
            99L, LoanType.BUSINESS, "BL-STD", "Business",
            new BigDecimal("1.5000"), RateBasis.MONTHLY, InterestMethod.FLAT,
            Set.of(RepaymentFrequency.DAILY), BigDecimal.ONE, new BigDecimal("300000"),
            BigDecimal.ZERO, null, 0, 1, 90, 0, 1, false, false, true, true));
        assertThatThrownBy(() -> service.create(new GroupApplicationCreateRequest(
            1L, 99L, new BigDecimal("25000"), 12, RepaymentFrequency.WEEKLY, null, null)))
            .isInstanceOf(FieldValidationException.class);

        when(productCatalog.termsOf(2L)).thenReturn(groupTerms());
        assertThatThrownBy(() -> service.create(new GroupApplicationCreateRequest(
            1L, 2L, new BigDecimal("25000.50"), 12, RepaymentFrequency.WEEKLY, null, null)))
            .isInstanceOf(FieldValidationException.class);

        assertThatThrownBy(() -> service.create(new GroupApplicationCreateRequest(
            1L, 2L, new BigDecimal("500000"), 12, RepaymentFrequency.WEEKLY, null, null)))
            .isInstanceOf(FieldValidationException.class);

        when(productCatalog.tenuresFor(2L, new BigDecimal("25000.00"))).thenReturn(List.of(12));
        assertThatThrownBy(() -> service.create(new GroupApplicationCreateRequest(
            1L, 2L, new BigDecimal("25000"), 24, RepaymentFrequency.WEEKLY, null, null)))
            .isInstanceOf(FieldValidationException.class);

        assertThatThrownBy(() -> service.create(new GroupApplicationCreateRequest(
            1L, 2L, new BigDecimal("25000"), 12, RepaymentFrequency.FORTNIGHTLY, null, null)))
            .isInstanceOf(FieldValidationException.class);

        when(loanAccountRepository.countByBorrowerIdAndStatusIn(any(), any())).thenReturn(1L);
        assertThatThrownBy(() -> service.create(new GroupApplicationCreateRequest(
            1L, 2L, new BigDecimal("25000"), 12, RepaymentFrequency.WEEKLY, null, null)))
            .isInstanceOf(ConflictException.class)
            .extracting("code").isEqualTo("MAX_ACTIVE_LOANS_REACHED");

        when(loanAccountRepository.countByBorrowerIdAndStatusIn(any(), any())).thenReturn(0L);
        when(productCatalog.documentsFor(2L, "APPLY")).thenReturn(List.of(
            new DocumentRequirement("APPLY", "AADHAAR", DocumentAppliesTo.APPLICANT, true)));
        when(memberReadService.activeFilesOf(1L)).thenReturn(List.of());
        assertThatThrownBy(() -> service.create(new GroupApplicationCreateRequest(
            1L, 2L, new BigDecimal("25000"), 12, RepaymentFrequency.WEEKLY, null, null)))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("MISSING_MANDATORY_DOCUMENT");
    }

    @Test // U1 happy path
    void create_happyPathStartsStageCopiesDocsAndWritesAudit() {
        setupEligibleMemberAndCentre();
        when(applicationRepository.existsByMemberIdAndStatusIn(any(), any())).thenReturn(false);
        when(productCatalog.termsOf(2L)).thenReturn(groupTerms());
        when(productCatalog.tenuresFor(2L, new BigDecimal("25000.00"))).thenReturn(List.of(12));
        when(loanAccountRepository.countByBorrowerIdAndStatusIn(any(), any())).thenReturn(0L);
        when(productCatalog.documentsFor(2L, "APPLY")).thenReturn(List.of(
            new DocumentRequirement("APPLY", "AADHAAR", DocumentAppliesTo.APPLICANT, true)));
        when(memberReadService.activeFilesOf(1L)).thenReturn(List.of(
            new MemberFileSnapshot(99L, MemberFileAppliesTo.MEMBER, "AADHAAR", "a.pdf",
                "application/pdf", 1024L, true, LocalDateTime.now()),
            new MemberFileSnapshot(100L, MemberFileAppliesTo.NOMINEE, "AADHAAR", "n.pdf",
                "application/pdf", 1024L, true, LocalDateTime.now())));
        when(numberGenerator.next(NumberKind.APPLICATION, LoanType.GROUP, 1L, LocalDate.of(2026, 4, 10)))
            .thenReturn("G01/26-27/00001");
        when(applicationRepository.saveAndFlush(any(GroupApplication.class))).thenAnswer(inv -> {
            GroupApplication app = inv.getArgument(0);
            app.setId(42L);
            return app;
        });

        service.create(new GroupApplicationCreateRequest(
            1L, 2L, new BigDecimal("25000"), 12, RepaymentFrequency.WEEKLY, null, "Dairy"));

        ArgumentCaptor<GroupApplication> appCaptor = ArgumentCaptor.forClass(GroupApplication.class);
        verify(applicationRepository).saveAndFlush(appCaptor.capture());
        GroupApplication saved = appCaptor.getValue();
        assertThat(saved.getApplicationNumber()).isEqualTo("G01/26-27/00001");
        assertThat(saved.getCentreId()).isEqualTo(5L);
        assertThat(saved.getBranchId()).isEqualTo(1L);
        assertThat(saved.getRequestedAmount()).isEqualByComparingTo("25000.00");
        assertThat(saved.getSanctionedAmount()).isEqualByComparingTo("25000.00");
        assertThat(saved.getInterestRate()).isEqualByComparingTo("1.5000");
        assertThat(saved.getAppliedOn()).isEqualTo(LocalDate.of(2026, 4, 10));

        verify(documentRepository, times(2)).save(any(GroupLoanDocument.class));
        ArgumentCaptor<AuditEvent> auditCaptor = ArgumentCaptor.forClass(AuditEvent.class);
        verify(auditLogService).record(auditCaptor.capture());
        assertThat(auditCaptor.getValue().action()).isEqualTo(AuditAction.INSERT);
        verify(stageEngine).start(new StageRef(LoanType.GROUP, 42L));
    }

    @Test // U2 update refusals and happy path
    void update_enforcesStageAndVersionAndResubmits() {
        GroupApplication app = new GroupApplication();
        app.setId(42L);
        app.setMemberId(1L);
        app.setCentreId(5L);
        app.setBranchId(1L);
        app.setVersion(3L);
        app.setStatus(ApplicationStatus.IN_PROGRESS);
        app.setCurrentStage("DOCUMENTS");
        app.setStageStatus(StageStatus.PENDING);
        when(applicationRepository.findByIdForUpdate(42L)).thenReturn(Optional.of(app));

        assertThatThrownBy(() -> service.update(42L, new GroupApplicationUpdateRequest(
            2L, new BigDecimal("25000"), 12, RepaymentFrequency.WEEKLY, null, "Dairy", 2L, null)))
            .isInstanceOf(ConflictException.class)
            .extracting("code").isEqualTo("STALE_VERSION");

        assertThatThrownBy(() -> service.update(42L, new GroupApplicationUpdateRequest(
            2L, new BigDecimal("25000"), 12, RepaymentFrequency.WEEKLY, null, "Dairy", 3L, null)))
            .isInstanceOf(ConflictException.class)
            .extracting("code").isEqualTo("STAGE_NOT_EDITABLE");

        app.setCurrentStage("APPLY");
        app.setStageStatus(StageStatus.PENDING);
        assertThatThrownBy(() -> service.update(42L, new GroupApplicationUpdateRequest(
            2L, new BigDecimal("25000"), 12, RepaymentFrequency.WEEKLY, null, "Dairy", 3L, null)))
            .isInstanceOf(ConflictException.class)
            .extracting("code").isEqualTo("STAGE_NOT_EDITABLE");

        app.setCurrentStage("APPLY");
        app.setStageStatus(StageStatus.SENT_BACK);
        app.setStatus(ApplicationStatus.REJECTED);
        assertThatThrownBy(() -> service.update(42L, new GroupApplicationUpdateRequest(
            2L, new BigDecimal("25000"), 12, RepaymentFrequency.WEEKLY, null, "Dairy", 3L, null)))
            .isInstanceOf(ConflictException.class)
            .extracting("code").isEqualTo("STAGE_NOT_EDITABLE");

        // Happy path
        app.setStatus(ApplicationStatus.IN_PROGRESS);
        setupEligibleMemberAndCentre();
        when(productCatalog.termsOf(2L)).thenReturn(groupTerms());
        when(productCatalog.tenuresFor(2L, new BigDecimal("30000.00"))).thenReturn(List.of(12));
        when(loanAccountRepository.countByBorrowerIdAndStatusIn(any(), any())).thenReturn(0L);
        when(productCatalog.documentsFor(2L, "APPLY")).thenReturn(List.of());

        GroupLoanDocument existingDoc = new GroupLoanDocument();
        existingDoc.setMemberFileId(99L);
        when(documentRepository.findByApplicationIdOrderByIdAsc(42L)).thenReturn(List.of(existingDoc));
        when(memberReadService.activeFilesOf(1L)).thenReturn(List.of(
            new MemberFileSnapshot(99L, MemberFileAppliesTo.MEMBER, "AADHAAR", "a.pdf",
                "application/pdf", 1024L, true, LocalDateTime.now()),
            new MemberFileSnapshot(101L, MemberFileAppliesTo.MEMBER, "PAN", "p.pdf",
                "application/pdf", 1024L, true, LocalDateTime.now())));

        service.update(42L, new GroupApplicationUpdateRequest(
            2L, new BigDecimal("30000"), 12, RepaymentFrequency.WEEKLY, null, "Tailoring", 3L, "Fixed amount"));

        verify(documentRepository, times(1)).save(any(GroupLoanDocument.class));
        verify(documentRepository, never()).delete(any());
        verify(stageEngine).complete(new StageRef(LoanType.GROUP, 42L), "APPLY", "Fixed amount");
    }

    private void setupEligibleMemberAndCentre() {
        when(memberReadService.canApply(1L)).thenReturn(true);
        when(memberReadService.hasNominee(1L)).thenReturn(true);
        when(centreReadService.activeCentreIdForMember(1L)).thenReturn(Optional.of(5L));
        when(centreReadService.summary(5L)).thenReturn(Optional.of(
            new CentreSummary(5L, "G01/26-27/C00001", "C1", 1L, MeetingDay.MON, CentreStatus.ACTIVE)));
        when(centreReadService.meetsMinMembers(5L)).thenReturn(true);
    }

    private static void setAuth(DataScope scope, Set<Long> branches) {
        var auth = AccessAuthentications.from(new AccessClaims(
            10L, LoanType.GROUP, branches,
            Map.of(PipelinePermissions.PIPELINE_APPLY_ACT, scope)),
            "staff", "Staff");
        SecurityContextHolder.getContext().setAuthentication(auth);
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
