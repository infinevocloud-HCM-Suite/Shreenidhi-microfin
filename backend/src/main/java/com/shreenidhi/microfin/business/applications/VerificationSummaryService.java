package com.shreenidhi.microfin.business.applications;

import com.shreenidhi.microfin.business.applications.DocumentChecklistEvaluator.FileKey;
import com.shreenidhi.microfin.business.applications.TeleAttemptCounter.SubjectState;
import com.shreenidhi.microfin.business.applications.api.ApplicationFileSource;
import com.shreenidhi.microfin.business.applications.api.ChecklistFileView;
import com.shreenidhi.microfin.business.applications.api.ChecklistItemView;
import com.shreenidhi.microfin.business.applications.api.DocumentCheckView;
import com.shreenidhi.microfin.business.applications.api.DocumentRoundView;
import com.shreenidhi.microfin.business.applications.api.TeleAttemptView;
import com.shreenidhi.microfin.business.applications.api.TeleSubjectView;
import com.shreenidhi.microfin.business.applications.api.VerificationSummary;
import com.shreenidhi.microfin.business.applications.domain.ApplicationFile;
import com.shreenidhi.microfin.business.applications.domain.ApplicationFileRepository;
import com.shreenidhi.microfin.business.applications.domain.BusinessApplication;
import com.shreenidhi.microfin.business.applications.domain.DocCheckResult;
import com.shreenidhi.microfin.business.applications.domain.DocumentCheck;
import com.shreenidhi.microfin.business.applications.domain.DocumentCheckRepository;
import com.shreenidhi.microfin.business.applications.domain.DocumentVerification;
import com.shreenidhi.microfin.business.applications.domain.DocumentVerificationRepository;
import com.shreenidhi.microfin.business.applications.domain.Guarantor;
import com.shreenidhi.microfin.business.applications.domain.TelePerson;
import com.shreenidhi.microfin.business.applications.domain.TeleVerification;
import com.shreenidhi.microfin.business.applications.domain.TeleVerificationRepository;
import com.shreenidhi.microfin.business.customers.CustomerReadService;
import com.shreenidhi.microfin.business.customers.api.CustomerFileSummary;
import com.shreenidhi.microfin.business.customers.api.CustomerSummary;
import com.shreenidhi.microfin.core.identity.StaffReadService;
import com.shreenidhi.microfin.core.pipeline.PipelineSettings;
import com.shreenidhi.microfin.core.products.ProductCatalog;
import com.shreenidhi.microfin.core.products.ProductCatalog.DocumentRequirement;
import com.shreenidhi.microfin.core.products.api.DocumentAppliesTo;
import com.shreenidhi.microfin.core.settings.AppSettings;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Read-only verification summary service (T-52 rule 14).
 */
@Service
@RequiredArgsConstructor
public class VerificationSummaryService {

    private static final String CHECKLIST_STAGE = "APPLY";

    private final BusinessApplicationQueryService queryService;
    private final BusinessApplicationReadService applicationReadService;
    private final ApplicationFileRepository applicationFileRepository;
    private final DocumentVerificationRepository verificationRepository;
    private final DocumentCheckRepository checkRepository;
    private final TeleVerificationRepository teleRepository;
    private final CustomerReadService customerReadService;
    private final ProductCatalog productCatalog;
    private final StaffReadService staffReadService;
    private final TeleAttemptCounter attemptCounter;
    private final AppSettings appSettings;

    @Transactional(readOnly = true)
    public VerificationSummary getSummary(Long applicationId) {
        BusinessApplication app = queryService.loadInViewScope(applicationId);

        CustomerSummary customer = customerReadService.find(app.getCustomerId()).orElse(null);
        List<Guarantor> activeGuarantors = applicationReadService.activeGuarantors(applicationId);
        List<ApplicationFile> activeAppFiles = applicationFileRepository
            .findByApplicationIdAndActiveTrueOrderByUploadedAtDescIdDesc(applicationId);
        List<CustomerFileSummary> activeCustFiles = customerReadService.activeFilesOf(app.getCustomerId());

        List<DocumentVerification> rounds = verificationRepository.findByApplicationIdOrderByRoundNoAsc(applicationId);
        List<DocumentCheck> allChecks = rounds.isEmpty()
            ? List.of()
            : checkRepository.findByVerificationIdInOrderByIdAsc(
                rounds.stream().map(DocumentVerification::getId).toList());
        List<TeleVerification> teleRows = teleRepository.findByApplicationIdOrderByIdAsc(applicationId);

        Set<Long> userIds = new HashSet<>();
        rounds.forEach(r -> userIds.add(r.getVerifiedBy()));
        teleRows.forEach(t -> userIds.add(t.getCalledBy()));
        Map<Long, String> staffNames = userIds.isEmpty() ? Map.of() : staffReadService.displayNames(userIds);

        Map<Long, List<DocumentCheck>> checksByVerif = new HashMap<>();
        Map<FileKey, DocumentCheck> latestCheckByFile = new HashMap<>();
        for (DocumentCheck c : allChecks) {
            checksByVerif.computeIfAbsent(c.getVerificationId(), ignored -> new ArrayList<>()).add(c);
            latestCheckByFile.put(new FileKey(c.getFileSource(), c.getFileId()), c);
        }

        List<ChecklistItemView> checklist = buildChecklist(
            productCatalog.documentsFor(app.getProductId(), CHECKLIST_STAGE),
            activeCustFiles,
            activeAppFiles,
            activeGuarantors,
            latestCheckByFile);

        List<DocumentRoundView> roundViews = rounds.stream()
            .map(r -> new DocumentRoundView(
                r.getId(),
                r.getRoundNo(),
                r.getResult(),
                r.getRemarks(),
                r.getVerifiedBy(),
                staffNames.getOrDefault(r.getVerifiedBy(), "User #" + r.getVerifiedBy()),
                r.getVerifiedOn(),
                r.getVerifiedAt(),
                checksByVerif.getOrDefault(r.getId(), List.of()).stream()
                    .map(c -> new DocumentCheckView(c.getFileSource(), c.getFileId(), c.getResult(), c.getRemarks()))
                    .toList()))
            .toList();

        List<TeleAttemptView> attemptViews = teleRows.stream()
            .map(t -> new TeleAttemptView(
                t.getId(),
                t.getPerson(),
                t.getGuarantorId(),
                t.getPhoneCalled(),
                t.getAttemptNo(),
                t.getCallDate(),
                t.getCalledAt(),
                t.getCalledBy(),
                staffNames.getOrDefault(t.getCalledBy(), "User #" + t.getCalledBy()),
                t.getResult(),
                t.getNextCallOn(),
                t.getRemarks()))
            .toList();

        long maxTeleAttempts = appSettings.getLong(PipelineSettings.KEY_TELE_MAX_ATTEMPTS);
        List<TeleSubjectView> subjects = buildSubjects(
            customer != null ? customer.name() : "",
            customer != null ? customer.phone() : "",
            activeGuarantors,
            teleRows,
            maxTeleAttempts);

        return new VerificationSummary(
            app.getId(),
            app.getCurrentStage(),
            app.getStageStatus(),
            app.getVersion(),
            maxTeleAttempts,
            checklist,
            roundViews,
            attemptViews,
            subjects);
    }

    private static List<ChecklistItemView> buildChecklist(
        List<DocumentRequirement> requirements,
        List<CustomerFileSummary> custFiles,
        List<ApplicationFile> appFiles,
        List<Guarantor> guarantors,
        Map<FileKey, DocumentCheck> latestCheckByFile
    ) {
        List<ChecklistItemView> items = new ArrayList<>();
        for (DocumentRequirement req : requirements) {
            String docType = req.documentType().toUpperCase(Locale.ROOT);
            if (req.appliesTo() == DocumentAppliesTo.APPLICANT) {
                List<ChecklistFileView> matching = custFiles.stream()
                    .filter(f -> docType.equalsIgnoreCase(f.fileType()))
                    .map(f -> {
                        DocumentCheck latest = latestCheckByFile.get(
                            new FileKey(ApplicationFileSource.CUSTOMER_FILE, f.id()));
                        return new ChecklistFileView(
                            ApplicationFileSource.CUSTOMER_FILE,
                            f.id(),
                            f.fileType(),
                            f.fileName(),
                            f.contentType(),
                            f.sizeBytes(),
                            f.uploadedAt(),
                            latest != null ? latest.getResult() : null,
                            latest != null ? latest.getRemarks() : null);
                    })
                    .toList();
                boolean satisfied = matching.stream()
                    .anyMatch(f -> f.latestCheckResult() == DocCheckResult.OK);
                items.add(new ChecklistItemView(
                    docType, DocumentAppliesTo.APPLICANT, req.mandatory(), null, null, null, satisfied, matching));
            } else if (req.appliesTo() == DocumentAppliesTo.GUARANTOR) {
                for (Guarantor g : guarantors) {
                    List<ChecklistFileView> matching = appFiles.stream()
                        .filter(f -> f.getAppliesTo() == DocumentAppliesTo.GUARANTOR
                            && g.getId().equals(f.getGuarantorId())
                            && docType.equalsIgnoreCase(f.getFileType()))
                        .map(f -> {
                            DocumentCheck latest = latestCheckByFile.get(
                                new FileKey(ApplicationFileSource.APPLICATION_FILE, f.getId()));
                            return new ChecklistFileView(
                                ApplicationFileSource.APPLICATION_FILE,
                                f.getId(),
                                f.getFileType(),
                                f.getFileName(),
                                f.getContentType(),
                                f.getSizeBytes(),
                                f.getUploadedAt(),
                                latest != null ? latest.getResult() : null,
                                latest != null ? latest.getRemarks() : null);
                        })
                        .toList();
                    boolean satisfied = matching.stream()
                        .anyMatch(f -> f.latestCheckResult() == DocCheckResult.OK);
                    items.add(new ChecklistItemView(
                        docType, DocumentAppliesTo.GUARANTOR, req.mandatory(),
                        g.getId(), g.getSeqNo(), g.getName(), satisfied, matching));
                }
            }
        }
        return items;
    }

    private List<TeleSubjectView> buildSubjects(
        String applicantName,
        String applicantPhone,
        List<Guarantor> activeGuarantors,
        List<TeleVerification> teleRows,
        long maxTeleAttempts
    ) {
        List<TeleSubjectView> list = new ArrayList<>();
        SubjectState applicant = attemptCounter.compute(
            TelePerson.APPLICANT, null, applicantPhone, teleRows);
        list.add(toSubjectView(applicant, applicantName, maxTeleAttempts));

        for (Guarantor g : activeGuarantors) {
            TelePerson person = g.getSeqNo() == 1 ? TelePerson.GUARANTOR_1 : TelePerson.GUARANTOR_2;
            SubjectState state = attemptCounter.compute(person, g.getId(), g.getPhone(), teleRows);
            list.add(toSubjectView(state, g.getName(), maxTeleAttempts));
        }
        return list;
    }

    private static TeleSubjectView toSubjectView(SubjectState state, String name, long maxTeleAttempts) {
        int left = (int) Math.max(0L, maxTeleAttempts - state.failedCount());
        return new TeleSubjectView(
            state.person(),
            state.guarantorId(),
            name,
            state.currentPhone(),
            state.status(),
            state.failedCount(),
            left);
    }
}
