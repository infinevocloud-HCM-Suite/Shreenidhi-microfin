package com.shreenidhi.microfin.common.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.error.ApiExceptionHandler;
import com.shreenidhi.microfin.common.security.TestSecurityConfig;
import com.shreenidhi.microfin.common.security.WithCurrentUser;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, TestSecurityConfig.class})
@ActiveProfiles("test")
class WebSecurityAndProblemTest {

    @Autowired
    MockMvc mockMvc;

    @Test
    @WithCurrentUser(id = 7, loanType = LoanType.BUSINESS, actions = {"test.me"}, branches = {3})
    void returnsCurrentUserWhenActionPresent() throws Exception {
        mockMvc.perform(get("/api/test/me"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.userId").value(7))
            .andExpect(jsonPath("$.loanType").value("BUSINESS"))
            .andExpect(jsonPath("$.branchIds[0]").value(3));
    }

    @Test
    @WithCurrentUser(id = 7, actions = {})
    void returns403WhenUserLacksAction() throws Exception {
        mockMvc.perform(get("/api/test/me").header("X-Request-Id", "req-403-1"))
            .andExpect(status().isForbidden())
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(header().string("X-Request-Id", "req-403-1"))
            .andExpect(jsonPath("$.code").value("FORBIDDEN"))
            .andExpect(jsonPath("$.requestId").value("req-403-1"));
    }

    @Test
    @WithCurrentUser(id = 7, actions = {"test.me"})
    void returns403OnValidateAndBoomWithoutTheirActions() throws Exception {
        mockMvc.perform(post("/api/test/validate")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"amount": 100.00, "reference": "REF1"}
                    """))
            .andExpect(status().isForbidden())
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        mockMvc.perform(get("/api/test/boom/runtime"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void returns401ViaEntryPointWhenUnauthenticated() throws Exception {
        mockMvc.perform(get("/api/test/me").header("X-Request-Id", "req-401-1"))
            .andExpect(status().isUnauthorized())
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(header().string("X-Request-Id", "req-401-1"))
            .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
            .andExpect(jsonPath("$.requestId").value("req-401-1"));
    }

    @Test
    @WithCurrentUser(actions = {"test.validate"})
    void validatesPayloadAndRequestId() throws Exception {
        mockMvc.perform(post("/api/test/validate")
                .header("X-Request-Id", "abc-123")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"amount": "abc"}
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(header().string("X-Request-Id", "abc-123"))
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
            .andExpect(jsonPath("$.requestId").value("abc-123"))
            .andExpect(jsonPath("$.errors[0].field").value("amount"));

        String tooLongId = "x".repeat(100);
        mockMvc.perform(post("/api/test/validate")
                .header("X-Request-Id", tooLongId)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"amount": 100.00}
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(header().string("X-Request-Id", matchesPattern("^[0-9a-f-]{36}$")))
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
            .andExpect(jsonPath("$.requestId").value(matchesPattern("^[0-9a-f-]{36}$")))
            .andExpect(jsonPath("$.errors[0].field").value("reference"));
    }

    @Test
    @WithCurrentUser(actions = {"test.boom"})
    void mapsAllBoomKindsAndLogs500StackWithRequestId() throws Exception {
        mockMvc.perform(get("/api/test/boom/rule"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("RECEIPT_BACKDATED_TOO_FAR"));

        mockMvc.perform(get("/api/test/boom/not-found"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        mockMvc.perform(get("/api/test/boom/conflict"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("CONFLICT"));

        Logger handlerLogger = (Logger) LoggerFactory.getLogger(ApiExceptionHandler.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        handlerLogger.addAppender(appender);

        try {
            mockMvc.perform(get("/api/test/boom/runtime").header("X-Request-Id", "boom-500-req"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.detail").value(ApiExceptionHandler.INTERNAL_ERROR_DETAIL))
                .andExpect(jsonPath("$.requestId").value("boom-500-req"))
                .andExpect(content().string(not(containsString("SELECT"))));

            assertThat(appender.list).anySatisfy(event -> {
                assertThat(event.getMDCPropertyMap()).containsEntry("requestId", "boom-500-req");
                assertThat(event.getThrowableProxy()).isNotNull();
                assertThat(event.getThrowableProxy().getClassName()).contains("IllegalStateException");
            });
        } finally {
            handlerLogger.detachAppender(appender);
        }
    }

    @Test
    void actuatorHealthRemainsPublic() throws Exception {
        mockMvc.perform(get("/actuator/health"))
            .andExpect(status().isOk());
    }
}

