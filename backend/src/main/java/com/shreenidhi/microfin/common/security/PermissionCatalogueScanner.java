package com.shreenidhi.microfin.common.security;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.security.CodeSource;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.AnnotatedBeanDefinition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.stereotype.Component;
import org.springframework.util.ClassUtils;

/**
 * Scans {@code *Permissions} classes for {@link PermissionDef} constants, validates code format, parent references,
 * and acyclicity at application startup, and populates {@link DataScopes}.
 */
@Component
public class PermissionCatalogueScanner implements ApplicationRunner {

    public static final Pattern CODE_PATTERN = Pattern.compile("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+$");
    public static final int MAX_CODE_LENGTH = 80;

    private final String scanPackage;
    private final boolean includeTestClasses;

    public PermissionCatalogueScanner(
        @Value("${app.permissions.scan-packages:com.shreenidhi.microfin}") String scanPackage,
        @Value("${app.permissions.include-test-classes:false}") boolean includeTestClasses
    ) {
        this.scanPackage = scanPackage;
        this.includeTestClasses = includeTestClasses;
    }

    @Override
    public void run(ApplicationArguments args) {
        List<PermissionSpec> specs = scanPackage(scanPackage, includeTestClasses);
        DataScopes.register(specs);
    }

    public static List<PermissionSpec> scanMainPackage(String basePackage) {
        return scanPackage(basePackage, false);
    }

    public static List<PermissionSpec> scanPackage(String basePackage, boolean includeTestClasses) {
        ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false) {
            @Override
            protected boolean isCandidateComponent(AnnotatedBeanDefinition beanDefinition) {
                return true;
            }
        };
        scanner.addIncludeFilter((metadataReader, metadataReaderFactory) ->
            metadataReader.getClassMetadata().getClassName().endsWith("Permissions"));

        List<Class<?>> classes = new ArrayList<>();
        for (var bd : scanner.findCandidateComponents(basePackage)) {
            String className = bd.getBeanClassName();
            if (className == null) {
                continue;
            }
            Class<?> clazz = ClassUtils.resolveClassName(className, PermissionCatalogueScanner.class.getClassLoader());
            if (!includeTestClasses && isTestClass(clazz)) {
                continue;
            }
            classes.add(clazz);
        }
        return scanClasses(classes);
    }

    public static List<PermissionSpec> scanClasses(Class<?>... classes) {
        return scanClasses(Arrays.asList(classes));
    }

    public static List<PermissionSpec> scanClasses(Collection<Class<?>> classes) {
        Map<String, PermissionSpec> byCode = new LinkedHashMap<>();
        for (Class<?> clazz : classes) {
            for (Field field : clazz.getDeclaredFields()) {
                PermissionDef def = field.getAnnotation(PermissionDef.class);
                if (def == null) {
                    continue;
                }
                int mods = field.getModifiers();
                if (!Modifier.isPublic(mods) || !Modifier.isStatic(mods) || !Modifier.isFinal(mods)
                    || field.getType() != String.class) {
                    throw new IllegalStateException(
                        "@PermissionDef must annotate a public static final String field: "
                            + clazz.getName() + "." + field.getName());
                }
                String code;
                try {
                    code = (String) field.get(null);
                } catch (IllegalAccessException ex) {
                    throw new IllegalStateException("Cannot read permission constant " + field.getName(), ex);
                }
                validateCode(code);
                if (def.label() == null || def.label().isBlank()) {
                    throw new IllegalStateException("Permission label must not be blank for code: " + code);
                }
                String parent = def.parent() == null ? "" : def.parent().trim();
                PermissionSpec spec = new PermissionSpec(
                    code, def.kind(), def.label(), def.loanType(), parent, def.sortOrder(), def.scopeApplies());
                if (byCode.putIfAbsent(code, spec) != null) {
                    throw new IllegalStateException("Duplicate permission code in catalogue: " + code);
                }
            }
        }

        validateParentsAndCycles(byCode);

        return byCode.values().stream()
            .sorted(Comparator.comparingInt(PermissionSpec::sortOrder).thenComparing(PermissionSpec::code))
            .toList();
    }

    private static void validateCode(String code) {
        if (code == null || code.length() > MAX_CODE_LENGTH || !CODE_PATTERN.matcher(code).matches()) {
            throw new IllegalStateException("Invalid permission code format: " + code);
        }
    }

    private static void validateParentsAndCycles(Map<String, PermissionSpec> byCode) {
        for (PermissionSpec spec : byCode.values()) {
            if (!spec.parent().isEmpty() && !byCode.containsKey(spec.parent())) {
                throw new IllegalStateException(
                    "Permission code '" + spec.code() + "' references unknown parent '" + spec.parent() + "'");
            }
        }

        Map<String, Integer> state = new HashMap<>(); // 1 = visiting, 2 = visited
        for (String code : byCode.keySet()) {
            checkCycle(code, byCode, state, new HashSet<>());
        }
    }

    private static void checkCycle(
        String code,
        Map<String, PermissionSpec> byCode,
        Map<String, Integer> state,
        Set<String> path
    ) {
        Integer current = state.get(code);
        if (Integer.valueOf(2).equals(current)) {
            return;
        }
        if (Integer.valueOf(1).equals(current) || !path.add(code)) {
            throw new IllegalStateException("Cycle detected in permission hierarchy involving code: " + code);
        }
        state.put(code, 1);
        String parent = byCode.get(code).parent();
        if (!parent.isEmpty()) {
            checkCycle(parent, byCode, state, path);
        }
        path.remove(code);
        state.put(code, 2);
    }

    private static boolean isTestClass(Class<?> clazz) {
        CodeSource source = clazz.getProtectionDomain().getCodeSource();
        if (source == null || source.getLocation() == null) {
            return false;
        }
        URL location = source.getLocation();
        String path = location.getPath();
        return path.endsWith("/test-classes/") || path.endsWith("\\test-classes\\");
    }

    /** Immutable representation of a scanned {@link PermissionDef} declaration. */
    public record PermissionSpec(
        String code,
        PermissionKind kind,
        String label,
        RoleLoanType loanType,
        String parent,
        int sortOrder,
        boolean scopeApplies
    ) {
    }
}

