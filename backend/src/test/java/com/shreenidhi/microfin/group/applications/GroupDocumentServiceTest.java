package com.shreenidhi.microfin.group.applications;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.security.AccessAuthentications;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.pipeline.ApplicationStatus;
import com.shreenidhi.microfin.core.pipeline.CommandOrigin;
import com.shreenidhi.microfin.core.pipeline.PipelinePermissions;
import com.shreenidhi.microfin.core.pipeline.StageEngine;
import com.shreenidhi.microfin.core.pipeline.StageRef;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.products.ProductCatalog.DocumentRequirement;
import com.shreenidhi.microfin.core.products.api.DocumentAppliesTo;
import com.shreenidhi.microfin.group.applications.api.GroupDocumentCheckInput;
import com.shreenidhi.microfin.group.applications.api.GroupDocumentVerifyRequest;
import com.shreenidhi.microfin.group.applications.domain.GroupApplication;
import com.shreenidhi.microfin.group.applications.domain.GroupApplicationRepository;
import com.shreenidhi.microfin.group.applications.domain.GroupDocAction;
import com.shreenidhi.microfin.group.applications.domain.GroupDocStatus;
import com.shreenidhi.microfin.group.applications.domain.GroupLoanDocument;
import com.shreenidhi.microfin.group.applications.domain.GroupLoanDocumentRepository;
import com.shreenidhi.microfin.group.members.MemberReadService;
import com.shreenidhi.microfin.group.members.MemberReadService.MemberFileSnapshot;
import com.shreenidhi.microfin.group.members.domain.MemberFileAppliesTo;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;

/** Unit tests U3 for {@link GroupDocumentService}. */
class GroupDocumentServiceTest {

    private final GroupApplicationRepository applicationRepository = mock(GroupApplicationRepository.class);
    private final GroupLoanDocumentRepository documentRepository = mock(GroupLoanDocumentRepository.class);
    private final GroupApplicationService applicationService = mock(GroupApplicationService.class);
    private final GroupApplicationQueryService queryService = mock(GroupApplicationQueryService.class);
    private final MemberReadService memberReadService = mock(MemberReadService.class);
    private final ProductCatalog productCatalog = mock(ProductCatalog.class);
    private final AuditLogService auditLogService = mock(AuditLogService.class);
    private final StageEngine stageEngine = mock(StageEngine.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-04-10T06:00:00Z"), ZoneOffset.UTC);

    private GroupDocumentService service;

    @BeforeEach
    void setUp() {
        service = new GroupDocumentService(
            applicationRepository, documentRepository, applicationService, queryService,
            memberReadService, productCatalog, auditLogService, stageEngine, clock);

        var auth = AccessAuthentications.from(new AccessClaims(
            20L, LoanType.GROUP, Set.of(1L),
            Map.of(PipelinePermissions.PIPELINE_DOCUMENTS_ACT, DataScope.ALL)),
            "verifier", "Verifier");
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test // U3 stage and file-open checks
    void stageAndFileViewChecks() {
        GroupApplication app = documentsStageApp();
        app.setCurrentStage("APPLY");
        when(applicationRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(app));
        assertThatThrownBy(() -> service.verify(10L, new GroupDocumentVerifyRequest(GroupDocAction.APPROVE, List.of(), null)))
            .isInstanceOf(ConflictException.class)
            .extracting("code").isEqualTo("STAGE_NOT_DOCUMENTS");

        app.setCurrentStage("DOCUMENTS");
        GroupLoanDocument doc = doc(55L, GroupDocStatus.PENDING);
        when(memberReadService.activeFilesOf(1L)).thenReturn(List.of(
            new MemberFileSnapshot(55L, MemberFileAppliesTo.MEMBER, "AADHAAR", "a.pdf",
                "application/pdf", 100L, true, LocalDateTime.now())));
        when(documentRepository.findByApplicationIdOrderByIdAsc(10L)).thenReturn(List.of(doc));
        when(auditLogService.viewedRowIds(any(), any(), any(), any())).thenReturn(Set.of());

        var req = new GroupDocumentVerifyRequest(
            GroupDocAction.APPROVE,
            List.of(new GroupDocumentCheckInput(55L, GroupDocStatus.OK, null)),
            null);

        assertThatThrownBy(() -> service.verify(10L, req))
            .isInstanceOf(ConflictException.class)
            .extracting("code").isEqualTo("FILE_NOT_VIEWED");
    }

    @Test // U3 incomplete, removed file ignored, and mandatory check
    void approveChecksActiveAndMandatoryDocs() {
        GroupApplication app = documentsStageApp();
        GroupLoanDocument activeDoc = doc(55L, GroupDocStatus.PENDING);
        GroupLoanDocument removedDoc = doc(56L, GroupDocStatus.PENDING);

        when(applicationRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(app));
        when(memberReadService.activeFilesOf(1L)).thenReturn(List.of(
            new MemberFileSnapshot(55L, MemberFileAppliesTo.MEMBER, "AADHAAR", "a.pdf",
                "application/pdf", 100L, true, LocalDateTime.now())));
        when(documentRepository.findByApplicationIdOrderByIdAsc(10L)).thenReturn(List.of(activeDoc, removedDoc));
        when(auditLogService.viewedRowIds(any(), any(), any(), any())).thenReturn(Set.of(55L));

        var pendingApprove = new GroupDocumentVerifyRequest(GroupDocAction.APPROVE, List.of(), null);
        assertThatThrownBy(() -> service.verify(10L, pendingApprove))
            .isInstanceOf(ConflictException.class)
            .extracting("code").isEqualTo("DOCUMENTS_INCOMPLETE");

        activeDoc.setVerificationStatus(GroupDocStatus.OK);
        when(productCatalog.documentsFor(2L, "APPLY")).thenReturn(List.of(
            new DocumentRequirement("APPLY", "AADHAAR", DocumentAppliesTo.NOMINEE, true)));

        assertThatThrownBy(() -> service.verify(10L, pendingApprove))
            .isInstanceOf(ConflictException.class)
            .extracting("code").isEqualTo("DOCUMENTS_INCOMPLETE");

        // Removed file row still PENDING is ignored on APPROVE when mandatory docs are OK
        when(productCatalog.documentsFor(2L, "APPLY")).thenReturn(List.of(
            new DocumentRequirement("APPLY", "AADHAAR", DocumentAppliesTo.APPLICANT, true)));
        service.verify(10L, pendingApprove);
        verify(stageEngine).complete(new StageRef(LoanType.GROUP, 10L), "DOCUMENTS", null);
    }

    @Test // U3 remarks validation and send-back
    void remarksAndSendBack() {
        GroupApplication app = documentsStageApp();
        GroupLoanDocument doc = doc(55L, GroupDocStatus.PENDING);

        when(applicationRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(app));
        when(memberReadService.activeFilesOf(1L)).thenReturn(List.of(
            new MemberFileSnapshot(55L, MemberFileAppliesTo.MEMBER, "AADHAAR", "a.pdf",
                "application/pdf", 100L, true, LocalDateTime.now())));
        when(documentRepository.findByApplicationIdOrderByIdAsc(10L)).thenReturn(List.of(doc));
        when(auditLogService.viewedRowIds(any(), any(), any(), any())).thenReturn(Set.of(55L));

        var perFileNoRemarks = new GroupDocumentVerifyRequest(
            GroupDocAction.SEND_BACK,
            List.of(new GroupDocumentCheckInput(55L, GroupDocStatus.REJECTED, "  ")),
            "Send back reason");
        assertThatThrownBy(() -> service.verify(10L, perFileNoRemarks))
            .isInstanceOf(FieldValidationException.class);

        var stageShortRemarks = new GroupDocumentVerifyRequest(
            GroupDocAction.REJECT,
            List.of(new GroupDocumentCheckInput(55L, GroupDocStatus.REJECTED, "Blurry scan")),
            "four");
        assertThatThrownBy(() -> service.verify(10L, stageShortRemarks))
            .isInstanceOf(FieldValidationException.class);

        service.verify(10L, new GroupDocumentVerifyRequest(
            GroupDocAction.SEND_BACK,
            List.of(new GroupDocumentCheckInput(55L, GroupDocStatus.REJECTED, "Blurry")),
            "Re-upload Aadhaar"));
        verify(stageEngine).sendBack(
            new StageRef(LoanType.GROUP, 10L), "DOCUMENTS", "APPLY", "Re-upload Aadhaar", CommandOrigin.STAGE_SERVICE);
    }

    private static GroupApplication documentsStageApp() {
        GroupApplication app = new GroupApplication();
        app.setId(10L);
        app.setMemberId(1L);
        app.setCentreId(5L);
        app.setBranchId(1L);
        app.setProductId(2L);
        app.setCurrentStage("DOCUMENTS");
        app.setStatus(ApplicationStatus.IN_PROGRESS);
        return app;
    }

    private static GroupLoanDocument doc(Long fileId, GroupDocStatus status) {
        GroupLoanDocument doc = new GroupLoanDocument();
        doc.setId(fileId);
        doc.setApplicationId(10L);
        doc.setMemberFileId(fileId);
        doc.setVerificationStatus(status);
        return doc;
    }
}
