package com.shreenidhi.microfin.core.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.common.web.RequestIdFilter;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.audit.domain.AuditLog;
import com.shreenidhi.microfin.core.audit.domain.AuditLogRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.MDC;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

class AuditLogServiceTest {

    private final AuditLogRepository auditLogRepository = mock(AuditLogRepository.class);
    private final ObjectMapper objectMapper = JsonMapper.builder().build();
    private final Clock clock = Clock.fixed(Instant.parse("2026-04-01T08:30:00Z"), AppTime.IST);
    private final AuditLogService auditLogService = new AuditLogService(auditLogRepository, objectMapper, clock);

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
        JobActor.clear();
        MDC.clear();
    }

    @Test
    void masksSensitiveKeysRecursivelyIncludingArraysAndPreservesContext() {
        CurrentUser principal = new CurrentUser(7L, "testuser", "Test User", LoanType.BUSINESS, Set.of(1L), Set.of());
        SecurityContextHolder.getContext()
            .setAuthentication(new UsernamePasswordAuthenticationToken(principal, "n/a", Set.of()));
        MDC.put(RequestIdFilter.MDC_KEY, "req-123");
        when(auditLogRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        Map<String, Object> afterPayload = Map.of(
            "name", "X",
            "aadhaarNumber", "123456789012",
            "panCard", "ABCDE1234F",
            "passwordHash", "secret-val",
            "phones", List.of("9876543210", "9123456780"),
            "nested", Map.of(
                "phone", "9876543210",
                "mobileAlt", "9123456780",
                "aadhaarList", List.of("123456789012"))
        );

        auditLogService.record(new AuditEvent(
            "sn_core", "users", 42L, AuditAction.INSERT, null, afterPayload, "created user"));

        ArgumentCaptor<AuditLog> captor = ArgumentCaptor.forClass(AuditLog.class);
        verify(auditLogRepository).save(captor.capture());

        AuditLog saved = captor.getValue();
        assertThat(saved.getUserId()).isEqualTo(7L);
        assertThat(saved.getAction()).isEqualTo(AuditAction.INSERT);
        assertThat(saved.getRequestId()).isEqualTo("req-123");
        assertThat(saved.getReason()).isEqualTo("created user");
        assertThat(saved.getBeforeJson()).isNull();

        JsonNode tree = objectMapper.readTree(saved.getAfterJson());
        assertThat(tree.get("name").asString()).isEqualTo("X");
        assertThat(tree.get("aadhaarNumber").asString()).isEqualTo("•••• •••• 9012");
        assertThat(tree.get("panCard").asString()).isEqualTo("••••••234F");
        assertThat(tree.get("passwordHash").asString()).isEqualTo("***");
        assertThat(tree.get("phones").get(0).asString()).isEqualTo("••••••3210");
        assertThat(tree.get("phones").get(1).asString()).isEqualTo("••••••6780");
        assertThat(tree.get("nested").get("phone").asString()).isEqualTo("••••••3210");
        assertThat(tree.get("nested").get("mobileAlt").asString()).isEqualTo("••••••6780");
        assertThat(tree.get("nested").get("aadhaarList").get(0).asString()).isEqualTo("•••• •••• 9012");
    }

    @Test
    void rejectsAuditWithoutCurrentUserOrJobActor() {
        assertThatThrownBy(() -> auditLogService.record(new AuditEvent(
            "sn_core", "users", 1L, AuditAction.UPDATE, null, Map.of("active", false), null)))
            .isInstanceOf(IllegalStateException.class);
    }
}
