package com.shreenidhi.microfin.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.architecture.fixtures.ClockViolationFixture;
import com.shreenidhi.microfin.architecture.fixtures.PrintStreamViolationFixture;
import com.shreenidhi.microfin.architecture.fixtures.ScheduledWithoutJobRunnerFixture;
import com.shreenidhi.microfin.common.jobs.JobRunner;
import com.shreenidhi.microfin_arch_fixtures.MissingCatalogEntityFixture;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import java.io.PrintStream;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;

/** Guards the CLAUDE.md and T-00 rules that code review alone tends to miss. */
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

    @ArchTest
    static final ArchRule noTimeNowWithoutClock = noClasses()
        .should().callMethod(LocalDate.class, "now")
        .orShould().callMethod(LocalDateTime.class, "now")
        .orShould().callMethod(Instant.class, "now")
        .orShould().callMethod(ZonedDateTime.class, "now")
        .orShould().callMethod(OffsetDateTime.class, "now")
        .because("business code must use injected Clock via AppTime (T-00 rule 6)")
        .allowEmptyShould(true);

    @ArchTest
    static final ArchRule scheduledClassesUseJobRunner = classes()
        .that(haveScheduledMethod())
        .should().dependOnClassesThat().belongToAnyOf(JobRunner.class)
        .because("every scheduled job must lock and log via JobRunner (T-00 rule 10)")
        .allowEmptyShould(true);

    @ArchTest
    static final ArchRule noPrintStreamInMain = noClasses()
        .should().dependOnClassesThat().belongToAnyOf(PrintStream.class)
        .because("use SLF4J logging instead of System.out/System.err (T-00 rule 12)")
        .allowEmptyShould(true);

    @ArchTest
    static final ArchRule entitiesDeclareNonEmptyCatalog = classes()
        .that().areAnnotatedWith(Entity.class)
        .should(haveTableWithNonEmptyCatalog())
        .because("Hibernate MySQL dialect ignores @Table.schema and requires @Table(catalog = ...) (X1)")
        .allowEmptyShould(true);

    @ArchTest
    static final ArchRule ledgerBaseClassesDoNotReferenceConcreteSchemas = fields()
        .that().areDeclaredInClassesThat().resideInAPackage("..ledger.domain")
        .should().notHaveRawType(JavaClass.Predicates.resideInAnyPackage(
            "..ledger.domain.business..", "..ledger.domain.group..", "..microfin.business..", "..microfin.group.."))
        .because("mapped-superclass ledger bases must stay schema-agnostic (T-07 rule 6)")
        .allowEmptyShould(true);

    @ArchTest
    static final ArchRule productDomainEncapsulated = noClasses()
        .that().resideOutsideOfPackage("..core.products..")
        .should().dependOnClassesThat().resideInAPackage("..core.products.domain..")
        .because("other modules must read products via ProductCatalog only (T-32)")
        .allowEmptyShould(true);

    @ArchTest
    static final ArchRule settingsDomainEncapsulated = noClasses()
        .that().resideOutsideOfPackage("..core.settings..")
        .should().dependOnClassesThat().resideInAPackage("..core.settings.domain..")
        .because("other modules must use AppSettings, CalendarService, and LookupService only (T-32)")
        .allowEmptyShould(true);

    @Test
    void negativeFixturesTriggerArchitectureRules() {
        ClassFileImporter importer = new ClassFileImporter();

        assertThatThrownBy(() -> noTimeNowWithoutClock.check(importer.importClasses(ClockViolationFixture.class)))
            .isInstanceOf(AssertionError.class);
        assertThatThrownBy(() -> scheduledClassesUseJobRunner.check(
            importer.importClasses(ScheduledWithoutJobRunnerFixture.class)))
            .isInstanceOf(AssertionError.class);
        assertThatThrownBy(() -> noPrintStreamInMain.check(importer.importClasses(PrintStreamViolationFixture.class)))
            .isInstanceOf(AssertionError.class);
        assertThatThrownBy(() -> entitiesDeclareNonEmptyCatalog.check(
            importer.importClasses(MissingCatalogEntityFixture.class)))
            .isInstanceOf(AssertionError.class);
    }

    private static ArchCondition<JavaClass> haveTableWithNonEmptyCatalog() {
        return new ArchCondition<>("be annotated with @Table(catalog = \"...\")") {
            @Override
            public void check(JavaClass javaClass, ConditionEvents events) {
                var table = javaClass.tryGetAnnotationOfType(Table.class);
                boolean ok = table.isPresent()
                    && table.get().catalog() != null
                    && !table.get().catalog().isBlank();
                if (!ok) {
                    events.add(SimpleConditionEvent.violated(
                        javaClass,
                        javaClass.getName() + " must declare @Table with a non-empty catalog"));
                }
            }
        };
    }

    private static DescribedPredicate<JavaClass> haveScheduledMethod() {
        return new DescribedPredicate<>("have a @Scheduled method") {
            @Override
            public boolean test(JavaClass javaClass) {
                return javaClass.getMethods().stream().anyMatch(m -> m.isAnnotatedWith(Scheduled.class));
            }
        };
    }
}
