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
import com.shreenidhi.microfin.common.files.LinkSignature;
import com.shreenidhi.microfin.common.files.StoredFile;
import com.shreenidhi.microfin.common.security.AccessAuthentications;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.security.token.AccessTokenCodec;
import com.shreenidhi.microfin.common.security.token.ImplicitGrants;
import com.shreenidhi.microfin.common.security.token.SessionGuard;
import com.shreenidhi.microfin.common.security.token.TokenStage;
import com.shreenidhi.microfin.core.audit.domain.AuditAction;
import com.shreenidhi.microfin.core.audit.domain.AuditLog;
import com.shreenidhi.microfin.core.audit.domain.AuditLogRepository;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserLogin;
import com.shreenidhi.microfin.core.identity.domain.UserLoginRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.util.UriComponentsBuilder;
import org.testcontainers.mysql.MySQLContainer;

/**
 * Integration tests for {@link FileLinks} and {@code GET /api/files/view} against Testcontainers MySQL
 * (T-25 I1–I6). Reuses the shared base test context so no extra Hikari connection pool is created.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class FileViewAndLinksIntegrationTest {

    private static final byte[] SAMPLE_PDF = "%PDF-1.7\n1 0 obj\n%%EOF\n".getBytes(StandardCharsets.US_ASCII);

    @Autowired MockMvc mockMvc;
    @Autowired MySQLContainer mysqlContainer;
    @Autowired Clock clock;
    @Autowired LinkSignature linkSignature;
    @Autowired FileStore fileStore;
    @Autowired FileLinks fileLinks;
    @Autowired AuditLogRepository auditLogRepository;
    @Autowired UserLoginRepository userLoginRepository;
    @Autowired UserRepository userRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired AccessTokenCodec accessTokenCodec;
    @Autowired SessionGuard sessionGuard;
    @Autowired org.springframework.context.ApplicationContext applicationContext;

    private final List<String> createdKeys = new ArrayList<>();
    private final List<Long> createdUserIds = new ArrayList<>();

    @BeforeEach
    void setUp() {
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
        for (Long userId : createdUserIds) {
            sessionGuard.evict(userId);
        }
        createdUserIds.clear();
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
    void i1IssueWritesFileViewAuditAndServesSignedUrlWithRule11Headers() throws Exception {
        User staff = createStaff("files.i1");
        StoredFile stored = storeSamplePdf();
        String fullToken = fullTokenFor(staff);
        FileViewLink link = issueLinkAs(staff, stored.key());

        MvcResult asyncResult = mockMvc.perform(get(URI.create(link.url()))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + fullToken))
            .andExpect(request().asyncStarted())
            .andReturn();

        MvcResult served = mockMvc.perform(asyncDispatch(asyncResult))
            .andExpect(status().isOk())
            .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "application/pdf"))
            .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, "inline"))
            .andExpect(header().string("X-Content-Type-Options", "nosniff"))
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
            .andExpect(header().longValue(HttpHeaders.CONTENT_LENGTH, SAMPLE_PDF.length))
            .andReturn();
        assertThat(served.getResponse().getContentAsByteArray()).isEqualTo(SAMPLE_PDF);

        List<AuditLog> audits = auditLogRepository.findAll();
        assertThat(audits).hasSize(1);
        AuditLog audit = audits.getFirst();
        assertThat(audit.getAction()).isEqualTo(AuditAction.FILE_VIEW);
        assertThat(audit.getSchemaName()).isEqualTo("sn_business");
        assertThat(audit.getTableName()).isEqualTo("customer_file");
        assertThat(audit.getRowId()).isEqualTo(42L);
        assertThat(audit.getUserId()).isEqualTo(staff.getId());
    }

    @Test
    void i2TamperedSignatureOrNonNumericExpReturns403FileLinkInvalid() throws Exception {
        User staff = createStaff("files.i2");
        StoredFile stored = storeSamplePdf();
        String fullToken = fullTokenFor(staff);
        FileViewLink link = issueLinkAs(staff, stored.key());

        String tamperedSigUrl = link.url().substring(0, link.url().length() - 1)
            + (link.url().endsWith("0") ? "1" : "0");
        mockMvc.perform(get(URI.create(tamperedSigUrl))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + fullToken))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FILE_LINK_INVALID"));

        URI nonNumericExpUri = UriComponentsBuilder.fromPath("/api/files/view")
            .queryParam("key", stored.key())
            .queryParam("exp", "not-a-number")
            .queryParam("sig", "deadbeef")
            .build()
            .encode()
            .toUri();
        mockMvc.perform(get(nonNumericExpUri)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + fullToken))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FILE_LINK_INVALID"));
    }

    @Test
    void i3ExpiredLinkReturns403FileLinkExpired() throws Exception {
        User staff = createStaff("files.i3");
        StoredFile stored = storeSamplePdf();
        String fullToken = fullTokenFor(staff);

        long expiredExp = clock.instant().minus(Duration.ofMinutes(6)).getEpochSecond();
        String sig = linkSignature.sign(stored.key(), expiredExp, staff.getId());
        URI expiredUri = UriComponentsBuilder.fromPath("/api/files/view")
            .queryParam("key", stored.key())
            .queryParam("exp", expiredExp)
            .queryParam("sig", sig)
            .build()
            .encode()
            .toUri();

        mockMvc.perform(get(expiredUri)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + fullToken))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FILE_LINK_EXPIRED"));
    }

    @Test
    void i3bIssuedLinkLivesFiveMinutesAndExpiresAtMatchesTheSignedExp() {
        User staff = createStaff("files.i3b");
        StoredFile stored = storeSamplePdf();

        long before = clock.instant().getEpochSecond();
        FileViewLink link = issueLinkAs(staff, stored.key());
        long after = clock.instant().getEpochSecond();

        long exp = Long.parseLong(UriComponentsBuilder.fromUriString(link.url()).build()
            .getQueryParams().getFirst("exp"));
        // Rule 9: links live 5 minutes (app.files.view-ttl default PT5M).
        assertThat(exp).isBetween(before + 300, after + 300);
        assertThat(link.expiresAt().toEpochSecond()).isBetween(exp - 1, exp + 1);
    }

    @Test
    void i3cLinkIssuedToOneUserIsRejectedForAnotherUser() throws Exception {
        User owner = createStaff("files.i3c.a");
        User other = createStaff("files.i3c.b");
        StoredFile stored = storeSamplePdf();
        FileViewLink link = issueLinkAs(owner, stored.key());

        mockMvc.perform(get(URI.create(link.url()))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + fullTokenFor(other)))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FILE_LINK_INVALID"));
    }

    @Test
    void i4bValidlySignedKeyWithDisallowedExtensionReturns404() throws Exception {
        User staff = createStaff("files.i4b");
        String fullToken = fullTokenFor(staff);
        String key = "customer_document/2026/12/123e4567-e89b-12d3-a456-426614174000.txt";
        long exp = clock.instant().plus(Duration.ofMinutes(5)).getEpochSecond();
        URI uri = UriComponentsBuilder.fromPath("/api/files/view")
            .queryParam("key", key)
            .queryParam("exp", exp)
            .queryParam("sig", linkSignature.sign(key, exp, staff.getId()))
            .build()
            .encode()
            .toUri();

        // Rule 10: only .jpg/.png/.pdf are served, even with a valid signature.
        mockMvc.perform(get(uri).header(HttpHeaders.AUTHORIZATION, "Bearer " + fullToken))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void i4DeletedKeyReturns404NotFound() throws Exception {
        User staff = createStaff("files.i4");
        StoredFile stored = storeSamplePdf();
        String fullToken = fullTokenFor(staff);
        FileViewLink link = issueLinkAs(staff, stored.key());

        fileStore.delete(stored.key());

        mockMvc.perform(get(URI.create(link.url()))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + fullToken))
            .andExpect(status().isNotFound())
            .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    @Test
    void i5MissingTokenReturns401Unauthenticated() throws Exception {
        User staff = createStaff("files.i5");
        StoredFile stored = storeSamplePdf();
        FileViewLink link = issueLinkAs(staff, stored.key());

        System.out.println("DIAG_I5 staffId=" + staff.getId()
            + " strategy=" + SecurityContextHolder.getContextHolderStrategy().getClass().getName()
            + " sch=" + SecurityContextHolder.getContext().getAuthentication()
            + " tsch=" + org.springframework.security.test.context.TestSecurityContextHolder.getContext().getAuthentication());

        MvcResult res = mockMvc.perform(get(URI.create(link.url())))
            .andReturn();
        System.out.println("DIAG_I5 status=" + res.getResponse().getStatus()
            + " reqAttrs=" + java.util.Collections.list(res.getRequest().getAttributeNames())
            + " schAfter=" + SecurityContextHolder.getContext().getAuthentication()
            + " tschAfter=" + org.springframework.security.test.context.TestSecurityContextHolder.getContext().getAuthentication());
        for (String name : java.util.Collections.list(res.getRequest().getAttributeNames())) {
            if (name.toLowerCase(java.util.Locale.ROOT).contains("security")) {
                System.out.println("DIAG_I5 attr " + name + "=" + res.getRequest().getAttribute(name));
            }
        }

        assertThat(res.getResponse().getStatus()).isEqualTo(401);
        assertThat(res.getResponse().getContentAsString()).contains("UNAUTHENTICATED");
    }

    @Test
    void i6WsStageTokenWithoutAccountFileViewReturns403Forbidden() throws Exception {
        User staff = createStaff("files.i6");
        StoredFile stored = storeSamplePdf();
        FileViewLink link = issueLinkAs(staff, stored.key());

        String wsToken = accessTokenCodec.encode(
            TokenStage.WS, staff.getId(), "files.i6", "Files User", null, null).token();
        mockMvc.perform(get(URI.create(link.url()))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + wsToken))
            .andExpect(status().isForbidden())
            .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void devSharedKitControllerIsNotLoadedOutsideTheDevProfile() throws Exception {
        assertThat(applicationContext.getBeansOfType(
            com.shreenidhi.microfin.core.files.api.DevSharedKitController.class)).isEmpty();

        User staff = createStaff("files.dev");
        mockMvc.perform(get("/api/dev/links/1")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + fullTokenFor(staff)))
            .andExpect(status().isNotFound());
    }

    private StoredFile storeSamplePdf() {
        StoredFile stored = fileStore.put(
            FileCategory.CUSTOMER_DOCUMENT,
            "pan-card.pdf",
            "application/pdf",
            new ByteArrayInputStream(SAMPLE_PDF),
            SAMPLE_PDF.length
        );
        createdKeys.add(stored.key());
        return stored;
    }

    private String fullTokenFor(User staff) {
        return accessTokenCodec.encode(
            TokenStage.FULL,
            staff.getId(),
            "files.u",
            "Files User",
            new AccessClaims(staff.getId(), LoanType.BUSINESS, Set.of(1L), ImplicitGrants.forStage(TokenStage.FULL)),
            null
        ).token();
    }

    private FileViewLink issueLinkAs(User staff, String key) {
        SecurityContextHolder.getContext().setAuthentication(
            AccessAuthentications.from(
                new AccessClaims(staff.getId(), LoanType.BUSINESS, Set.of(1L), ImplicitGrants.forStage(TokenStage.FULL)),
                "files.u",
                "Files User"
            ));
        try {
            return fileLinks.issue(new FileRef(
                "sn_business", "customer_file", 42L, key, "pan-card.pdf", "application/pdf"));
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    private User createStaff(String username) {
        JobActor.set(SystemUser.ID);
        UserLogin ul = new UserLogin();
        ul.setUsername(username);
        ul.setEmail(username + "@shreenidhi.local");
        ul.setPhone("98765" + String.format("%05d", Math.floorMod(username.hashCode(), 100_000)));
        ul.setPasswordHash(passwordEncoder.encode("Tulip2026river"));
        ul.setMustResetPassword(false);
        ul.setActive(true);
        ul = userLoginRepository.save(ul);

        User u = new User();
        u.setLoginId(ul.getId());
        u.setFirstName("Files");
        u.setLastName("User");
        u.setActive(true);
        u = userRepository.save(u);
        createdUserIds.add(u.getId());
        sessionGuard.evict(u.getId());
        return u;
    }
}
