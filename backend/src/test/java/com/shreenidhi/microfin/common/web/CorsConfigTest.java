package com.shreenidhi.microfin.common.web;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.filter.CorsFilter;

class CorsConfigTest {

    private final CorsConfig corsConfig = new CorsConfig();

    @Test
    void allowsConfiguredOriginOnPreflight() throws Exception {
        MockMvc mockMvc = standaloneWithOrigins(List.of("https://app.example.test"));

        mockMvc.perform(options("/api/test/ping")
                .header("Origin", "https://app.example.test")
                .header("Access-Control-Request-Method", "GET")
                .header("Access-Control-Request-Headers", "Authorization, X-Request-Id"))
            .andExpect(status().isOk())
            .andExpect(header().string("Access-Control-Allow-Origin", "https://app.example.test"))
            .andExpect(header().string("Access-Control-Expose-Headers", containsString("X-Request-Id")))
            .andExpect(header().string("Access-Control-Max-Age", "3600"))
            .andExpect(header().doesNotExist("Access-Control-Allow-Credentials"));
    }

    // T-30 U5: the Android app's https://localhost origin pre-flights with x-client and x-app-version.
    @Test
    void allowsAppOriginAndHeadersOnPreflight() throws Exception {
        MockMvc mockMvc = standaloneWithOrigins(List.of("https://app.example.test", "https://localhost"));

        mockMvc.perform(options("/api/auth/login")
                .header("Origin", "https://localhost")
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "x-client, x-app-version, authorization"))
            .andExpect(status().isOk())
            .andExpect(header().string("Access-Control-Allow-Origin", "https://localhost"))
            .andExpect(header().string("Access-Control-Allow-Headers", containsString("X-Client")))
            .andExpect(header().string("Access-Control-Allow-Headers", containsString("X-App-Version")))
            .andExpect(header().string("Access-Control-Allow-Headers", containsString("Authorization")));
    }

    @Test
    void rejectsUnknownOriginOnPreflight() throws Exception {
        MockMvc mockMvc = standaloneWithOrigins(List.of("https://app.example.test"));

        mockMvc.perform(options("/api/test/ping")
                .header("Origin", "https://evil.example.test")
                .header("Access-Control-Request-Method", "GET"))
            .andExpect(status().isForbidden())
            .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void emitsNoCorsHeadersWhenAllowedOriginsEmpty() throws Exception {
        MockMvc mockMvc = standaloneWithOrigins(List.of());

        mockMvc.perform(options("/api/test/ping")
                .header("Origin", "https://app.example.test")
                .header("Access-Control-Request-Method", "GET"))
            .andExpect(status().isOk())
            .andExpect(header().doesNotExist("Access-Control-Allow-Origin"))
            .andExpect(header().doesNotExist("Access-Control-Allow-Methods"));
    }

    private MockMvc standaloneWithOrigins(List<String> origins) {
        CorsProperties properties = new CorsProperties();
        properties.setAllowedOrigins(origins);
        return MockMvcBuilders.standaloneSetup(new PingController())
            .addFilters(new CorsFilter(corsConfig.corsConfigurationSource(properties)))
            .build();
    }

    @RestController
    static class PingController {
        @GetMapping("/api/test/ping")
        String ping() {
            return "ok";
        }
    }
}
