package com.shreenidhi.microfin.core.identity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.common.LoanType;
import com.shreenidhi.microfin.common.security.AccessAuthentications;
import com.shreenidhi.microfin.common.security.AccessClaims;
import com.shreenidhi.microfin.common.security.DataScope;
import com.shreenidhi.microfin.common.security.PermissionCatalogueScanner;
import com.shreenidhi.microfin.common.security.PermissionCatalogueScanner.PermissionSpec;
import com.shreenidhi.microfin.common.security.PermissionKind;
import com.shreenidhi.microfin.common.security.PublicEndpoints;
import com.shreenidhi.microfin.common.security.SystemUser;
import com.shreenidhi.microfin.common.security.WithCurrentUser;
import java.net.URL;
import java.security.CodeSource;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.testcontainers.mysql.MySQLContainer;

/**
 * Generic endpoint security tests (I4 401, I5 403, I6 allowed) and {@code GET /api/permissions} tree test (I7).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class EndpointSecurityTest {

    private static final Pattern QUOTED_CODE = Pattern.compile("'([^']+)'");

    @Autowired
    MockMvc mockMvc;

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping handlerMapping;

    @Autowired
    MySQLContainer mysqlContainer;

    @BeforeEach
    @AfterEach
    void cleanSyntheticPermissions() {
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        migrateJdbc.update("DELETE FROM sn_core.permission WHERE code LIKE 'test.%'");
    }

    @Test
    void everyMainEndpointEnforces401And403AndAllowsAuthorizedUser() throws Exception {
        Set<String> allCodes = PermissionCatalogueScanner.scanMainPackage("com.shreenidhi.microfin").stream()
            .map(PermissionSpec::code)
            .collect(Collectors.toSet());

        List<Map.Entry<RequestMappingInfo, HandlerMethod>> mainMappings =
            handlerMapping.getHandlerMethods().entrySet().stream()
                .filter(e -> e.getValue().getBeanType().getPackageName().startsWith("com.shreenidhi.microfin"))
                .filter(e -> !isTestClass(e.getValue().getBeanType()))
                .toList();

        assertThat(mainMappings).isNotEmpty();

        // A BUTTON code without its own scope (scopeApplies = false) borrows its parent's data scope in the service
        // (e.g. loan.account.export resolves the loan.account.view scope, T-21 rule 3), so the allowed user also holds
        // that parent; the denied user is unchanged (every code except the annotated ones).
        Map<String, String> scopeParentOf = PermissionCatalogueScanner.scanMainPackage("com.shreenidhi.microfin").stream()
            .filter(spec -> spec.kind() == PermissionKind.BUTTON && !spec.scopeApplies() && !spec.parent().isEmpty())
            .collect(Collectors.toMap(PermissionSpec::code, PermissionSpec::parent));

        for (var entry : mainMappings) {
            RequestMappingInfo info = entry.getKey();
            HandlerMethod hm = entry.getValue();
            Set<String> handlerCodes = extractHandlerCodes(hm);
            Set<String> allowedCodes = new LinkedHashSet<>(handlerCodes);
            for (String code : handlerCodes) {
                if (scopeParentOf.containsKey(code)) {
                    allowedCodes.add(scopeParentOf.get(code));
                }
            }

            for (String pattern : info.getPatternValues()) {
                if (PublicEndpoints.PATHS.contains(pattern)) {
                    continue;
                }
                String path = pattern.replaceAll("\\{[^}]+\\}", "1");
                Set<RequestMethod> methods = info.getMethodsCondition().getMethods().isEmpty()
                    ? Set.of(RequestMethod.GET)
                    : info.getMethodsCondition().getMethods();

                for (RequestMethod method : methods) {
                    // I4: anonymous -> 401 UNAUTHENTICATED
                    mockMvc.perform(buildRequest(method, path))
                        .andExpect(status().isUnauthorized())
                        .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));

                    // I5: authenticated holding EVERY other catalogue code -> 403 FORBIDDEN
                    Map<String, DataScope> withoutHandlerCodes = new LinkedHashMap<>();
                    for (String code : allCodes) {
                        if (!handlerCodes.contains(code)) {
                            withoutHandlerCodes.put(code, DataScope.ALL);
                        }
                    }
                    Authentication deniedAuth = AccessAuthentications.from(
                        new AccessClaims(99L, LoanType.BUSINESS, Set.of(1L), withoutHandlerCodes),
                        "denied", "Denied User");
                    mockMvc.perform(buildRequest(method, path).with(authentication(deniedAuth)))
                        .andExpect(status().isForbidden())
                        .andExpect(jsonPath("$.code").value("FORBIDDEN"));

                    // I6: authenticated holding handler codes (+ scope parent of a scopeless BUTTON) -> neither 401 nor 403
                    Map<String, DataScope> withHandlerCodes = new LinkedHashMap<>();
                    for (String code : allowedCodes) {
                        withHandlerCodes.put(code, DataScope.ALL);
                    }
                    Authentication allowedAuth = AccessAuthentications.from(
                        new AccessClaims(99L, LoanType.BUSINESS, Set.of(1L), withHandlerCodes),
                        "allowed", "Allowed User");
                    MvcResult allowedRes = mockMvc.perform(buildRequest(method, path).with(authentication(allowedAuth)))
                        .andReturn();
                    int status = allowedRes.getResponse().getStatus();
                    assertThat(status).isNotEqualTo(401);
                    if (status == 403) {
                        String body = allowedRes.getResponse().getContentAsString();
                        if ("/api/files/view".equals(path)) {
                            // Unsigned request passes @PreAuthorize and stops at signed-link verification (T-25 rule 10).
                            assertThat(body).contains("\"code\":\"FILE_LINK_INVALID\"");
                        } else {
                            // Only the system-role lock on seeded ADMIN (id=1) may answer 403 after @PreAuthorize passes (T-24 rule 7).
                            assertThat(body).contains("\"code\":\"SYSTEM_ROLE_LOCKED\"");
                        }
                    }
                }
            }
        }
    }

    @Test
    @WithCurrentUser(id = 7, actions = {CorePermissions.PERMISSION_VIEW})
    void getPermissionsReturnsSortedRootAndChildTree() throws Exception {
        JdbcTemplate migrateJdbc = TestcontainersConfiguration.migrateJdbcTemplate(mysqlContainer);
        Long parentId = migrateJdbc.queryForObject(
            "SELECT id FROM sn_core.permission WHERE code = 'permission.view'", Long.class);
        migrateJdbc.update(
            """
            INSERT INTO sn_core.permission (code, kind, parent_id, label, loan_type, sort_order, scope_applies, created_at, created_by)
            VALUES ('test.child_a', 'BUTTON', ?, 'Child A', 'BOTH', 30, 0, NOW(3), ?),
                   ('test.child_z', 'BUTTON', ?, 'Child Z', 'BOTH', 10, 0, NOW(3), ?),
                   ('test.child_m', 'BUTTON', ?, 'Child M', 'BOTH', 10, 0, NOW(3), ?)
            """,
            parentId, SystemUser.ID, parentId, SystemUser.ID, parentId, SystemUser.ID);

        mockMvc.perform(get("/api/permissions"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].code").value("home.view"))
            .andExpect(jsonPath("$[?(@.code=='role.view')].children[0].code").value("permission.view"))
            // sort_order first (z and m at 10 before a at 30), then code as the tie-break (m before z)
            .andExpect(jsonPath("$[?(@.code=='role.view')].children[0].children[0].code").value("test.child_m"))
            .andExpect(jsonPath("$[?(@.code=='role.view')].children[0].children[1].code").value("test.child_z"))
            .andExpect(jsonPath("$[?(@.code=='role.view')].children[0].children[2].code").value("test.child_a"));
    }

    private static MockHttpServletRequestBuilder buildRequest(RequestMethod method, String path) {
        MockHttpServletRequestBuilder builder = request(HttpMethod.valueOf(method.name()), path);
        if (method == RequestMethod.POST || method == RequestMethod.PUT || method == RequestMethod.PATCH) {
            builder.contentType(MediaType.APPLICATION_JSON).content("{}");
        }
        return builder;
    }

    private static Set<String> extractHandlerCodes(HandlerMethod hm) {
        PreAuthorize ann = hm.getMethodAnnotation(PreAuthorize.class);
        if (ann == null) {
            ann = hm.getBeanType().getAnnotation(PreAuthorize.class);
        }
        Set<String> codes = new LinkedHashSet<>();
        if (ann != null) {
            Matcher m = QUOTED_CODE.matcher(ann.value());
            while (m.find()) {
                codes.add(m.group(1));
            }
        }
        return codes;
    }

    private static boolean isTestClass(Class<?> clazz) {
        CodeSource source = clazz.getProtectionDomain().getCodeSource();
        if (source == null || source.getLocation() == null) {
            return false;
        }
        URL loc = source.getLocation();
        String path = loc.getPath();
        return path.endsWith("/test-classes/") || path.endsWith("/test-classes")
            || path.endsWith("\\test-classes\\") || path.endsWith("\\test-classes");
    }
}

