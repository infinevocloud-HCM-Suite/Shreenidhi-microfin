package com.shreenidhi.microfin.group.applications;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.security.AccessAuthentications;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.pipeline.ApplicationStatus;
import com.shreenidhi.microfin.core.pipeline.PipelinePermissions;
import com.shreenidhi.microfin.core.pipeline.StageEngine;
import com.shreenidhi.microfin.core.products.ProductCatalog;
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

    @Test
    void markingOkWithoutOpeningFileThrowsFileNotViewed() {
        GroupApplication app = new GroupApplication();
        app.setId(10L);
        app.setMemberId(1L);
        app.setBranchId(1L);
        app.setProductId(2L);
        app.setCurrentStage("DOCUMENTS");
        app.setStatus(ApplicationStatus.IN_PROGRESS);

        when(applicationRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(app));
        when(memberReadService.activeFilesOf(1L)).thenReturn(List.of(
            new MemberFileSnapshot(55L, MemberFileAppliesTo.MEMBER, "AADHAAR", "a.pdf",
                "application/pdf", 100L, LocalDateTime.now())));
        GroupLoanDocument doc = new GroupLoanDocument();
        doc.setApplicationId(10L);
        doc.setMemberFileId(55L);
        doc.setVerificationStatus(GroupDocStatus.PENDING);
        when(documentRepository.findByApplicationIdOrderByIdAsc(10L)).thenReturn(List.of(doc));
        when(auditLogService.viewedRowIds(any(), any(), any(), any())).thenReturn(Set.of());

        var req = new GroupDocumentVerifyRequest(
            GroupDocAction.APPROVE,
            List.of(new GroupDocumentCheckInput(55L, GroupDocStatus.OK, null)),
            null);

        assertThatThrownBy(() -> service.verify(10L, req))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("FILE_NOT_VIEWED");
    }
}
