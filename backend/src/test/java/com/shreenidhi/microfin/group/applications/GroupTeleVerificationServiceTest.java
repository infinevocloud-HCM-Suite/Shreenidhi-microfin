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
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.security.AccessAuthentications;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.core.pipeline.ApplicationStatus;
import com.shreenidhi.microfin.core.pipeline.PipelinePermissions;
import com.shreenidhi.microfin.core.pipeline.PipelineSettings;
import com.shreenidhi.microfin.core.pipeline.StageEngine;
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

/** Unit tests U2 for {@link GroupTeleVerificationService}. */
class GroupTeleVerificationServiceTest {

    private final GroupApplicationRepository applicationRepository = mock(GroupApplicationRepository.class);
    private final GroupTeleVerificationRepository teleRepository = mock(GroupTeleVerificationRepository.class);
    private final GroupApplicationQueryService queryService = mock(GroupApplicationQueryService.class);
    private final MemberReadService memberReadService = mock(MemberReadService.class);
    private final AppSettings appSettings = mock(AppSettings.class);
    private final StageEngine stageEngine = mock(StageEngine.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-04-10T06:00:00Z"), ZoneOffset.UTC);

    private GroupTeleVerificationService service;

    @BeforeEach
    void setUp() {
        service = new GroupTeleVerificationService(
            applicationRepository, teleRepository, queryService, memberReadService, appSettings, stageEngine, clock);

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

    @Test
    void enforcesMaxAttemptsNextCallDateAndCompleteRequiresVerified() {
        GroupApplication app = teleStageApp();

        when(applicationRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(app));
        when(appSettings.getLong(PipelineSettings.KEY_TELE_MAX_ATTEMPTS)).thenReturn(2L);

        GroupTeleVerification a1 = new GroupTeleVerification();
        a1.setResult(GroupTeleResult.NOT_VERIFIED);
        GroupTeleVerification a2 = new GroupTeleVerification();
        a2.setResult(GroupTeleResult.REFUSED);
        when(teleRepository.findByApplicationIdOrderByAttemptNoAsc(10L)).thenReturn(List.of(a1, a2));

        var callBackNoDate = new GroupTeleVerificationRequest(
            GroupTeleAction.LOG_ATTEMPT,
            new GroupTeleAttemptInput(GroupTeleResult.CALL_BACK, null, "no answer"),
            null, null);
        assertThatThrownBy(() -> service.act(10L, callBackNoDate))
            .isInstanceOf(FieldValidationException.class);

        var thirdFailed = new GroupTeleVerificationRequest(
            GroupTeleAction.LOG_ATTEMPT,
            new GroupTeleAttemptInput(GroupTeleResult.NOT_VERIFIED, null, "still wrong"),
            null, null);
        assertThatThrownBy(() -> service.act(10L, thirdFailed))
            .isInstanceOf(ConflictException.class)
            .extracting("code").isEqualTo("MAX_TELE_ATTEMPTS_REACHED");

        var pastDate = new GroupTeleVerificationRequest(
            GroupTeleAction.LOG_ATTEMPT,
            new GroupTeleAttemptInput(GroupTeleResult.UNREACHABLE, LocalDate.of(2026, 4, 1), null),
            null, null);
        assertThatThrownBy(() -> service.act(10L, pastDate))
            .isInstanceOf(FieldValidationException.class);

        var completeUnverified = new GroupTeleVerificationRequest(
            GroupTeleAction.COMPLETE, null, null, null);
        assertThatThrownBy(() -> service.act(10L, completeUnverified))
            .isInstanceOf(RuleViolationException.class)
            .extracting("code").isEqualTo("TELE_NOT_VERIFIED");
    }

    @Test
    void logAttemptPersistsServerFieldsAndRejectsMissingPhoneAndShortRemarks() {
        GroupApplication app = teleStageApp();
        when(applicationRepository.findByIdForUpdate(10L)).thenReturn(Optional.of(app));
        when(appSettings.getLong(PipelineSettings.KEY_TELE_MAX_ATTEMPTS)).thenReturn(3L);

        GroupTeleVerification prev = new GroupTeleVerification();
        prev.setResult(GroupTeleResult.CALL_BACK);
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

        var shortSendBack = new GroupTeleVerificationRequest(GroupTeleAction.SEND_BACK, null, "DOCUMENTS", "bad");
        assertThatThrownBy(() -> service.act(10L, shortSendBack))
            .isInstanceOf(FieldValidationException.class);

        var shortReject = new GroupTeleVerificationRequest(GroupTeleAction.REJECT, null, null, "no");
        assertThatThrownBy(() -> service.act(10L, shortReject))
            .isInstanceOf(FieldValidationException.class);
    }

    private static GroupApplication teleStageApp() {
        GroupApplication app = new GroupApplication();
        app.setId(10L);
        app.setMemberId(1L);
        app.setBranchId(1L);
        app.setCurrentStage("TELE_VERIFICATION");
        app.setStatus(ApplicationStatus.IN_PROGRESS);
        return app;
    }
}
