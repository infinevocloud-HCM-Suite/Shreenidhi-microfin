package com.shreenidhi.microfin.common.error;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.CurrentUser;
import com.shreenidhi.microfin.common.web.RequestIdFilter;
import com.shreenidhi.microfin.common.web.TestEchoController;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.http.converter.json.ProblemDetailJacksonMixin;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

class ApiExceptionHandlerTest {

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        JsonMapper mapper = JsonMapper.builder()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .addMixIn(ProblemDetail.class, ProblemDetailJacksonMixin.class)
            .build();
        this.mockMvc = MockMvcBuilders.standaloneSetup(new TestEchoController())
            .setControllerAdvice(new ApiExceptionHandler())
            .addFilters(new RequestIdFilter())
            .setMessageConverters(new JacksonJsonHttpMessageConverter(mapper))
            .build();
    }

    @Test
    void mapsEachExceptionKindToRfc9457ProblemDetails() throws Exception {
        mockMvc.perform(get("/api/test/boom/rule").header("X-Request-Id", "req-rule-1"))
            .andExpect(status().isBadRequest())
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(header().string("X-Request-Id", "req-rule-1"))
            .andExpect(jsonPath("$.code").value("RECEIPT_BACKDATED_TOO_FAR"))
            .andExpect(jsonPath("$.requestId").value("req-rule-1"))
            .andExpect(jsonPath("$.detail").value("Receipt date too old"));

        mockMvc.perform(get("/api/test/boom/unauthenticated"))
            .andExpect(status().isUnauthorized())
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
            .andExpect(jsonPath("$.requestId").isNotEmpty());

        mockMvc.perform(get("/api/test/boom/forbidden"))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
            new CurrentUser(7L, "user7", "User Seven", LoanType.BUSINESS, Set.of(3L), Set.of()), null, List.of()));
        try {
            mockMvc.perform(get("/api/test/boom/denied"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
        } finally {
            SecurityContextHolder.clearContext();
        }

        mockMvc.perform(get("/api/test/boom/not-found"))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        mockMvc.perform(get("/api/test/boom/conflict"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("CONFLICT"));

        mockMvc.perform(get("/api/test/boom/data-integrity"))
            .andExpect(status().isConflict())
            .andExpect(jsonPath("$.code").value("CONFLICT"))
            .andExpect(content().string(not(containsString("uk_x"))));

        mockMvc.perform(get("/api/test/boom/runtime"))
            .andExpect(status().isInternalServerError())
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
            .andExpect(jsonPath("$.detail").value(ApiExceptionHandler.INTERNAL_ERROR_DETAIL))
            .andExpect(content().string(not(containsString("IllegalStateException"))))
            .andExpect(content().string(not(containsString("SELECT"))));
    }

    @Test
    void accessDeniedWithoutAuthenticatedUserIs401NotForbidden() throws Exception {
        SecurityContextHolder.clearContext();
        mockMvc.perform(get("/api/test/boom/denied"))
            .andExpect(status().isUnauthorized())
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void preservesNestedValidationFieldPathsAndMapsUnreadableJson() throws Exception {
        mockMvc.perform(post("/api/test/validate")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {
                      "amount": 100.00,
                      "reference": "",
                      "guarantors": [
                        {"phone": "9876543210"},
                        {"phone": ""}
                      ]
                    }
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
            .andExpect(jsonPath("$.errors[?(@.field=='reference')].code").value("NOT_BLANK"))
            .andExpect(jsonPath("$.errors[?(@.field=='guarantors[1].phone')].code").value("NOT_BLANK"));

        mockMvc.perform(post("/api/test/validate")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"amount": "abc", "reference": "REF1"}
                    """))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
            .andExpect(jsonPath("$.errors[0].field").value("amount"));
    }
}

