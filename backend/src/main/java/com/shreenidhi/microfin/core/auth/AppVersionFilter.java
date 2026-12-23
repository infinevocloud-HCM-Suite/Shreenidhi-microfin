package com.shreenidhi.microfin.core.auth;

import com.shreenidhi.microfin.common.error.ProblemDetails;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

/**
 * Refuses Android app versions older than the latest release with 426 {@code APP_UPDATE_REQUIRED}
 * (T-30 rule 23). Applies to every request except {@code OPTIONS} and {@code /actuator/**}, including
 * {@code POST /api/auth/login}; runs after CORS and before token authentication, so the 426 carries
 * CORS headers and needs no session.
 */
public class AppVersionFilter extends OncePerRequestFilter {

    public static final String HEADER_CLIENT = "X-Client";
    public static final String HEADER_APP_VERSION = "X-App-Version";
    public static final String CODE = "APP_UPDATE_REQUIRED";

    private final AppVersionProperties properties;
    private final JsonMapper jsonMapper;

    public AppVersionFilter(AppVersionProperties properties, JsonMapper jsonMapper) {
        this.properties = properties;
        this.jsonMapper = jsonMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (HttpMethod.OPTIONS.matches(request.getMethod())) {
            return true;
        }
        String uri = request.getRequestURI();
        return uri != null && uri.startsWith("/actuator/");
    }

    @Override
    protected void doFilterInternal(
        HttpServletRequest request,
        HttpServletResponse response,
        FilterChain filterChain
    ) throws ServletException, IOException {
        long min = properties.getMinVersionCode();
        // Exact match, as T-04 rule 4: only "APP" is the Android app; everything else is the web.
        if (min <= 0 || !"APP".equals(request.getHeader(HEADER_CLIENT)) || atLeast(request, min)) {
            filterChain.doFilter(request, response);
            return;
        }
        ProblemDetail pd = ProblemDetails.build(
            HttpStatus.UPGRADE_REQUIRED,
            CODE,
            "This app version is no longer supported.",
            ProblemDetails.pathOf(request),
            null
        );
        pd.setTitle("App update required");
        pd.setProperty("minVersionCode", min);
        pd.setProperty("downloadUrl", properties.getDownloadUrl());
        response.setStatus(HttpStatus.UPGRADE_REQUIRED.value());
        response.setContentType(ProblemDetails.PROBLEM_JSON.toString());
        // Serialize with the properties flattened to top level, as Spring MVC's ProblemDetail mixin does
        // for every other error response (T-00 format). Raw Jackson would nest them under "properties".
        java.util.Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("type", pd.getType().toString());
        body.put("title", pd.getTitle());
        body.put("status", pd.getStatus());
        body.put("detail", pd.getDetail());
        if (pd.getInstance() != null) {
            body.put("instance", pd.getInstance().toString());
        }
        if (pd.getProperties() != null) {
            body.putAll(pd.getProperties());
        }
        jsonMapper.writeValue(response.getOutputStream(), body);
    }

    private static boolean atLeast(HttpServletRequest request, long min) {
        String raw = request.getHeader(HEADER_APP_VERSION);
        if (raw == null || raw.isBlank()) {
            return false;
        }
        try {
            long version = Long.parseLong(raw.trim());
            return version > 0 && version >= min;
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
