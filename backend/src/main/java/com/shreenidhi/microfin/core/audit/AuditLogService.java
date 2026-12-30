package com.shreenidhi.microfin.core.audit;

import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.CurrentUsers;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.text.Mask;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.common.web.RequestIdFilter;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.audit.domain.AuditLog;
import com.shreenidhi.microfin.core.audit.domain.AuditLogRepository;
import java.time.Clock;
import java.util.Collection;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** Writes transactionally bound audit entries to {@code sn_core.audit_log} with PII key masking. */
@Service
public class AuditLogService {

    private static final Pattern SENSITIVE_KEY = Pattern.compile("(?i)^(aadhaar|pan|phone|password|mobile).*");

    private final AuditLogRepository auditLogRepository;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public AuditLogService(AuditLogRepository auditLogRepository, ObjectMapper objectMapper, Clock clock) {
        this.auditLogRepository = auditLogRepository;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    /** Records an audit row in the caller's active transaction, masking sensitive keys before saving. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void record(AuditEvent event) {
        Objects.requireNonNull(event, "event must not be null");
        Long userId = CurrentUsers.find().map(CurrentUser::userId)
            .or(JobActor::get)
            .orElseThrow(() -> new IllegalStateException("no actor: audit outside a request or a job"));

        AuditLog entry = new AuditLog();
        entry.setAt(AppTime.now(clock));
        entry.setUserId(userId);
        entry.setSchemaName(event.schema());
        entry.setTableName(event.table());
        entry.setRowId(event.rowId());
        entry.setAction(event.action());
        entry.setBeforeJson(serializeAndMask(event.before()));
        entry.setAfterJson(serializeAndMask(event.after()));
        entry.setReason(event.reason());
        entry.setRequestId(MDC.get(RequestIdFilter.MDC_KEY));

        auditLogRepository.save(entry);
    }

    /** Returns the subset of {@code rowIds} that {@code userId} has viewed via {@link AuditAction#FILE_VIEW}. */
    @Transactional(readOnly = true)
    public Set<Long> viewedRowIds(String schemaName, String tableName, Collection<Long> rowIds, Long userId) {
        if (rowIds == null || rowIds.isEmpty() || userId == null) {
            return Set.of();
        }
        return new HashSet<>(auditLogRepository.findActedRowIds(
            schemaName, tableName, AuditAction.FILE_VIEW, userId, rowIds));
    }

    private String serializeAndMask(Object value) {
        if (value == null) {
            return null;
        }
        JsonNode root = (value instanceof JsonNode node) ? node.deepCopy() : objectMapper.valueToTree(value);
        if (root == null || root.isNull()) {
            return null;
        }
        maskTree(root);
        return objectMapper.writeValueAsString(root);
    }

    private void maskTree(JsonNode node) {
        if (node instanceof ObjectNode obj) {
            for (Map.Entry<String, JsonNode> entry : obj.properties()) {
                String key = entry.getKey();
                JsonNode child = entry.getValue();
                if (child == null || child.isNull()) {
                    continue;
                }
                if (SENSITIVE_KEY.matcher(key).matches()) {
                    if (child.isString() || child.isNumber()) {
                        entry.setValue(obj.stringNode(maskValue(key, scalarText(child))));
                    } else if (child instanceof ArrayNode array) {
                        maskSensitiveArray(key, array, obj);
                    } else {
                        maskTree(child);
                    }
                } else {
                    maskTree(child);
                }
            }
        } else if (node instanceof ArrayNode array) {
            for (JsonNode item : array) {
                maskTree(item);
            }
        }
    }

    private void maskSensitiveArray(String key, ArrayNode array, ObjectNode factoryOwner) {
        for (int i = 0; i < array.size(); i++) {
            JsonNode elem = array.get(i);
            if (elem == null || elem.isNull()) {
                continue;
            }
            if (elem.isString() || elem.isNumber()) {
                array.set(i, factoryOwner.stringNode(maskValue(key, scalarText(elem))));
            } else if (elem instanceof ArrayNode nestedArray) {
                maskSensitiveArray(key, nestedArray, factoryOwner);
            } else {
                maskTree(elem);
            }
        }
    }

    private static String scalarText(JsonNode node) {
        return node.isString() ? node.stringValue() : node.asString();
    }

    private static String maskValue(String key, String raw) {
        String lower = key.toLowerCase(Locale.ROOT);
        if (lower.startsWith("password")) {
            return "***";
        }
        String masked;
        if (lower.startsWith("aadhaar")) {
            masked = Mask.aadhaar(raw);
        } else if (lower.startsWith("pan")) {
            masked = Mask.pan(raw);
        } else if (lower.startsWith("phone") || lower.startsWith("mobile")) {
            masked = Mask.phone(raw);
        } else {
            masked = Mask.last4(raw);
        }
        return masked != null ? masked : "••••";
    }
}
