package com.shreenidhi.microfin.core.pipeline;

import com.shreenidhi.microfin.common.LoanType;
import java.util.Objects;
import java.util.Optional;

/**
 * SPI implemented by {@code business} (T-34) and {@code group} (T-43) loan modules so {@link StageEngine}
 * can lock and update applications without importing module classes.
 */
public interface StageSubjectPort {

    LoanType loanType();

    String schemaName();

    String tableName();

    Optional<StageState> lock(Long applicationId);

    Optional<StageState> find(Long applicationId);

    void apply(Long applicationId, StageChange change);

    /**
     * Whether generic {@code /api/pipeline/applications/{id}/send-back} and {@code /reject} may act when the
     * application is at {@code stageCode} (T-52 rule 11).
     */
    default boolean allowsGenericCommands(String stageCode) {
        return true;
    }

    /**
     * Kind-aware variant (T-35 rule 10): a stage may keep generic send-back open while routing reject to its
     * dedicated endpoint. Defaults to {@link #allowsGenericCommands(String)} for both kinds.
     */
    default boolean allowsGenericCommands(String stageCode, StageEventKind kind) {
        return allowsGenericCommands(stageCode);
    }

    /**
     * Checks {@link com.shreenidhi.microfin.common.security.DataScope#OWN} ownership for an application.
     * Defaults to matching {@link StageState#assignedUserId()}.
     */
    default boolean isInOwnScope(Long applicationId, Long userId, StageState state) {
        return Objects.equals(userId, state.assignedUserId());
    }
}
