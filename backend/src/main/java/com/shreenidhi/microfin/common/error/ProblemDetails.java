package com.shreenidhi.microfin.common.error;

import com.shreenidhi.microfin.common.web.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;

/** Builds RFC 9457 ProblemDetail responses with consistent {@code code}, {@code requestId}, and {@code errors}. */
public final class ProblemDetails {

    public static final URI ABOUT_BLANK = URI.create("about:blank");
    public static final MediaType PROBLEM_JSON = MediaType.APPLICATION_PROBLEM_JSON;

    private ProblemDetails() {
    }

    public static ProblemDetail build(
        HttpStatus status,
        String code,
        String detail,
        String instancePath,
        List<FieldValidationError> errors
    ) {
        ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, detail);
        pd.setType(ABOUT_BLANK);
        pd.setTitle(status.getReasonPhrase());
        if (instancePath != null && !instancePath.isBlank()) {
            pd.setInstance(URI.create(instancePath));
        }
        pd.setProperty("code", code);
        pd.setProperty("requestId", currentRequestId());
        if (errors != null && !errors.isEmpty()) {
            pd.setProperty("errors", errors);
        }
        return pd;
    }

    public static String currentRequestId() {
        String id = MDC.get(RequestIdFilter.MDC_KEY);
        return (id != null && !id.isBlank()) ? id : UUID.randomUUID().toString();
    }

    public static String pathOf(WebRequest request) {
        if (request instanceof ServletWebRequest swr) {
            return pathOf(swr.getRequest());
        }
        return null;
    }

    public static String pathOf(HttpServletRequest request) {
        return request == null ? null : request.getRequestURI();
    }
}

