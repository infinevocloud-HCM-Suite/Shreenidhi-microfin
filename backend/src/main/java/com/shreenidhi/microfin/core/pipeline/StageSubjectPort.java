package com.shreenidhi.microfin.core.pipeline;

import com.shreenidhi.microfin.common.LoanType;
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
     * Whether the generic {@code /api/pipeline/applications/{id}/send-back} or {@code /reject} endpoint is
     * permitted for {@code stageCode} (T-35 rule 10). Stages with dedicated action endpoints return {@code false}
     * for {@link StageEventKind#REJECT}.
     */
    default boolean allowsGenericCommands(String stageCode, StageEventKind kind) {
        return true;
    }
}
