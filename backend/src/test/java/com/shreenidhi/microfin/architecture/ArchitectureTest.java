package com.shreenidhi.microfin.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/** Guards the CLAUDE.md rules that code review alone tends to miss. */
@AnalyzeClasses(packages = "com.shreenidhi.microfin", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule businessDoesNotUseGroup = noClasses()
        .that().resideInAPackage("..microfin.business..")
        .should().dependOnClassesThat().resideInAPackage("..microfin.group..")
        .allowEmptyShould(true);

    @ArchTest
    static final ArchRule groupDoesNotUseBusiness = noClasses()
        .that().resideInAPackage("..microfin.group..")
        .should().dependOnClassesThat().resideInAPackage("..microfin.business..")
        .allowEmptyShould(true);

    @ArchTest
    static final ArchRule sharedModulesDoNotUseLoanTypes = noClasses()
        .that().resideInAnyPackage("..microfin.core..", "..microfin.ledger..", "..microfin.common..")
        .should().dependOnClassesThat().resideInAnyPackage("..microfin.business..", "..microfin.group..")
        .allowEmptyShould(true);

    @ArchTest
    static final ArchRule noFloatingPointFields = fields()
        .should().notHaveRawType(double.class).andShould().notHaveRawType(Double.class)
        .andShould().notHaveRawType(float.class).andShould().notHaveRawType(Float.class)
        .because("money and rates are BigDecimal (CLAUDE.md rule 2)")
        .allowEmptyShould(true);

    @ArchTest
    static final ArchRule controllerMethodsArePermissionGuarded = methods()
        .that().areDeclaredInClassesThat().areAnnotatedWith(org.springframework.web.bind.annotation.RestController.class)
        .and().arePublic()
        .should().beAnnotatedWith(org.springframework.security.access.prepost.PreAuthorize.class)
        .orShould().beDeclaredInClassesThat().areAnnotatedWith(org.springframework.security.access.prepost.PreAuthorize.class)
        .because("every endpoint checks an action (CLAUDE.md rule 5)")
        .allowEmptyShould(true);
}
