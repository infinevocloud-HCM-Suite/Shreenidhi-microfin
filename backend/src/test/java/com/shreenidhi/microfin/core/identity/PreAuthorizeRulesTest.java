package com.shreenidhi.microfin.core.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import com.shreenidhi.microfin.common.security.PermissionCatalogueScanner;
import com.shreenidhi.microfin.common.security.PermissionCatalogueScanner.PermissionSpec;
import com.shreenidhi.microfin.common.security.PublicEndpoints;
import java.net.URL;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Verifies every {@code src/main} controller handler declares {@code @PreAuthorize} using only
 * {@code hasAuthority} / {@code hasAnyAuthority} with codes present in the permission catalogue (I3).
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class PreAuthorizeRulesTest {

    private static final Pattern HAS_AUTHORITY = Pattern.compile(
        "^hasAuthority\\('([a-z][a-z0-9_]*(?:\\.[a-z][a-z0-9_]*)+)'\\)$");
    private static final Pattern HAS_ANY_AUTHORITY = Pattern.compile(
        "^hasAnyAuthority\\((?:'[a-z][a-z0-9_]*(?:\\.[a-z][a-z0-9_]*)+'\\s*,\\s*)*'[a-z][a-z0-9_]*(?:\\.[a-z][a-z0-9_]*)+'\\)$");
    private static final Pattern QUOTED_CODE = Pattern.compile("'([^']+)'");

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping handlerMapping;

    @Test
    void everyMainHandlerHasValidActionPreAuthorizeInCatalogue() {
        Set<String> catalogueCodes = PermissionCatalogueScanner.scanMainPackage("com.shreenidhi.microfin").stream()
            .map(PermissionSpec::code)
            .collect(Collectors.toSet());

        List<HandlerMethod> mainHandlers = handlerMapping.getHandlerMethods().entrySet().stream()
            .filter(e -> e.getValue().getBeanType().getPackageName().startsWith("com.shreenidhi.microfin"))
            .filter(e -> !isTestClass(e.getValue().getBeanType()))
            .filter(e -> !e.getKey().getPatternValues().stream().allMatch(PublicEndpoints.PATHS::contains))
            .map(java.util.Map.Entry::getValue)
            .toList();

        assertThat(mainHandlers).isNotEmpty();

        for (HandlerMethod hm : mainHandlers) {
            PreAuthorize ann = hm.getMethodAnnotation(PreAuthorize.class);
            if (ann == null) {
                ann = hm.getBeanType().getAnnotation(PreAuthorize.class);
            }
            assertThat(ann)
                .as("Handler %s.%s must declare @PreAuthorize", hm.getBeanType().getSimpleName(), hm.getMethod().getName())
                .isNotNull();

            String expr = ann.value().trim();
            assertThat(expr)
                .doesNotContain("hasRole")
                .doesNotContain("hasAnyRole")
                .doesNotContain("ROLE_")
                .doesNotContain("permitAll")
                .doesNotContain("isAuthenticated");

            boolean matchesGrammar = HAS_AUTHORITY.matcher(expr).matches() || HAS_ANY_AUTHORITY.matcher(expr).matches();
            assertThat(matchesGrammar)
                .as("Expression '%s' on %s must match hasAuthority/hasAnyAuthority grammar", expr, hm.getMethod().getName())
                .isTrue();

            List<String> codes = extractCodes(expr);
            assertThat(codes).isNotEmpty();
            for (String code : codes) {
                assertThat(catalogueCodes)
                    .as("Permission code '%s' referenced in %s must exist in catalogue", code, hm.getMethod().getName())
                    .contains(code);
            }
        }
    }

    private static List<String> extractCodes(String expr) {
        List<String> codes = new ArrayList<>();
        Matcher m = QUOTED_CODE.matcher(expr);
        while (m.find()) {
            codes.add(m.group(1));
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

