package com.shreenidhi.microfin.group.applications;

import static org.assertj.core.api.Assertions.assertThat;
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
import com.shreenidhi.microfin.core.pipeline.ApplicationStatus;
import com.shreenidhi.microfin.core.pipeline.CommandOrigin;
import com.shreenidhi.microfin.core.pipeline.PipelinePermissions;
import com.shreenidhi.microfin.core.pipeline.PipelineSettings;
import com.shreenidhi.microfin.core.pipeline.StageEngine;
import com.shreenidhi.microfin.core.pipeline.StageRef;
import com.shreenidhi.microfin.core.settings.AppSettings;
import com.shreenidhi.microfin.group.applications.api.GroupTeleAttemptInput;
import com.shreenidhi.microfin.group.applications.api.GroupTeleVerificationRequest;
import com.shreenidhi.microfin.group.applications.domain.GroupApplication;
import com.shreenidhi.microfin.group.applications.domain.GroupApplicationRepository;
import com.shreenidhi.microfin.group.applications.domain.GroupTeleAction;
import com.shreenidhi.microfin.group.applications.domain.GroupTelePerson;
import com.shreenidhi.microfin.group.applications.domain.GroupTeleResult;
import com.shreenidhi.microfin.group.applications.domain.GroupTeleVerification;
import com.shreenidhi.microfin.group.applications.domain.GroupTeleVerificationRepository;
import com.shreenidhi.microfin.group.members.MemberReadService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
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

/** Unit tests U4 for {@link GroupTeleVerificationService}. */
class GroupTeleVerificationServiceTest {

    private final GroupApplicationRepository applicationRepository = mock(GroupApplicationRepository.class);
    private final GroupTeleVerificationRepository teleRepository = mock(GroupTeleVerificationRepository.class);
    private final GroupApplicationService applicationService = mock(GroupApplicationService.class);
    private final GroupApplicationQueryService queryService = mock(GroupApplicationQueryService.class);
    private final MemberReadService memberReadService = mock(MemberReadService.class);
    private final AppSettings appSettings = mock(AppSettings.class);
    private final StageEngine stageEngine = mock(StageEngine.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-04-10T06:00:00Z"), ZoneOffset.UTC);

    private GroupTeleVerificationService service;

    @BeforeEach
    void setUp() {
        service = new GroupTeleVerificationService(
            applicationRepository, teleRepository, applicationService, queryService,
            memberReadService, appSettings, stageEngine, clock);

        var auth = AccessAuthentications.from(new AccessClaims(
            30L, LoanType.GROUP, Set.of(1L),
            Map.of(PipelinePermissions.PIPELINE_TELE_VERIFICATION_ACT, DataScope.ALL)),
            "tele", "TeleVerifier");
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test // U4 stage, max attempts, nextCallOn, and complete
    void enforcesStageMaxAttemptsNextCallDateAndComplete() {
        GroupApplication app = teleStageApp();
        app.setCurrentStage("DOCUMENTS");
        when(applicationRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(app));
        assertThatThrownBy(() -> service.act(10L, new GroupTeleVerificationRequest(
            GroupTeleAction.COMPLETE, null, null, null)))
            .isInstanceOf(ConflictException.class)
            .extracting("code").isEqualTo("STAGE_NOT_TELE");

        app.setCurrentStage("TELE_VERIFICATION");
        when(appSettings.getLong(PipelineSettings.KEY_TELE_MAX_ATTEMPTS)).thenReturn(3L);

        GroupTeleVerification a1 = failed(GroupTeleResult.NOT_VERIFIED);
        GroupTeleVerification a2 = failed(GroupTeleResult.REFUSED);
        GroupTeleVerification a3 = failed(GroupTeleResult.UNREACHABLE);
        when(teleRepository.findByApplicationIdOrderByAttemptNoAsc(10L)).thenReturn(List.of(a1, a2, a3));

        assertThatThrownBy(() -> service.act(10L, new GroupTeleVerificationRequest(
            GroupTeleAction.LOG_ATTEMPT,
            new GroupTeleAttemptInput(GroupTeleResult.CALL_BACK, null, "no answer"),
            null, null)))
            .isInstanceOf(FieldValidationException.class);

        assertThatThrownBy(() -> service.act(10L, new GroupTeleVerificationRequest(
            GroupTeleAction.LOG_ATTEMPT,
            new GroupTeleAttemptInput(GroupTeleResult.UNREACHABLE, LocalDate.of(2026, 4, 1), null),
            null, null)))
            .isInstanceOf(FieldValidationException.class);

        assertThatThrownBy(() -> service.act(10L, new GroupTeleVerificationRequest(
            GroupTeleAction.LOG_ATTEMPT,
            new GroupTeleAttemptInput(GroupTeleResult.NOT_VERIFIED, null, "4th fail"),
            null, null)))
            .isInstanceOf(ConflictException.class)
            .extracting("code").isEqualTo("MAX_TELE_ATTEMPTS_REACHED");

        assertThatThrownBy(() -> service.act(10L, new GroupTeleVerificationRequest(
            GroupTeleAction.COMPLETE, null, null, null)))
            .isInstanceOf(ConflictException.class)
            .extracting("code").isEqualTo("TELE_NOT_VERIFIED");
    }

    @Test // U4 logAttempt, missing phone, sendBack, reject
    void logAttemptPersistsServerFieldsAndSendBackReject() {
        GroupApplication app = teleStageApp();
        when(applicationRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(app));
        when(appSettings.getLong(PipelineSettings.KEY_TELE_MAX_ATTEMPTS)).thenReturn(3L);

        GroupTeleVerification prev = failed(GroupTeleResult.CALL_BACK);
        when(teleRepository.findByApplicationIdOrderByAttemptNoAsc(10L)).thenReturn(List.of(prev));
        when(memberReadService.phoneOf(1L)).thenReturn(Optional.empty());

        var logReq = new GroupTeleVerificationRequest(
            GroupTeleAction.LOG_ATTEMPT,
            new GroupTeleAttemptInput(GroupTeleResult.VERIFIED, null, "All confirmed"),
            null, null);
        assertThatThrownBy(() -> service.act(10L, logReq))
            .isInstanceOf(ConflictException.class)
            .extracting("code").isEqualTo("MEMBER_PHONE_MISSING");

        when(memberReadService.phoneOf(1L)).thenReturn(Optional.of("9876543210"));
        when(teleRepository.saveAndFlush(any(GroupTeleVerification.class))).thenAnswer(inv -> inv.getArgument(0));
        service.act(10L, logReq);

        ArgumentCaptor<GroupTeleVerification> captor = ArgumentCaptor.forClass(GroupTeleVerification.class);
        verify(teleRepository).saveAndFlush(captor.capture());
        GroupTeleVerification saved = captor.getValue();
        assertThat(saved.getPerson()).isEqualTo(GroupTelePerson.MEMBER);
        assertThat(saved.getAttemptNo()).isEqualTo(2);
        assertThat(saved.getPhoneCalled()).isEqualTo("9876543210");
        assertThat(saved.getCalledBy()).isEqualTo(30L);
        assertThat(saved.getCallDate()).isEqualTo(LocalDate.of(2026, 4, 10));

        // SEND_BACK default DOCUMENTS and explicit APPLY
        service.act(10L, new GroupTeleVerificationRequest(GroupTeleAction.SEND_BACK, null, null, "Need clearer photo"));
        verify(stageEngine).sendBack(
            new StageRef(LoanType.GROUP, 10L), "TELE_VERIFICATION", "DOCUMENTS", "Need clearer photo", CommandOrigin.STAGE_SERVICE);

        service.act(10L, new GroupTeleVerificationRequest(GroupTeleAction.SEND_BACK, null, "APPLY", "Fix tenure"));
        verify(stageEngine).sendBack(
            new StageRef(LoanType.GROUP, 10L), "TELE_VERIFICATION", "APPLY", "Fix tenure", CommandOrigin.STAGE_SERVICE);

        service.act(10L, new GroupTeleVerificationRequest(GroupTeleAction.REJECT, null, null, "Refused loan"));
        verify(stageEngine).reject(
            new StageRef(LoanType.GROUP, 10L), "TELE_VERIFICATION", "Refused loan", CommandOrigin.STAGE_SERVICE);
    }

    private static GroupTeleVerification failed(GroupTeleResult result) {
        GroupTeleVerification v = new GroupTeleVerification();
        v.setResult(result);
        return v;
    }

    private static GroupApplication teleStageApp() {
        GroupApplication app = new GroupApplication();
        app.setId(10L);
        app.setMemberId(1L);
        app.setCentreId(5L);
        app.setBranchId(1L);
        app.setCurrentStage("TELE_VERIFICATION");
        app.setStatus(ApplicationStatus.IN_PROGRESS);
        return app;
    }
}
