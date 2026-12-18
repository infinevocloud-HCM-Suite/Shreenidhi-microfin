package com.shreenidhi.microfin.core.settings;

import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.audit.domain.AuditLog;
import com.shreenidhi.microfin.core.audit.domain.AuditLogRepository;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import com.shreenidhi.microfin.core.settings.api.SettingsHistoryEntry;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Queries {@code sn_core.audit_log} for settings changes across T-32 tables. */
@Service
public class SettingsHistoryService {

    private static final Set<String> SETTINGS_TABLES = Set.of(
        "loan_product",
        "loan_product_range",
        "penalty_rule",
        "penalty_slab",
        "product_document",
        "app_setting",
        "holiday",
        "financial_year",
        "lookup_type",
        "lookup_value"
    );

    private final AuditLogRepository auditLogRepository;
    private final UserRepository userRepository;
    private final ObjectMapper objectMapper;

    public SettingsHistoryService(
        AuditLogRepository auditLogRepository,
        UserRepository userRepository,
        ObjectMapper objectMapper
    ) {
        this.auditLogRepository = auditLogRepository;
        this.userRepository = userRepository;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public Page<SettingsHistoryEntry> history(String table, Long rowId, Pageable pageable) {
        String tableFilter = (table == null || table.isBlank()) ? null : table.trim();
        Pageable safePage = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize());
        Page<AuditLog> page = auditLogRepository.findSettingsHistory(
            AuditAction.SETTING, SETTINGS_TABLES, tableFilter, rowId, safePage);

        List<Long> userIds = page.getContent().stream()
            .map(AuditLog::getUserId)
            .filter(Objects::nonNull)
            .distinct()
            .toList();
        Map<Long, String> names = userIds.isEmpty() ? Map.of() : userRepository.findAllById(userIds).stream()
            .collect(Collectors.toMap(User::getId, SettingsHistoryService::formatUserName));

        return page.map(a -> new SettingsHistoryEntry(
            a.getAt(),
            names.getOrDefault(a.getUserId(), a.getUserId().equals(SystemUser.ID) ? "System" : "User #" + a.getUserId()),
            a.getTableName(),
            a.getRowId(),
            parseJson(a.getBeforeJson()),
            parseJson(a.getAfterJson())));
    }

    private JsonNode parseJson(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return objectMapper.readTree(raw);
    }

    private static String formatUserName(User user) {
        if (user.getLastName() == null || user.getLastName().isBlank()) {
            return user.getFirstName();
        }
        return user.getFirstName() + " " + user.getLastName();
    }
}
