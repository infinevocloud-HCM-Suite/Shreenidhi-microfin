package com.shreenidhi.microfin.group.applications;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.FieldValidationError;
import com.shreenidhi.microfin.common.error.FieldValidationException;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.pipeline.ApplicationStatus;
import com.shreenidhi.microfin.core.pipeline.CommandOrigin;
import com.shreenidhi.microfin.core.pipeline.PipelinePermissions;
import com.shreenidhi.microfin.core.pipeline.PipelineSettings;
import com.shreenidhi.microfin.core.pipeline.StageEngine;
import com.shreenidhi.microfin.core.pipeline.StageRef;
import com.shreenidhi.microfin.core.settings.AppSettings;
import com.shreenidhi.microfin.group.applications.api.GroupTeleAttemptInput;
import com.shreenidhi.microfin.group.applications.api.GroupTeleVerificationRequest;
import com.shreenidhi.microfin.group.applications.api.GroupTeleVerificationView;
import com.shreenidhi.microfin.group.applications.domain.GroupApplication;
import com.shreenidhi.microfin.group.applications.domain.GroupApplicationRepository;
import com.shreenidhi.microfin.group.applications.domain.GroupTeleAction;
import com.shreenidhi.microfin.group.applications.domain.GroupTelePerson;
import com.shreenidhi.microfin.group.applications.domain.GroupTeleResult;
import com.shreenidhi.microfin.group.applications.domain.GroupTeleVerification;
import com.shreenidhi.microfin.group.applications.domain.GroupTeleVerificationRepository;
import com.shreenidhi.microfin.group.members.MemberReadService;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Group {@code TELE_VERIFICATION} stage service with attempt tracking (T-43 rules 14–17). */
@Service
@RequiredArgsConstructor
public class GroupTeleVerificationService {

    private static final String STAGE_TELE = "TELE_VERIFICATION";
    private static final Set<String> SEND_BACK_TARGETS = Set.of("APPLY", "DOCUMENTS");
    private static final int MIN_REMARKS = 5;
    private static final int MAX_REMARKS = 500;

    private final GroupApplicationRepository applicationRepository;
    private final GroupTeleVerificationRepository teleRepository;
    private final GroupApplicationService applicationService;
    private final GroupApplicationQueryService queryService;
    private final MemberReadService memberReadService;
    private final AppSettings appSettings;
    private final StageEngine stageEngine;
    private final Clock clock;

    @Transactional(readOnly = true)
    public GroupTeleVerificationView get(Long applicationId) {
        GroupApplication app = queryService.loadInViewScope(applicationId);
        return queryService.teleVerificationOf(app);
    }

    @Transactional
    public GroupTeleVerificationView act(Long applicationId, GroupTeleVerificationRequest req) {
        CurrentUser user = CurrentUsers.require();
        GroupApplication app = applicationRepository.findByIdForUpdate(applicationId)
            .orElseThrow(() -> new NotFoundException("GroupApplication", applicationId));
        applicationService.assertActScope(user, PipelinePermissions.PIPELINE_TELE_VERIFICATION_ACT,
            app.getBranchId(), app.getCentreId(), app.getCreatedBy());

        if (app.getStatus() != ApplicationStatus.IN_PROGRESS || !STAGE_TELE.equals(app.getCurrentStage())) {
            throw new ConflictException("STAGE_NOT_TELE",
                "Tele-verification is only allowed at the TELE_VERIFICATION stage");
        }

        LocalDate today = AppTime.today(clock);
        long maxAttempts = appSettings.getLong(PipelineSettings.KEY_TELE_MAX_ATTEMPTS);
        List<GroupTeleVerification> existing = teleRepository.findByApplicationIdOrderByAttemptNoAsc(app.getId());
        long failedCount = existing.stream().filter(r -> r.getResult().isFailed()).count();

        if (req.attempt() != null) {
            validateAttempt(req.attempt(), today);
            if (req.action() == GroupTeleAction.LOG_ATTEMPT
                    && req.attempt().result().isFailed()
                    && failedCount >= maxAttempts) {
                throw new ConflictException("MAX_TELE_ATTEMPTS_REACHED",
                    "Maximum failed tele-verification attempts (" + maxAttempts + ") reached");
            }
            String phone = memberReadService.phoneOf(app.getMemberId())
                .filter(p -> p.matches("\\d{10}"))
                .orElseThrow(() -> new ConflictException("MEMBER_PHONE_MISSING",
                    "Member must have a valid 10-digit phone number for tele-verification"));

            GroupTeleVerification row = new GroupTeleVerification();
            row.setApplicationId(app.getId());
            row.setPerson(GroupTelePerson.MEMBER);
            row.setPhoneCalled(phone);
            row.setAttemptNo(existing.size() + 1);
            row.setCallDate(today);
            row.setCalledAt(AppTime.now(clock));
            row.setCalledBy(user.userId());
            row.setResult(req.attempt().result());
            row.setNextCallOn(req.attempt().nextCallOn());
            row.setRemarks(trimToNull(req.attempt().remarks()));
            teleRepository.saveAndFlush(row);
            existing = teleRepository.findByApplicationIdOrderByAttemptNoAsc(app.getId());
        } else if (req.action() == GroupTeleAction.LOG_ATTEMPT) {
            throw new FieldValidationException(List.of(new FieldValidationError(
                "attempt", "VALIDATION_FAILED", "attempt is required for LOG_ATTEMPT")));
        }

        StageRef ref = new StageRef(LoanType.GROUP, app.getId());
        String remarks = trimToNull(req.remarks());

        switch (req.action()) {
            case LOG_ATTEMPT -> {
                // Attempt persisted; application remains at TELE_VERIFICATION.
            }
            case COMPLETE -> {
                if (existing.isEmpty() || existing.getLast().getResult() != GroupTeleResult.VERIFIED) {
                    throw new ConflictException("TELE_NOT_VERIFIED",
                        "Cannot complete tele-verification without a VERIFIED call");
                }
                stageEngine.complete(ref, STAGE_TELE, remarks);
            }
            case SEND_BACK -> {
                requireRemarks(remarks);
                String target = req.toStage() == null || req.toStage().isBlank() ? "DOCUMENTS" : req.toStage().trim();
                if (!SEND_BACK_TARGETS.contains(target)) {
                    throw new FieldValidationException(List.of(new FieldValidationError(
                        "toStage", "VALIDATION_FAILED", "toStage must be APPLY or DOCUMENTS")));
                }
                stageEngine.sendBack(ref, STAGE_TELE, target, remarks, CommandOrigin.STAGE_SERVICE);
            }
            case REJECT -> {
                requireRemarks(remarks);
                stageEngine.reject(ref, STAGE_TELE, remarks, CommandOrigin.STAGE_SERVICE);
            }
        }

        return queryService.teleVerificationOf(app);
    }

    private static void validateAttempt(GroupTeleAttemptInput attempt, LocalDate today) {
        if (attempt.result().requiresNextCallOn()) {
            if (attempt.nextCallOn() == null || attempt.nextCallOn().isBefore(today)) {
                throw new FieldValidationException(List.of(new FieldValidationError(
                    "attempt.nextCallOn", "VALIDATION_FAILED",
                    "nextCallOn is required and cannot be in the past for " + attempt.result())));
            }
        }
    }

    private static void requireRemarks(String remarks) {
        if (remarks == null || remarks.length() < MIN_REMARKS || remarks.length() > MAX_REMARKS) {
            throw new FieldValidationException(List.of(new FieldValidationError(
                "remarks", "VALIDATION_FAILED",
                "Remarks must be between " + MIN_REMARKS + " and " + MAX_REMARKS + " characters")));
        }
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
