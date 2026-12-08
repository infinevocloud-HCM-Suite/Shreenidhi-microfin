package com.shreenidhi.microfin.core.identity;

import static org.assertj.core.api.Assertions.assertThat;

import com.shreenidhi.microfin.TestcontainersConfiguration;
import jakarta.annotation.security.RolesAllowed;
import java.lang.reflect.Parameter;
import java.lang.reflect.RecordComponent;
import java.net.URL;
import java.security.CodeSource;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.access.annotation.Secured;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Verifies no {@code src/main} controller reads identity, loan type, role, or scope from headers, parameters,
 * or request records, and none use {@code @Secured} or {@code @RolesAllowed} (I9).
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class RequestIdentityRulesTest {

    private static final Set<String> BANNED_NAMES = Set.of(
        "userId", "actingUserId", "createdBy", "loanType", "workspace", "roleName", "scope");

    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping handlerMapping;

    @Test
    void controllersAndRequestBodiesNeverExposeBannedIdentityOrScopeNames() {
        List<HandlerMethod> mainHandlers = handlerMapping.getHandlerMethods().values().stream()
            .filter(hm -> hm.getBeanType().getPackageName().startsWith("com.shreenidhi.microfin"))
            .filter(hm -> !isTestClass(hm.getBeanType()))
            .toList();

        assertThat(mainHandlers).isNotEmpty();

        for (HandlerMethod hm : mainHandlers) {
            Class<?> controller = hm.getBeanType();
            assertThat(controller.isAnnotationPresent(Secured.class)).isFalse();
            assertThat(controller.isAnnotationPresent(RolesAllowed.class)).isFalse();
            assertThat(hm.getMethod().isAnnotationPresent(Secured.class)).isFalse();
            assertThat(hm.getMethod().isAnnotationPresent(RolesAllowed.class)).isFalse();

            for (Parameter param : hm.getMethod().getParameters()) {
                assertThat(param.isAnnotationPresent(RequestHeader.class))
                    .as("@RequestHeader forbidden on %s", hm.getMethod().getName())
                    .isFalse();
                assertThat(BANNED_NAMES)
                    .as("Parameter '%s' forbidden on %s", param.getName(), hm.getMethod().getName())
                    .doesNotContain(param.getName());

                if (param.isAnnotationPresent(RequestBody.class)) {
                    assertNoBannedRecordComponents(param.getType(), new HashSet<>());
                }
            }
        }
    }

    /** Walks a request record and every nested record type (T-03 rule 12 covers nested request records too). */
    private static void assertNoBannedRecordComponents(Class<?> type, Set<Class<?>> visited) {
        if (!type.isRecord() || !visited.add(type)) {
            return;
        }
        for (RecordComponent component : type.getRecordComponents()) {
            assertThat(BANNED_NAMES)
                .as("Record component '%s' forbidden on %s", component.getName(), type.getSimpleName())
                .doesNotContain(component.getName());
            assertNoBannedRecordComponents(component.getType(), visited);
        }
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

