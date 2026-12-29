package com.shreenidhi.microfin.business.applications;

import com.shreenidhi.microfin.business.applications.domain.BusinessApplication;
import com.shreenidhi.microfin.business.applications.domain.BusinessApplicationRepository;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.core.pipeline.StageChange;
import com.shreenidhi.microfin.core.pipeline.StageEventKind;
import com.shreenidhi.microfin.core.pipeline.StageState;
import com.shreenidhi.microfin.core.pipeline.StageSubjectPort;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@link StageSubjectPort} for {@link LoanType#BUSINESS}. The only code in {@code business} permitted to mutate
 * {@code currentStage}, {@code stageStatus}, {@code status}, and {@code rejectionReason} (spec §2 rule 18).
 */
@Component
@RequiredArgsConstructor
public class BusinessStageSubjectPort implements StageSubjectPort {

    private static final Set<String> DEDICATED_REJECT_STAGES =
        Set.of("FEE", "SHOP_VERIFICATION", "DISBURSEMENT");

    private final BusinessApplicationRepository applicationRepository;

    @Override
    public LoanType loanType() {
        return LoanType.BUSINESS;
    }

    @Override
    public String schemaName() {
        return "sn_business";
    }

    @Override
    public String tableName() {
        return "loan_application";
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<StageState> lock(Long applicationId) {
        return applicationRepository.findByIdForUpdate(applicationId).map(BusinessStageSubjectPort::toState);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<StageState> find(Long applicationId) {
        return applicationRepository.findById(applicationId).map(BusinessStageSubjectPort::toState);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void apply(Long applicationId, StageChange change) {
        BusinessApplication app = applicationRepository.findById(applicationId)
            .orElseThrow(() -> new NotFoundException("BusinessApplication", applicationId));
        app.setCurrentStage(change.currentStage());
        app.setStageStatus(change.stageStatus());
        app.setStatus(change.status());
        app.setRejectionReason(change.rejectionReason());
        applicationRepository.saveAndFlush(app);
    }

    @Override
    public boolean allowsGenericCommands(String stageCode) {
        return !"DOCUMENTS".equals(stageCode) && !"TELE_VERIFICATION".equals(stageCode);
    }

    /** T-35 rule 10: FEE, SHOP_VERIFICATION and DISBURSEMENT reject only via their stage endpoints; send-back stays generic. */
    @Override
    public boolean allowsGenericCommands(String stageCode, StageEventKind kind) {
        if (kind == StageEventKind.REJECT && DEDICATED_REJECT_STAGES.contains(stageCode)) {
            return false;
        }
        return allowsGenericCommands(stageCode);
    }

    private static StageState toState(BusinessApplication app) {
        return new StageState(
            app.getCurrentStage(),
            app.getStageStatus(),
            app.getStatus(),
            app.getBranchId(),
            app.getCreatedBy()
        );
    }
}
