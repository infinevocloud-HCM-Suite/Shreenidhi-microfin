package com.shreenidhi.microfin.common.security;

import com.shreenidhi.microfin.common.error.ProblemDetails;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Emits RFC 9457 Problem Details for filter-level 403 authorization errors. */
@Component
public class ProblemAccessDeniedHandler implements AccessDeniedHandler {

    private final JsonMapper jsonMapper;

    public ProblemAccessDeniedHandler(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    @Override
    public void handle(
        HttpServletRequest request,
        HttpServletResponse response,
        AccessDeniedException accessDeniedException
    ) throws IOException {
        ProblemDetail pd = ProblemDetails.build(
            HttpStatus.FORBIDDEN,
            "FORBIDDEN",
            "Access denied",
            ProblemDetails.pathOf(request),
            null
        );
        response.setStatus(HttpStatus.FORBIDDEN.value());
        response.setContentType(ProblemDetails.PROBLEM_JSON.toString());
        jsonMapper.writeValue(response.getOutputStream(), pd);
    }
}

