package com.shreenidhi.microfin.core.auth;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** T-30 tests U1–U3: minimum app version filter (rule 23). */
class AppVersionFilterTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    private AppVersionFilter filter(long min) {
        AppVersionProperties props = new AppVersionProperties();
        props.setMinVersionCode(min);
        props.setDownloadUrl("https://app.example.test/downloads/shreenidhi-finance.apk");
        return new AppVersionFilter(props, jsonMapper);
    }

    private MockHttpServletResponse run(AppVersionFilter filter, String method, String uri,
                                        String client, String version) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
        request.setRequestURI(uri);
        if (client != null) {
            request.addHeader(AppVersionFilter.HEADER_CLIENT, client);
        }
        if (version != null) {
            request.addHeader(AppVersionFilter.HEADER_APP_VERSION, version);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response;
    }

    // U1: min 0 disables the check entirely
    @Test
    void minZeroPassesAppWithoutVersion() throws Exception {
        MockHttpServletResponse res = run(filter(0), "GET", "/api/users", "APP", null);
        assertThat(res.getStatus()).isEqualTo(HttpServletResponse.SC_OK);
    }

    // U2: at or above the minimum passes; below, missing or malformed is refused with the full body
    @Test
    void appAtMinimumPasses() throws Exception {
        assertThat(run(filter(1042), "GET", "/api/users", "APP", "1042").getStatus()).isEqualTo(200);
        assertThat(run(filter(1042), "GET", "/api/users", "APP", "1050").getStatus()).isEqualTo(200);
    }

    @Test
    void appBelowMinimumGets426WithBody() throws Exception {
        MockHttpServletResponse res = run(filter(1042), "POST", "/api/auth/login", "APP", "1041");
        assertThat(res.getStatus()).isEqualTo(426);
        assertThat(res.getContentType()).startsWith("application/problem+json");
        JsonNode body = jsonMapper.readTree(res.getContentAsString());
        assertThat(body.get("code").asString()).isEqualTo("APP_UPDATE_REQUIRED");
        assertThat(body.get("title").asString()).isEqualTo("App update required");
        assertThat(body.get("status").asInt()).isEqualTo(426);
        assertThat(body.get("minVersionCode").asLong()).isEqualTo(1042L);
        assertThat(body.get("downloadUrl").asString())
            .isEqualTo("https://app.example.test/downloads/shreenidhi-finance.apk");
        assertThat(body.get("requestId").asString()).isNotBlank();
    }

    @Test
    void appWithMissingOrMalformedVersionGets426() throws Exception {
        assertThat(run(filter(1042), "GET", "/api/users", "APP", null).getStatus()).isEqualTo(426);
        assertThat(run(filter(1042), "GET", "/api/users", "APP", "abc").getStatus()).isEqualTo(426);
        assertThat(run(filter(1042), "GET", "/api/users", "APP", "-1").getStatus()).isEqualTo(426);
    }

    // U3: non-APP clients, OPTIONS, and actuator paths always pass
    @Test
    void nonAppClientsPassWithoutVersion() throws Exception {
        assertThat(run(filter(1042), "GET", "/api/users", "WEB", null).getStatus()).isEqualTo(200);
        assertThat(run(filter(1042), "GET", "/api/users", null, null).getStatus()).isEqualTo(200);
        // exact match as T-04 rule 4: lower case is not the app
        assertThat(run(filter(1042), "GET", "/api/users", "app", null).getStatus()).isEqualTo(200);
    }

    @Test
    void optionsAndActuatorPass() throws Exception {
        assertThat(run(filter(1042), "OPTIONS", "/api/users", "APP", null).getStatus()).isEqualTo(200);
        assertThat(run(filter(1042), "GET", "/actuator/health/readiness", "APP", null).getStatus()).isEqualTo(200);
    }
}
