package com.shreenidhi.microfin.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shreenidhi.microfin.architecture.fixtures.ClockViolationFixture;
import com.shreenidhi.microfin.architecture.fixtures.PrintStreamViolationFixture;
import com.shreenidhi.microfin.architecture.fixtures.ScheduledWithoutJobRunnerFixture;
import com.shreenidhi.microfin.architecture.fixtures.StagePortBypassFixture;
import com.shreenidhi.microfin.common.jobs.JobRunner;
import com.shreenidhi.microfin.common.security.PublicEndpoints;
import com.shreenidhi.microfin.core.auth.AppVersionFilter;
import com.shreenidhi.microfin.core.auth.AppVersionProperties;
import com.shreenidhi.microfin.core.pipeline.StageChange;
import com.shreenidhi.microfin.core.pipeline.StageEngine;
import com.shreenidhi.microfin.core.pipeline.StageSubjectPort;
import com.shreenidhi.microfin.ledger.domain.ForeclosureBase;
import com.shreenidhi.microfin.ledger.domain.ForeclosureStatus;
import com.shreenidhi.microfin.ledger.domain.LoanAccountBase;
import com.shreenidhi.microfin.ledger.domain.LoanChargeBase;
import com.shreenidhi.microfin.ledger.domain.LoanInstallmentBase;
import com.shreenidhi.microfin.ledger.domain.ReversalRequestBase;
import com.shreenidhi.microfin.ledger.domain.ReversalStatus;
import com.shreenidhi.microfin_arch_fixtures.BadControllerRulesFixture;
import com.shreenidhi.microfin_arch_fixtures.ClassLevelRoleFixture;
import com.shreenidhi.microfin_arch_fixtures.MissingCatalogEntityFixture;
import com.shreenidhi.microfin_arch_fixtures.SecuredAnnotationFixture;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaMethod;
import com.tngtech.archunit.core.domain.JavaMethodCall;
import com.tngtech.archunit.core.domain.JavaParameter;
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
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Guards the CLAUDE.md, T-00, T-07, and T-03 rules that code review alone tends to miss. */
@AnalyzeClasses(packages = "com.shreenidhi.microfin", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    private static final List<String> FORBIDDEN_PREAUTHORIZE_FRAGMENTS = List.of(
        "hasRole", "hasAnyRole", "ROLE_", "permitAll", "isAuthenticated");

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

    @ArchTest // T-14 §2 rule 2
    static final ArchRule commonDoesNotUseLedgerOrCore = noClasses()
        .that().resideInAPackage("..microfin.common..")
        .should().dependOnClassesThat(
            JavaClass.Predicates.resideInAnyPackage("..microfin.ledger..", "..microfin.core..")
                // Pre-existing T-30 wiring of AppVersion* in SecurityConfig / ProdStartupCheck sits outside T-14 scope.
                .and(DescribedPredicate.not(
                    JavaClass.Predicates.belongToAnyOf(AppVersionFilter.class, AppVersionProperties.class))))
        .because("common must not depend on ledger or core (T-14 §2 rule 2, architecture.md)")
        .allowEmptyShould(true);

    @ArchTest // T-14 §2 rule 2
    static final ArchRule commonMigrationDoesNotUseLedgerOrCore = noClasses()
        .that().resideInAPackage("..microfin.common.migration..")
        .should().dependOnClassesThat().resideInAnyPackage(
            "..microfin.ledger..", "..microfin.core..", "..microfin.business..", "..microfin.group..")
        .because("common.migration helpers stay domain-neutral below ledger/core/business/group (T-14 §2 rule 2)")
        .allowEmptyShould(true);

    @ArchTest
    static final ArchRule noFloatingPointFields = fields()
        .should().notHaveRawType(double.class).andShould().notHaveRawType(Double.class)
        .andShould().notHaveRawType(float.class).andShould().notHaveRawType(Float.class)
        .because("money and rates are BigDecimal (CLAUDE.md rule 2)")
        .allowEmptyShould(true);

    @ArchTest
    static final ArchRule controllerMethodsArePermissionGuarded = methods()
        .that().areDeclaredInClassesThat().areAnnotatedWith(RestController.class)
        .and().arePublic()
        .should().beAnnotatedWith(PreAuthorize.class)
        .orShould().beDeclaredInClassesThat().areAnnotatedWith(PreAuthorize.class)
        .orShould(beDeclaredInPublicEndpoints())
        .because("every endpoint checks an action (CLAUDE.md rule 5) unless listed in PublicEndpoints.PATHS")
        .allowEmptyShould(true);

    @ArchTest
    static final ArchRule noRoleNamesInPreAuthorize = methods()
        .that().areAnnotatedWith(PreAuthorize.class)
        .should(useActionAuthoritiesOnlyInPreAuthorize())
        .because("endpoints must use permission codes, never role names or permitAll (T-03 rule 5)")
        .allowEmptyShould(true);

    @ArchTest
    static final ArchRule noRoleNamesInClassLevelPreAuthorize = classes()
        .that().areAnnotatedWith(PreAuthorize.class)
        .should(useActionAuthoritiesOnlyInClassPreAuthorize())
        .because("class-level @PreAuthorize must also use permission codes only (T-03 rule 5)")
        .allowEmptyShould(true);

    @ArchTest
    static final ArchRule noSecuredOrRolesAllowed = noClasses()
        .should().dependOnClassesThat().haveFullyQualifiedName("org.springframework.security.access.annotation.Secured")
        .orShould().dependOnClassesThat().haveFullyQualifiedName("jakarta.annotation.security.RolesAllowed")
        .because("use @PreAuthorize with permission codes only (T-03 rule 5)")
        .allowEmptyShould(true);

    @ArchTest
    static final ArchRule noRequestHeaderInControllers = methods()
        .that().areDeclaredInClassesThat().areAnnotatedWith(RestController.class)
        .should(notHaveRequestHeaderParameter())
        .because("identity and workspace come from the security context, never headers (T-03 rule 12)")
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

    @ArchTest
    static final ArchRule onlyStageEngineAppliesStageChanges = noClasses()
        .that().doNotHaveFullyQualifiedName(StageEngine.class.getName())
        .should().callMethod(StageSubjectPort.class, "apply", Long.class, StageChange.class)
        .because("only StageEngine may apply stage or status changes via StageSubjectPort (T-47 rule 12)")
        .allowEmptyShould(true);

    @ArchTest // U17
    static final ArchRule scheduleDoesNotUseCoreDomainOrLoanTypes = noClasses()
        .that().resideInAPackage("..microfin.ledger.schedule..")
        .should().dependOnClassesThat().resideInAnyPackage(
            "..microfin.business..",
            "..microfin.group..",
            "..microfin.core..domain..")
        .because("schedule module accesses products/holidays through services only and never touches concrete loan modules (T-09 U17)")
        .allowEmptyShould(true);

    @ArchTest // T-08 U16
    static final ArchRule postingAndJournalDoNotUseLoanTypes = noClasses()
        .that().resideInAnyPackage("..microfin.ledger.posting..", "..microfin.ledger.journal..")
        .should().dependOnClassesThat().resideInAnyPackage("..microfin.business..", "..microfin.group..")
        .because("posting and journal stay schema-agnostic across loan types (T-08 U16)")
        .allowEmptyShould(true);

    @ArchTest // T-21 I9
    static final ArchRule reportsExportIsGeneric = noClasses()
        .that().resideInAPackage("..microfin.reports.export..")
        .should().dependOnClassesThat().resideInAnyPackage(
            "..microfin.ledger..",
            "..microfin.business..",
            "..microfin.group..",
            "..microfin.core..")
        .because("reports.export must remain domain-agnostic so ledger and reports can depend on it without cycles (T-21 §6.2)")
        .allowEmptyShould(true);

    @ArchTest // T-26 I15
    static final ArchRule reportsQueryUsesReportJdbcOnly = noClasses()
        .that().resideInAPackage("..microfin.reports.query..")
        .should().dependOnClassesThat().resideInAnyPackage(
            "jakarta.persistence..",
            "org.springframework.data.repository..",
            "javax.sql..")
        .because("reports.query executes read-only JDBC queries through ReportJdbc only (T-26 rule 18)")
        .allowEmptyShould(true);

    @ArchTest // T-26 I15
    static final ArchRule ledgerOnlyImportsReportsExport = noClasses()
        .that().resideInAPackage("..microfin.ledger..")
        .should().dependOnClassesThat(
            JavaClass.Predicates.resideInAPackage("..microfin.reports..")
                .and(JavaClass.Predicates.resideOutsideOfPackage("..microfin.reports.export..")))
        .because("ledger may depend on reports.export only; export logging uses DownloadLogPort in common.reports (T-26 I15)")
        .allowEmptyShould(true);

    @ArchTest // T-08 U16
    static final ArchRule paidAmountOnlyWrittenByPosting = noClasses()
        .that().resideOutsideOfPackage("..microfin.ledger.posting..")
        .should().callMethod(LoanInstallmentBase.class, "setPaidAmount", BigDecimal.class)
        .because("instalment paid_amount cache is maintained solely by ledger.posting (T-08 U16)")
        .allowEmptyShould(true);

    @ArchTest // T-08 U16, T-11 rule 16
    static final ArchRule cachedOutstandingOnlyWrittenByPosting = noClasses()
        .that().resideOutsideOfPackages("..microfin.ledger.posting..", "..microfin.ledger.status..")
        .should().callMethodWhere(new DescribedPredicate<>("call setCachedOutstanding on LoanAccountBase or subclass") {
            @Override
            public boolean test(JavaMethodCall call) {
                return "setCachedOutstanding".equals(call.getName())
                    && call.getTargetOwner().isAssignableTo(LoanAccountBase.class);
            }
        })
        .because("loan_account.cached_outstanding is maintained solely by ledger.posting and ledger.status write-off (T-08 U16, T-11)")
        .allowEmptyShould(true);

    @ArchTest // T-38 U10
    static final ArchRule reversalRequestStatusOnlyWrittenByReversal = noClasses()
        .that().resideOutsideOfPackage("..microfin.ledger.reversal..")
        .should().callMethod(ReversalRequestBase.class, "setStatus", ReversalStatus.class)
        .because("ReversalRequestBase.status is maintained solely by ledger.reversal (T-38 U10)")
        .allowEmptyShould(true);

    @ArchTest // T-12
    static final ArchRule foreclosureStatusOnlyWrittenByForeclosure = noClasses()
        .that().resideOutsideOfPackage("..microfin.ledger.foreclosure..")
        .should().callMethod(ForeclosureBase.class, "setStatus", ForeclosureStatus.class)
        .because("ForeclosureBase.status is maintained solely by ledger.foreclosure (T-12)")
        .allowEmptyShould(true);

    @ArchTest // T-10 U15
    static final ArchRule penaltyDoesNotUseCoreDomainOrLoanTypes = noClasses()
        .that().resideInAPackage("..microfin.ledger.penalty..")
        .should().dependOnClassesThat().resideInAnyPackage(
            "..microfin.business..",
            "..microfin.group..",
            "..microfin.core.identity.domain..",
            "..microfin.core.products.domain..",
            "..microfin.core.settings.domain..",
            "..microfin.core.masters.domain..")
        .because("penalty module accesses products/staff through services only and never touches concrete loan modules (T-10 U15)")
        .allowEmptyShould(true);

    @ArchTest // T-10 U15, T-11 rule 16, T-12 rule 22
    static final ArchRule onlyPenaltyOrPostingSetsChargeType = noClasses()
        .that().resideOutsideOfPackages(
            "..microfin.ledger.penalty..",
            "..microfin.ledger.posting..",
            "..microfin.ledger.status..",
            "..microfin.ledger.foreclosure..")
        .should().callMethodWhere(new DescribedPredicate<>("call setChargeType on LoanChargeBase or subclass") {
            @Override
            public boolean test(JavaMethodCall call) {
                return "setChargeType".equals(call.getName())
                    && call.getTargetOwner().isAssignableTo(LoanChargeBase.class);
            }
        })
        .because("only ledger.penalty, ledger.posting, ledger.status, and ledger.foreclosure may create loan_charge rows")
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
        assertThatThrownBy(() -> noSecuredOrRolesAllowed.check(
            importer.importClasses(SecuredAnnotationFixture.class)))
            .isInstanceOf(AssertionError.class);
        assertThatThrownBy(() -> noRoleNamesInPreAuthorize.check(
            importer.importClasses(BadControllerRulesFixture.class)))
            .isInstanceOf(AssertionError.class);
        assertThatThrownBy(() -> noRequestHeaderInControllers.check(
            importer.importClasses(BadControllerRulesFixture.class)))
            .isInstanceOf(AssertionError.class);
        assertThatThrownBy(() -> noRoleNamesInClassLevelPreAuthorize.check(
            importer.importClasses(ClassLevelRoleFixture.class)))
            .isInstanceOf(AssertionError.class);
        assertThatThrownBy(() -> onlyStageEngineAppliesStageChanges.check(
            importer.importClasses(StagePortBypassFixture.class)))
            .isInstanceOf(AssertionError.class);
    }

    private static ArchCondition<JavaMethod> useActionAuthoritiesOnlyInPreAuthorize() {
        return new ArchCondition<>("use only hasAuthority/hasAnyAuthority in @PreAuthorize") {
            @Override
            public void check(JavaMethod method, ConditionEvents events) {
                method.tryGetAnnotationOfType(PreAuthorize.class).ifPresent(ann -> {
                    String expr = ann.value();
                    for (String bad : FORBIDDEN_PREAUTHORIZE_FRAGMENTS) {
                        if (expr.contains(bad)) {
                            events.add(SimpleConditionEvent.violated(
                                method,
                                method.getFullName() + " has forbidden @PreAuthorize expression: " + expr));
                        }
                    }
                });
            }
        };
    }

    private static ArchCondition<JavaClass> useActionAuthoritiesOnlyInClassPreAuthorize() {
        return new ArchCondition<>("use only hasAuthority/hasAnyAuthority in class-level @PreAuthorize") {
            @Override
            public void check(JavaClass clazz, ConditionEvents events) {
                clazz.tryGetAnnotationOfType(PreAuthorize.class).ifPresent(ann -> {
                    String expr = ann.value();
                    for (String bad : FORBIDDEN_PREAUTHORIZE_FRAGMENTS) {
                        if (expr.contains(bad)) {
                            events.add(SimpleConditionEvent.violated(
                                clazz,
                                clazz.getName() + " has forbidden class-level @PreAuthorize expression: " + expr));
                        }
                    }
                });
            }
        };
    }

    private static ArchCondition<JavaMethod> notHaveRequestHeaderParameter() {
        return new ArchCondition<>("not accept @RequestHeader parameters") {
            @Override
            public void check(JavaMethod method, ConditionEvents events) {
                for (JavaParameter param : method.getParameters()) {
                    if (param.isAnnotatedWith(RequestHeader.class)) {
                        events.add(SimpleConditionEvent.violated(
                            method,
                            method.getFullName() + " uses forbidden @RequestHeader"));
                    }
                }
            }
        };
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

    private static ArchCondition<JavaMethod> beDeclaredInPublicEndpoints() {
        return new ArchCondition<>("be a POST endpoint in PublicEndpoints.PATHS") {
            @Override
            public void check(JavaMethod method, ConditionEvents events) {
                String prefix = method.getOwner().tryGetAnnotationOfType(RequestMapping.class)
                    .map(rm -> rm.value().length > 0 ? rm.value()[0] : "")
                    .orElse("");
                String sub = method.tryGetAnnotationOfType(PostMapping.class)
                    .map(pm -> pm.value().length > 0 ? pm.value()[0] : "")
                    .orElse(null);
                if (sub != null && PublicEndpoints.PATHS.contains(prefix + sub)) {
                    return;
                }
                events.add(SimpleConditionEvent.violated(
                    method,
                    method.getFullName() + " lacks @PreAuthorize and is not in PublicEndpoints.PATHS"));
            }
        };
    }
}
