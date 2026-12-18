package com.shreenidhi.microfin.common.files;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.security.token.AccessTokenCodec;
import com.shreenidhi.microfin.common.security.token.ImplicitGrants;
import com.shreenidhi.microfin.common.security.token.SessionGuard;
import com.shreenidhi.microfin.common.security.token.TokenStage;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserLogin;
import com.shreenidhi.microfin.core.identity.domain.UserLoginRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Verifies Spring multipart limits reject a 20 MB upload with {@code 413 FILE_TOO_LARGE} problem details
 * through {@code ApiExceptionHandler} against real embedded Tomcat + Testcontainers MySQL (T-25 I12).
 */
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "spring.datasource.hikari.maximum-pool-size=2"
)
@Import({TestcontainersConfiguration.class, FileUploadMultipartIntegrationTest.TestUploadControllerConfig.class})
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class FileUploadMultipartIntegrationTest {

    @TestConfiguration(proxyBeanMethods = false)
    static class TestUploadControllerConfig {

        @RestController
        @RequestMapping("/api/test")
        static class TestMultipartUploadController {

            private final FileUploadService fileUploadService;

            TestMultipartUploadController(FileUploadService fileUploadService) {
                this.fileUploadService = fileUploadService;
            }

            @PostMapping("/t25-upload")
            @PreAuthorize("hasAuthority('home.view')")
            UploadedFile upload(@RequestParam("file") MultipartFile file) {
                return fileUploadService.store(FileCategory.CUSTOMER_DOCUMENT, file);
            }
        }
    }

    @LocalServerPort int port;
    @Autowired MySQLContainer mysqlContainer;
    @Autowired UserLoginRepository userLoginRepository;
    @Autowired UserRepository userRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired AccessTokenCodec accessTokenCodec;
    @Autowired SessionGuard sessionGuard;
    @Autowired ObjectMapper objectMapper;

    private User staff;

    @BeforeEach
    void setUp() {
        cleanFixtures();
        JobActor.set(SystemUser.ID);

        UserLogin ul = new UserLogin();
        ul.setUsername("upload.i12");
        ul.setEmail("upload.i12@shreenidhi.local");
        ul.setPhone("9876543212");
        ul.setPasswordHash(passwordEncoder.encode("Tulip2026river"));
        ul.setMustResetPassword(false);
        ul.setActive(true);
        ul = userLoginRepository.save(ul);

        User u = new User();
        u.setLoginId(ul.getId());
        u.setFirstName("Upload");
        u.setLastName("User");
        u.setActive(true);
        staff = userRepository.save(u);
        sessionGuard.evict(staff.getId());
    }

    @AfterEach
    void tearDown() {
        if (staff != null) {
            sessionGuard.evict(staff.getId());
        }
        JobActor.clear();
        cleanFixtures();
    }

    private void cleanFixtures() {
        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        jdbc.update("DELETE FROM sn_core.refresh_token");
        jdbc.update("DELETE FROM sn_core.user_branch");
        jdbc.update("DELETE FROM sn_core.user_role");
        jdbc.update("DELETE FROM sn_core.users WHERE id > 1");
        jdbc.update("DELETE FROM sn_core.user_login WHERE id > 1");
    }

    @Test
    void returns413FileTooLargeProblemDetailsWhenMultipartExceeds15Mb() throws Exception {
        Map<String, DataScope> grants = new LinkedHashMap<>(ImplicitGrants.forStage(TokenStage.FULL));
        grants.put("home.view", DataScope.ALL);
        String token = accessTokenCodec.encode(
            TokenStage.FULL,
            staff.getId(),
            "upload.i12",
            "Upload User",
            new AccessClaims(staff.getId(), LoanType.BUSINESS, Set.of(1L), grants),
            null
        ).token();

        String boundary = "----ShreenidhiT25Boundary";
        byte[] prefix = ("--" + boundary + "\r\n"
            + "Content-Disposition: form-data; name=\"file\"; filename=\"oversize.jpg\"\r\n"
            + "Content-Type: image/jpeg\r\n\r\n").getBytes(StandardCharsets.US_ASCII);
        byte[] payload = new byte[20 * 1024 * 1024];
        payload[0] = (byte) 0xFF;
        payload[1] = (byte) 0xD8;
        payload[2] = (byte) 0xFF;
        byte[] suffix = ("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.US_ASCII);

        ByteArrayOutputStream body = new ByteArrayOutputStream(prefix.length + payload.length + suffix.length);
        body.write(prefix);
        body.write(payload);
        body.write(suffix);

        HttpRequest request = HttpRequest.newBuilder()
            .uri(URI.create("http://localhost:" + port + "/api/test/t25-upload"))
            .header("Authorization", "Bearer " + token)
            .header("Content-Type", "multipart/form-data; boundary=" + boundary)
            .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()))
            .build();

        HttpResponse<String> response = HttpClient.newHttpClient()
            .send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

        assertThat(response.statusCode()).isEqualTo(413);
        JsonNode problem = objectMapper.readTree(response.body());
        assertThat(problem.get("code").asText()).isEqualTo("FILE_TOO_LARGE");
        assertThat(problem.get("status").asInt()).isEqualTo(413);
    }
}
