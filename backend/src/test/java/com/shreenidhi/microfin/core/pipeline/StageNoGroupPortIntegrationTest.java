package com.shreenidhi.microfin.core.pipeline;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.AccessAuthentications;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.DataScope;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

/** Verifies 404 when no {@link StageSubjectPort} is registered for the caller's workspace (spec §11 I16). */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, StageNoGroupPortIntegrationTest.BusinessOnlyPortConfig.class})
@ActiveProfiles("test")
class StageNoGroupPortIntegrationTest {

    @TestConfiguration
    static class BusinessOnlyPortConfig {
        @Bean
        InMemoryStageSubjectPort businessOnlyStagePort() {
            return new InMemoryStageSubjectPort(LoanType.BUSINESS, "sn_business", "loan_application");
        }
    }

    @Autowired
    MockMvc mockMvc;

    @Test // I16
    void rejectInGroupWorkspaceReturns404WhenOnlyBusinessPortIsRegistered() throws Exception {
        Authentication groupUser = AccessAuthentications.from(
            new AccessClaims(
                10L,
                LoanType.GROUP,
                Set.of(1L),
                Map.of(PipelinePermissions.PIPELINE_DOCUMENTS_ACT, DataScope.ALL)),
            "group.user",
            "Group User");

        mockMvc.perform(post("/api/pipeline/applications/1/reject")
                .with(authentication(groupUser))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"expectedStage":"DOCUMENTS","reason":"No group port yet"}
                    """))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }
}
