package com.shreenidhi.microfin.core.settings.api;

import java.time.LocalDateTime;
import tools.jackson.databind.JsonNode;

/** Settings change-history row backed by {@code sn_core.audit_log}. */
public record SettingsHistoryEntry(
    LocalDateTime at,
    String userName,
    String table,
    Long rowId,
    JsonNode before,
    JsonNode after
) {
}
