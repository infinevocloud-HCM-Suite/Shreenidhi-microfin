package com.shreenidhi.microfin.core.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.common.security.JobActor;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.core.identity.domain.Role;
import com.shreenidhi.microfin.core.identity.domain.RoleRepository;
import com.shreenidhi.microfin.core.identity.domain.User;
import com.shreenidhi.microfin.core.identity.domain.UserLogin;
import com.shreenidhi.microfin.core.identity.domain.UserLoginRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRepository;
import com.shreenidhi.microfin.core.identity.domain.UserRoleRepository;
import com.shreenidhi.microfin_auth_fixtures.MissingSecretStartupApp;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.mysql.MySQLContainer;

/** Integration tests for {@link FirstAdminBootstrap} (I18) and missing {@code APP_JWT_SECRET} (I20). */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class FirstAdminBootstrapIntegrationTest {

    private static final String TEST_SECRET = generateSecret();
    private static final String BOOTSTRAP_PASS = "Cedar2026admin";

    private static String generateSecret() {
        byte[] bytes = new byte[48];
        new SecureRandom().nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }

    @DynamicPropertySource
    static void registerJwtSecret(DynamicPropertyRegistry registry) {
        registry.add("app.auth.token.secret", () -> TEST_SECRET);
    }

    @Autowired MySQLContainer mysqlContainer;
    @Autowired FirstAdminBootstrap bootstrap;
    @Autowired AuthProperties authProperties;
    @Autowired UserLoginRepository userLoginRepository;
    @Autowired UserRepository userRepository;
    @Autowired UserRoleRepository userRoleRepository;
    @Autowired RoleRepository roleRepository;
    @Autowired PasswordEncoder passwordEncoder;

    private ListAppender<ILoggingEvent> logAppender;
    private Logger bootstrapLogger;

    @BeforeEach
    void setUp() {
        cleanUsers();
        resetBootstrapProperties();
        bootstrapLogger = (Logger) LoggerFactory.getLogger(FirstAdminBootstrap.class);
        logAppender = new ListAppender<>();
        logAppender.start();
        bootstrapLogger.addAppender(logAppender);
    }

    @AfterEach
    void tearDown() {
        if (bootstrapLogger != null && logAppender != null) {
            bootstrapLogger.detachAppender(logAppender);
        }
        resetBootstrapProperties();
        cleanUsers();
    }

    private void resetBootstrapProperties() {
        authProperties.getBootstrapAdmin().setUsername("");
        authProperties.getBootstrapAdmin().setEmail("");
        authProperties.getBootstrapAdmin().setName("Administrator");
        authProperties.getBootstrapAdmin().setPassword("");
    }

    private void cleanUsers() {
        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        jdbc.update("DELETE FROM sn_core.user_branch");
        jdbc.update("DELETE FROM sn_core.user_role");
        jdbc.update("DELETE FROM sn_core.users WHERE id > 1");
        jdbc.update("DELETE FROM sn_core.user_login WHERE id > 1");
        jdbc.update("DELETE FROM sn_core.audit_log");
    }

    @Test
    void bootstrapsAdminOnceChecksWeakPasswordAndLogsWarnWhenBlank() throws Exception {
        // Blank settings -> no user created, WARN logged
        bootstrap.run(null);
        assertThat(userLoginRepository.findAll()).extracting(UserLogin::getId).containsExactly(1L);
        assertThat(logAppender.list).anySatisfy(ev -> {
            assertThat(ev.getLevel()).isEqualTo(Level.WARN);
            assertThat(ev.getFormattedMessage()).contains("nobody can log in");
        });

        // Weak password -> throws naming PASSWORD_LENGTH without leaking password
        authProperties.getBootstrapAdmin().setUsername("first.admin");
        authProperties.getBootstrapAdmin().setPassword("short");
        assertThatThrownBy(() -> bootstrap.run(null))
            .isInstanceOf(IllegalStateException.class)
            .hasMessageContaining(PasswordPolicy.CODE_LENGTH)
            .hasMessageNotContaining("short");

        // Valid bootstrap -> creates login, user, system roles, audit row
        logAppender.list.clear();
        authProperties.getBootstrapAdmin().setEmail("admin@example.test");
        authProperties.getBootstrapAdmin().setName("Chief Admin");
        authProperties.getBootstrapAdmin().setPassword(BOOTSTRAP_PASS);
        bootstrap.run(null);

        UserLogin createdLogin = userLoginRepository.findByUsername("first.admin").orElseThrow();
        assertThat(createdLogin.isMustResetPassword()).isTrue();
        assertThat(userRoleRepository.existsActiveSystemAdmin()).isTrue();

        JdbcTemplate jdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        List<Map<String, Object>> audits = jdbc.queryForList(
            "SELECT action, reason FROM sn_core.audit_log WHERE table_name = 'users'");
        assertThat(audits).hasSize(1);
        assertThat(audits.getFirst().get("action")).isEqualTo("INSERT");
        assertThat(audits.getFirst().get("reason")).isEqualTo("first admin from environment");

        // Second run -> skips with INFO "administrator present"
        logAppender.list.clear();
        bootstrap.run(null);
        assertThat(userLoginRepository.findAll()).hasSize(2); // system + first.admin
        assertThat(logAppender.list).anySatisfy(ev -> {
            assertThat(ev.getLevel()).isEqualTo(Level.INFO);
            assertThat(ev.getFormattedMessage()).contains("administrator present");
        });

        for (ILoggingEvent ev : logAppender.list) {
            assertThat(ev.getFormattedMessage()).doesNotContain(BOOTSTRAP_PASS);
        }
    }

    @Test
    void skipsBootstrapWithWarnWhenUsernameOrEmailAlreadyTaken() throws Exception {
        JobActor.set(SystemUser.ID);
        try {
            UserLogin existingLogin = new UserLogin();
            existingLogin.setUsername("taken.user");
            existingLogin.setEmail("taken@example.test");
            existingLogin.setPasswordHash(passwordEncoder.encode(BOOTSTRAP_PASS));
            existingLogin.setMustResetPassword(false);
            existingLogin.setActive(true);
            existingLogin = userLoginRepository.save(existingLogin);

            User existingUser = new User();
            existingUser.setLoginId(existingLogin.getId());
            existingUser.setFirstName("Existing");
            existingUser.setActive(true);
            userRepository.save(existingUser);
        } finally {
            JobActor.clear();
        }

        // Verify no active system admin exists yet (existing user has no ADMIN role)
        Role adminRole = roleRepository.findByCode("ADMIN").orElseThrow();
        assertThat(adminRole.isSystemRole()).isTrue();
        assertThat(userRoleRepository.existsActiveSystemAdmin()).isFalse();

        authProperties.getBootstrapAdmin().setUsername("taken.user");
        authProperties.getBootstrapAdmin().setEmail("fresh@example.test");
        authProperties.getBootstrapAdmin().setPassword(BOOTSTRAP_PASS);
        bootstrap.run(null);

        assertThat(logAppender.list).anySatisfy(ev -> {
            assertThat(ev.getLevel()).isEqualTo(Level.WARN);
            assertThat(ev.getFormattedMessage()).contains("taken.user").contains("already taken");
        });
        assertThat(userRoleRepository.existsActiveSystemAdmin()).isFalse();
        assertThat(userLoginRepository.findByEmail("fresh@example.test")).isEmpty();

        // Also check email collision with a different username
        logAppender.list.clear();
        authProperties.getBootstrapAdmin().setUsername("other.admin");
        authProperties.getBootstrapAdmin().setEmail("taken@example.test");
        bootstrap.run(null);

        assertThat(logAppender.list).anySatisfy(ev -> {
            assertThat(ev.getLevel()).isEqualTo(Level.WARN);
            assertThat(ev.getFormattedMessage()).contains("other.admin").contains("already taken");
        });
        assertThat(userLoginRepository.findByUsername("other.admin")).isEmpty();
        for (ILoggingEvent ev : logAppender.list) {
            assertThat(ev.getFormattedMessage()).doesNotContain("taken@example.test").doesNotContain(BOOTSTRAP_PASS);
        }
    }

    @Test
    void contextFailsWithoutAppJwtSecret() {
        // I20: Startup without APP_JWT_SECRET fails with message naming app.auth.token.secret
        assertThatThrownBy(() -> new SpringApplicationBuilder(MissingSecretStartupApp.class)
            .profiles("test")
            .web(WebApplicationType.NONE)
            .properties("test.require-explicit-jwt-secret=true", "app.auth.token.secret=")
            .run())
            .hasStackTraceContaining("app.auth.token.secret");
    }

    @Test
    void suppressesOnlyDuplicateKeyErrorsAndRethrowsOtherDataIntegrityErrors() {
        DataIntegrityViolationException dupEx = new DataIntegrityViolationException(
            "duplicate",
            new SQLIntegrityConstraintViolationException("Duplicate entry 'admin' for key 'uk_user_login_username'", "23000", 1062));
        assertThat(FirstAdminBootstrap.isDuplicateKeyError(dupEx)).isTrue();

        DataIntegrityViolationException notNullEx = new DataIntegrityViolationException(
            "not null",
            new SQLIntegrityConstraintViolationException("Column 'first_name' cannot be null", "23000", 1048));
        assertThat(FirstAdminBootstrap.isDuplicateKeyError(notNullEx)).isFalse();

        DataIntegrityViolationException genericSqlEx = new DataIntegrityViolationException(
            "data truncation",
            new SQLException("Data too long", "22001", 1406));
        assertThat(FirstAdminBootstrap.isDuplicateKeyError(genericSqlEx)).isFalse();
    }
}
