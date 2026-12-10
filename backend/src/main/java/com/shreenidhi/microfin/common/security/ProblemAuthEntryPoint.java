package com.shreenidhi.microfin.common.security;

import com.shreenidhi.microfin.common.error.ProblemDetails;
import com.shreenidhi.microfin.common.error.UnauthenticatedException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;

/** Emits RFC 9457 Problem Details for filter-level 401 authentication errors. */
@Component
public class ProblemAuthEntryPoint implements AuthenticationEntryPoint {

    private final JsonMapper jsonMapper;

    public ProblemAuthEntryPoint(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    @Override
    public void commence(
        HttpServletRequest request,
        HttpServletResponse response,
        AuthenticationException authException
    ) throws IOException {
        String code = "UNAUTHENTICATED";
        String detail = "Authentication required";
        if (authException != null && authException.getCause() instanceof UnauthenticatedException ue) {
            code = ue.getCode();
            detail = ue.getMessage();
        }
        ProblemDetail pd = ProblemDetails.build(
            HttpStatus.UNAUTHORIZED,
            code,
            detail,
            ProblemDetails.pathOf(request),
            null
        );
        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        response.setContentType(ProblemDetails.PROBLEM_JSON.toString());
        jsonMapper.writeValue(response.getOutputStream(), pd);
    }
}

