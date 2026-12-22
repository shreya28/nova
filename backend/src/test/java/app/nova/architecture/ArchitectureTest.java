package app.nova.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Enforces the module boundaries described in docs/ARCHITECTURE.md §3. */
class ArchitectureTest {

    private static JavaClasses classes;

    @BeforeAll
    static void load() {
        classes = new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS).importPackages("app.nova");
    }

    @Test
    void sharedDoesNotDependOnFeatureModules() {
        noClasses().that().resideInAPackage("app.nova.shared..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "app.nova.identity..", "app.nova.activity..", "app.nova.tasks..", "app.nova.calendar..", "app.nova.finance..", "app.nova.documents..",
                        "app.nova.intelligence..", "app.nova.agents..", "app.nova.automations..", "app.nova.memory..", "app.nova.insights..")
                .check(classes);
    }

    @Test
    void controllersDoNotUseRepositoriesDirectly() {
        noClasses().that().resideInAPackage("..api..")
                .should().dependOnClassesThat().resideInAPackage("..infrastructure..")
                .because("controllers go through application services, which own transactions and user scoping")
                .check(classes);
    }

    @Test
    void domainIsFrameworkLightAndHasNoWebDependencies() {
        noClasses().that().resideInAPackage("..domain..")
                .should().dependOnClassesThat().resideInAnyPackage("org.springframework.web..", "jakarta.servlet..", "..api..")
                .check(classes);
    }

    @Test
    void modulesDoNotReachIntoOtherModulesInfrastructure() {
        for (String module : new String[] {"identity", "activity", "tasks", "calendar", "finance", "documents", "intelligence", "agents", "memory", "insights", "pipelines", "automations"}) {
            noClasses().that().resideOutsideOfPackage("app.nova." + module + "..")
                    .should().dependOnClassesThat().resideInAPackage("app.nova." + module + ".infrastructure..")
                    .allowEmptyShould(true)
                    .check(classes);
        }
    }
}
