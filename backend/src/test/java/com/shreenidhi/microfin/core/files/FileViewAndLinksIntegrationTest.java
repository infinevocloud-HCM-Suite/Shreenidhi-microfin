package com.shreenidhi.microfin.core.files;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.files.FileCategory;
import com.shreenidhi.microfin.common.files.FileStore;
import com.shreenidhi.microfin.common.files.StoredFile;
import com.shreenidhi.microfin.common.security.AccessAuthentications;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.security.token.AccessTokenCodec;
import com.shreenidhi.microfin.common.security.token.ImplicitGrants;
import com.shreenidhi.microfin.common.security.token.TokenStage;
import com.shreenidhi.microfin.common.time.AppTime;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.audit.domain.AuditLog;
import com.shreenidhi.microfin.core.audit.domain.AuditLogRepository;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserLogin;
import com.shreenidhi.microfin.core.identity.domain.UserLoginRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.mysql.MySQLContainer;

/**
 * Integration tests for {@link FileLinks} and {@code GET /api/files/view} against Testcontainers MySQL
 * (T-25 I1–I6).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, FileViewAndLinksIntegrationTest.MutableClockConfig.class})
@ActiveProfiles("test")
class FileViewAndLinksIntegrationTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class MutableClockConfig {
        @Bean
        @Primary
        MutableClock testMutableClock() {
            return new MutableClock(Instant.parse("2026-12-14T04:00:00Z"));
        }
    }

    static class MutableClock extends Clock {
        private final AtomicReference<Instant> ref;

        MutableClock(Instant initial) {
            this.ref = new AtomicReference<>(initial);
        }

        void set(Instant instant) {
            ref.set(instant);
        }

        void advance(Duration duration) {
            ref.updateAndGet(i -> i.plus(duration));
        }

        @Override
        public ZoneId getZone() {
            return AppTime.IST;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return ref.get();
        }
    }

    @Autowired MockMvc mockMvc;
    @Autowired MySQLContainer mysqlContainer;
    @Autowired MutableClock mutableClock;
    @Autowired FileStore fileStore;
    @Autowired FileLinks fileLinks;
    @Autowired AuditLogRepository auditLogRepository;
    @Autowired UserLoginRepository userLoginRepository;
    @Autowired UserRepository userRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired AccessTokenCodec accessTokenCodec;

    private final List<String> createdKeys = new ArrayList<>();

    @BeforeEach
    void setUp() {
        mutableClock.set(Instant.parse("2026-12-14T04:00:00Z"));
        cleanFixtures();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
        JobActor.clear();
        for (String key : createdKeys) {
            fileStore.delete(key);
        }
        createdKeys.clear();
        cleanFixtures();
    }

    private void cleanFixtures() {
        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        jdbc.update("DELETE FROM sn_core.audit_log");
        jdbc.update("DELETE FROM sn_core.refresh_token");
        jdbc.update("DELETE FROM sn_core.user_branch");
        jdbc.update("DELETE FROM sn_core.user_role");
        jdbc.update("DELETE FROM sn_core.users WHERE id > 1");
        jdbc.update("DELETE FROM sn_core.user_login WHERE id > 1");
    }

    @Test
    void issueWritesFileViewAuditAndServesSignedUrlWithSecurityAndExpiryChecks() throws Exception {
        User staff = createStaff("files.u");
        byte[] pdfBytes = "%PDF-1.7\n1 0 obj\n%%EOF\n".getBytes(StandardCharsets.US_ASCII);
        StoredFile stored = fileStore.put(
            FileCategory.CUSTOMER_DOCUMENT,
            "pan-card.pdf",
            "application/pdf",
            new ByteArrayInputStream(pdfBytes),
            pdfBytes.length
        );
        createdKeys.add(stored.key());

        String fullToken = accessTokenCodec.encode(
            TokenStage.FULL,
            staff.getId(),
            "files.u",
            "Files User",
            new AccessClaims(staff.getId(), LoanType.BUSINESS, Set.of(1L), ImplicitGrants.forStage(TokenStage.FULL)),
            null
        ).token();

        SecurityContextHolder.getContext().setAuthentication(
            AccessAuthentications.from(
                new AccessClaims(staff.getId(), LoanType.BUSINESS, Set.of(1L), ImplicitGrants.forStage(TokenStage.FULL)),
                "files.u",
                "Files User"
            ));
        FileViewLink link;
        try {
            link = fileLinks.issue(new FileRef(
                "sn_business", "customer_file", 42L, stored.key(), "pan-card.pdf", "application/pdf"));
        } finally {
            SecurityContextHolder.clearContext();
        }

        // I1: GET signed URL -> 200, exact bytes, rule 11 headers, 1 FILE_VIEW audit row
        MvcResult asyncResult = mockMvc.perform(get(link.url())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + fullToken))
            .andExpect(request().asyncStarted())
            .andReturn();

        MvcResult served = mockMvc.perform(asyncDispatch(asyncResult))
            .andExpect(status().isOk())
            .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/pdf"))
            .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, "inline"))
            .andExpect(header().string("X-Content-Type-Options", "nosniff"))
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
            .andExpect(header().longValue(HttpHeaders.CONTENT_LENGTH, pdfBytes.length))
            .andReturn();
        assertThat(served.getResponse().getContentAsByteArray()).isEqualTo(pdfBytes);

        List<AuditLog> audits = auditLogRepository.findAll();
        assertThat(audits).hasSize(1);
        AuditLog audit = audits.getFirst();
        assertThat(audit.getAction()).isEqualTo(AuditAction.FILE_VIEW);
        assertThat(audit.getSchemaName()).isEqualTo("sn_business");
        assertThat(audit.getTableName()).isEqualTo("customer_file");
        assertThat(audit.getRowId()).isEqualTo(42L);
        assertThat(audit.getUserId()).isEqualTo(staff.getId());

        // I2: tampered signature -> 403 FILE_LINK_INVALID
        String tamperedSigUrl = link.url().substring(0, link.url().length() - 1)
            + (link.url().endsWith("0") ? "1" : "0");
        mockMvc.perform(get(tamperedSigUrl)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + fullToken))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FILE_LINK_INVALID"));

        // I5: no token -> 401 UNAUTHENTICATED
        mockMvc.perform(get(link.url()))
            .andExpect(status().isUnauthorized())
            .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

        // I6: WS-stage token without account.file.view -> 403 FORBIDDEN
        String wsToken = accessTokenCodec.encode(
            TokenStage.WS, staff.getId(), "files.u", "Files User", null, null).token();
        mockMvc.perform(get(link.url())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + wsToken))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN"));

        // I3: clock advances +6 minutes -> 403 FILE_LINK_EXPIRED
        mutableClock.advance(Duration.ofMinutes(6));
        mockMvc.perform(get(link.url())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + fullToken))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FILE_LINK_EXPIRED"));

        // I4: fresh valid link for deleted key -> 404 NOT_FOUND
        SecurityContextHolder.getContext().setAuthentication(
            AccessAuthentications.from(
                new AccessClaims(staff.getId(), LoanType.BUSINESS, Set.of(1L), ImplicitGrants.forStage(TokenStage.FULL)),
                "files.u",
                "Files User"
            ));
        FileViewLink secondLink;
        try {
            secondLink = fileLinks.issue(new FileRef(
                "sn_business", "customer_file", 42L, stored.key(), "pan-card.pdf", "application/pdf"));
        } finally {
            SecurityContextHolder.clearContext();
        }
        fileStore.delete(stored.key());
        mockMvc.perform(get(secondLink.url())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + fullToken))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    private User createStaff(String username) {
        JobActor.set(SystemUser.ID);
        UserLogin ul = new UserLogin();
        ul.setUsername(username);
        ul.setEmail(username + "@shreenidhi.local");
        ul.setPhone("9876543210");
        ul.setPasswordHash(passwordEncoder.encode("Tulip2026river"));
        ul.setMustResetPassword(false);
        ul.setActive(true);
        ul = userLoginRepository.save(ul);

        User u = new User();
        u.setLoginId(ul.getId());
        u.setFirstName("Files");
        u.setLastName("User");
        u.setActive(true);
        return userRepository.save(u);
    }
}
