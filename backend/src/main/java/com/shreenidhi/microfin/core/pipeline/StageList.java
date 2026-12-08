package com.shreenidhi.microfin.core.pipeline;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.RuleViolationException;
import com.shreenidhi.microfin.core.pipeline.api.StageInfo;
import com.shreenidhi.microfin.core.pipeline.domain.Stage;
import com.shreenidhi.microfin.core.pipeline.domain.StageRepository;
import java.util.List;
import java.util.Optional;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/** Reads and validates the ordered stage definitions per loan type from {@code sn_core.stage}. */
@Component
public class StageList {

    public static final String FIRST_STAGE = "APPLY";
    public static final String LAST_STAGE = "DISBURSEMENT";

    private final StageRepository stageRepository;

    public StageList(StageRepository stageRepository) {
        this.stageRepository = stageRepository;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void validateOnStartup() {
        validateStages(LoanType.BUSINESS, stageRepository.findByLoanTypeOrderBySortOrderAsc(LoanType.BUSINESS));
        validateStages(LoanType.GROUP, stageRepository.findByLoanTypeOrderBySortOrderAsc(LoanType.GROUP));
    }

    static void validateStages(LoanType loanType, List<Stage> stages) {
        List<Stage> active = stages.stream().filter(Stage::isActive).toList();
        if (active.isEmpty()
            || !FIRST_STAGE.equals(active.getFirst().getCode())
            || !LAST_STAGE.equals(active.getLast().getCode())) {
            throw new IllegalStateException(
                "Active stage list for " + loanType + " must start with " + FIRST_STAGE
                    + " and end with " + LAST_STAGE);
        }
    }

    public List<StageInfo> active(LoanType loanType) {
        requireWorkspaceLoanType(loanType);
        return stageRepository.findByLoanTypeOrderBySortOrderAsc(loanType).stream()
            .filter(Stage::isActive)
            .map(StageList::toInfo)
            .toList();
    }

    public List<Stage> allStages(LoanType loanType) {
        requireWorkspaceLoanType(loanType);
        return stageRepository.findByLoanTypeOrderBySortOrderAsc(loanType);
    }

    public Stage get(LoanType loanType, String code) {
        requireWorkspaceLoanType(loanType);
        if (code == null || code.isBlank()) {
            throw new RuleViolationException("STAGE_UNKNOWN", "Stage code is required");
        }
        return stageRepository.findByLoanTypeAndCode(loanType, code)
            .orElseThrow(() -> new RuleViolationException("STAGE_UNKNOWN", "Unknown stage: " + code));
    }

    public Optional<Stage> find(LoanType loanType, String code) {
        requireWorkspaceLoanType(loanType);
        if (code == null || code.isBlank()) {
            return Optional.empty();
        }
        return stageRepository.findByLoanTypeAndCode(loanType, code);
    }

    public Stage getActive(LoanType loanType, String code) {
        Stage stage = get(loanType, code);
        if (!stage.isActive()) {
            throw new RuleViolationException("STAGE_UNKNOWN", "Stage is inactive: " + code);
        }
        return stage;
    }

    public Optional<StageInfo> next(LoanType loanType, String currentCode) {
        Stage current = get(loanType, currentCode);
        return stageRepository.findByLoanTypeOrderBySortOrderAsc(loanType).stream()
            .filter(Stage::isActive)
            .filter(s -> s.getSortOrder() > current.getSortOrder())
            .findFirst()
            .map(StageList::toInfo);
    }

    public boolean isLast(LoanType loanType, String code) {
        List<StageInfo> activeList = active(loanType);
        return !activeList.isEmpty() && activeList.getLast().code().equals(code);
    }

    private static StageInfo toInfo(Stage s) {
        return new StageInfo(s.getCode(), s.getName(), s.getSortOrder(), s.isSendBackBarrier(), s.getPermissionCode());
    }

    private static void requireWorkspaceLoanType(LoanType loanType) {
        if (loanType != LoanType.BUSINESS && loanType != LoanType.GROUP) {
            throw new RuleViolationException("STAGE_UNKNOWN", "Invalid workspace loan type: " + loanType);
        }
    }
}
