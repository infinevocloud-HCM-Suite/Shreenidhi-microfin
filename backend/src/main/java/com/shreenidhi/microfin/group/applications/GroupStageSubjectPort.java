package com.shreenidhi.microfin.group.applications;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.NotFoundException;
import com.shreenidhi.microfin.core.pipeline.StageChange;
import com.shreenidhi.microfin.core.pipeline.StageEventKind;
import com.shreenidhi.microfin.core.pipeline.StageState;
import com.shreenidhi.microfin.core.pipeline.StageSubjectPort;
import com.shreenidhi.microfin.group.applications.domain.GroupApplication;
import com.shreenidhi.microfin.group.applications.domain.GroupApplicationRepository;
import com.shreenidhi.microfin.group.centres.CentreReadService;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * {@link StageSubjectPort} for {@link LoanType#GROUP}. The only code in {@code group} permitted to mutate
 * {@code currentStage}, {@code stageStatus}, {@code status}, and {@code rejectionReason}.
 */
@Component
@RequiredArgsConstructor
public class GroupStageSubjectPort implements StageSubjectPort {

    private static final Set<String> DEDICATED_REJECT_STAGES = Set.of("FEE", "DISBURSEMENT");

    private final GroupApplicationRepository applicationRepository;
    private final CentreReadService centreReadService;

    @Override
    public LoanType loanType() {
        return LoanType.GROUP;
    }

    @Override
    public String schemaName() {
        return "sn_group";
    }

    @Override
    public String tableName() {
        return "member_loan_application";
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<StageState> lock(Long applicationId) {
        return applicationRepository.findByIdForUpdate(applicationId).map(GroupStageSubjectPort::toState);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<StageState> find(Long applicationId) {
        return applicationRepository.findById(applicationId).map(GroupStageSubjectPort::toState);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void apply(Long applicationId, StageChange change) {
        GroupApplication app = applicationRepository.findById(applicationId)
            .orElseThrow(() -> new NotFoundException("GroupApplication", applicationId));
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

    @Override
    public boolean allowsGenericCommands(String stageCode, StageEventKind kind) {
        if (kind == StageEventKind.REJECT && DEDICATED_REJECT_STAGES.contains(stageCode)) {
            return false;
        }
        return allowsGenericCommands(stageCode);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean isInOwnScope(Long applicationId, Long userId, StageState state) {
        if (Objects.equals(state.assignedUserId(), userId)) {
            return true;
        }
        return applicationRepository.findById(applicationId)
            .map(app -> centreReadService.activeCentreIdsForAgent(userId).contains(app.getCentreId()))
            .orElse(false);
    }

    private static StageState toState(GroupApplication app) {
        return new StageState(
            app.getCurrentStage(),
            app.getStageStatus(),
            app.getStatus(),
            app.getBranchId(),
            app.getCreatedBy()
        );
    }
}
