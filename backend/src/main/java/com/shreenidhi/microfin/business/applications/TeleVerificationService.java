package com.shreenidhi.microfin.business.applications;

import com.shreenidhi.microfin.business.applications.TeleAttemptCounter.SubjectState;
import com.shreenidhi.microfin.business.applications.api.BusinessApplicationDetail;
import com.shreenidhi.microfin.business.applications.api.TeleAttemptInput;
import com.shreenidhi.microfin.business.applications.api.TeleVerificationRequest;
import com.shreenidhi.microfin.business.applications.domain.BusinessApplication;
import com.shreenidhi.microfin.business.applications.domain.Guarantor;
import com.shreenidhi.microfin.business.applications.domain.TeleAction;
import com.shreenidhi.microfin.business.applications.domain.TelePerson;
import com.shreenidhi.microfin.business.applications.domain.TeleVerification;
import com.shreenidhi.microfin.business.applications.domain.TeleVerificationRepository;
import com.shreenidhi.microfin.business.customers.CustomerReadService;
import com.shreenidhi.microfin.business.customers.api.CustomerSummary;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ConflictException;
import com.shreenidhi.microfin.common.error.ForbiddenException;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.security.DataScopes;
import com.shreenidhi.microfin.common.security.ScopeFilter;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.audit.AuditEvent;
import com.shreenidhi.microfin.core.audit.AuditLogService;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.pipeline.ApplicationStatus;
import com.shreenidhi.microfin.core.pipeline.PipelinePermissions;
import com.shreenidhi.microfin.core.pipeline.PipelineSettings;
import com.shreenidhi.microfin.core.pipeline.StageEngine;
import com.shreenidhi.microfin.core.pipeline.StageRef;
import com.shreenidhi.microfin.core.pipeline.StageStatus;
import com.shreenidhi.microfin.core.settings.AppSettings;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Business tele-verification stage service (T-52 rules 5–10).
 */
@Service
@RequiredArgsConstructor
public class TeleVerificationService {

    private static final String STAGE_TELE_VERIFICATION = "TELE_VERIFICATION";

    private final BusinessApplicationReadService applicationReadService;
    private final BusinessApplicationQueryService queryService;
    private final TeleVerificationRepository teleRepository;
    private final CustomerReadService customerReadService;
    private final TeleAttemptCounter attemptCounter;
    private final TeleActionMatrix actionMatrix;
    private final AppSettings appSettings;
    private final AuditLogService auditLogService;
    private final StageEngine stageEngine;
    private final Clock clock;

    @Transactional
    public BusinessApplicationDetail record(Long applicationId, TeleVerificationRequest req) {
        CurrentUser user = CurrentUsers.require();
        BusinessApplication app = applicationReadService.lock(applicationId);

        assertPermissionAndScope(user, app);
        assertOpenAndMatchingVersion(app, req);

        CustomerSummary customer = customerReadService.find(app.getCustomerId())
            .orElseThrow(() -> new RuleViolationException("CUSTOMER_NOT_ACTIVE", "Customer not found"));
        List<Guarantor> activeGuarantors = applicationReadService.activeGuarantors(applicationId);
        List<TeleVerification> existingRows = teleRepository.findByApplicationIdOrderByIdAsc(applicationId);

        Map<TelePerson, SubjectState> initialSubjects = buildInitialSubjects(
            customer.phone(), activeGuarantors, existingRows);
        long maxAttempts = appSettings.getLong(PipelineSettings.KEY_TELE_MAX_ATTEMPTS);
        LocalDate today = AppTime.today(clock);

        actionMatrix.evaluate(
            req.action(),
            req.attempts(),
            initialSubjects,
            maxAttempts,
            today,
            req.remarks(),
            req.toStage());

        if (req.action() == TeleAction.COMPLETE) {
            if (!customerReadService.canApply(app.getCustomerId())) {
                throw new RuleViolationException(
                    "CUSTOMER_NOT_ACTIVE", "Customer is not active and cannot proceed");
            }
            for (Guarantor g : activeGuarantors) {
                if (customerReadService.isBlacklistedAadhaar(g.getAadhaarNumber())) {
                    throw new RuleViolationException(
                        "GUARANTOR_BLACKLISTED",
                        "Active guarantor #" + g.getSeqNo() + " is blacklisted");
                }
            }
        }

        List<TeleAttemptInput> safeAttempts = req.attempts() == null ? List.of() : req.attempts();
        LocalDateTime now = AppTime.now(clock);
        List<Long> insertedIds = new ArrayList<>(safeAttempts.size());
        if (!safeAttempts.isEmpty()) {
            List<TeleVerification> toSave = new ArrayList<>(safeAttempts.size());
            for (TeleAttemptInput input : safeAttempts) {
                SubjectState initial = initialSubjects.get(input.person());
                TeleVerification row = new TeleVerification();
                row.setApplicationId(applicationId);
                row.setPerson(input.person());
                row.setGuarantorId(initial.guarantorId());
                row.setPhoneCalled(initial.currentPhone());
                row.setAttemptNo(initial.maxAttemptNo() + 1);
                row.setCallDate(today);
                row.setCalledAt(now);
                row.setCalledBy(user.userId());
                row.setResult(input.result());
                row.setNextCallOn(input.nextCallOn());
                row.setRemarks(trimToNull(input.remarks()));
                toSave.add(row);
            }
            List<TeleVerification> saved = teleRepository.saveAllAndFlush(toSave);
            saved.forEach(r -> insertedIds.add(r.getId()));
        }

        String cleanedRemarks = trimToNull(req.remarks());
        StageRef ref = new StageRef(LoanType.BUSINESS, applicationId);
        switch (req.action()) {
            case LOG_ATTEMPT -> auditLogService.record(new AuditEvent(
                "sn_business",
                "loan_application",
                applicationId,
                AuditAction.UPDATE,
                Map.of("stage", STAGE_TELE_VERIFICATION, "stageStatus", app.getStageStatus().name()),
                Map.of("teleAttemptIds", insertedIds),
                "Logged tele-verification attempts"));
            case COMPLETE -> stageEngine.complete(ref, STAGE_TELE_VERIFICATION, cleanedRemarks);
            case REJECT -> stageEngine.reject(ref, STAGE_TELE_VERIFICATION, cleanedRemarks);
            case SEND_BACK -> stageEngine.sendBack(ref, STAGE_TELE_VERIFICATION, req.toStage().trim(), cleanedRemarks);
        }

        return queryService.get(applicationId);
    }

    private Map<TelePerson, SubjectState> buildInitialSubjects(
        String applicantPhone,
        List<Guarantor> activeGuarantors,
        List<TeleVerification> existingRows
    ) {
        Map<TelePerson, SubjectState> map = new EnumMap<>(TelePerson.class);
        map.put(
            TelePerson.APPLICANT,
            attemptCounter.compute(TelePerson.APPLICANT, null, applicantPhone, existingRows));

        for (Guarantor g : activeGuarantors) {
            TelePerson person = g.getSeqNo() == 1 ? TelePerson.GUARANTOR_1 : TelePerson.GUARANTOR_2;
            map.put(person, attemptCounter.compute(person, g.getId(), g.getPhone(), existingRows));
        }
        return map;
    }

    private static void assertPermissionAndScope(CurrentUser user, BusinessApplication app) {
        if (!user.hasAction(PipelinePermissions.PIPELINE_TELE_VERIFICATION_ACT)) {
            throw new ForbiddenException(
                "Missing permission: " + PipelinePermissions.PIPELINE_TELE_VERIFICATION_ACT);
        }
        ScopeFilter scope = DataScopes.filter(PipelinePermissions.PIPELINE_TELE_VERIFICATION_ACT);
        scope.assertBranch(app.getBranchId());
        if (scope.isOwn() && !user.userId().equals(app.getCreatedBy())) {
            throw new ForbiddenException("Access denied outside own scope");
        }
    }

    private static void assertOpenAndMatchingVersion(BusinessApplication app, TeleVerificationRequest req) {
        if (app.getStatus() == ApplicationStatus.REJECTED || app.getStatus() == ApplicationStatus.DISBURSED) {
            throw new RuleViolationException(
                "APPLICATION_CLOSED", "Application is already closed with status " + app.getStatus());
        }
        if (!STAGE_TELE_VERIFICATION.equals(app.getCurrentStage())
            || (app.getStageStatus() != StageStatus.PENDING && app.getStageStatus() != StageStatus.SENT_BACK)
            || app.getStatus() != ApplicationStatus.IN_PROGRESS) {
            throw new ConflictException("Application is not in TELE_VERIFICATION stage ready for calls");
        }
        if (req.expectedStage() != null && !STAGE_TELE_VERIFICATION.equals(req.expectedStage())) {
            throw new ConflictException("Expected stage does not match current stage TELE_VERIFICATION");
        }
        if (!Objects.equals(req.version(), app.getVersion())) {
            throw new ConflictException("Application has been modified; reload and try again");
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
