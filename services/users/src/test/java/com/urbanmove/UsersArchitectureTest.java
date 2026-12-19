package com.urbanmove;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;
import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.library.freeze.FreezingArchRule;
import com.urbanmove.profiles.model.ForbiddenJdbcDependency;
import org.junit.jupiter.api.Test;

/**
 * Reglas de dependencias de la ADR-16 para Usuarios, como en Flota (FleetArchitectureTest).
 * En Identidad y Perfiles: model = dominio, tasks = aplicación; application (HTTP), io, viewmodel y
 * observability son adaptadores. Las infracciones heredadas quedan congeladas en src/test/resources/archunit_store
 * (excepciones registradas, ver docs/adr16-excepciones.md): una nueva hace fallar el test.
 */
class UsersArchitectureTest {
    private static final String ROOT = "com.urbanmove";
    private static final String[] DOMAIN = {ROOT + ".identity.model..", ROOT + ".profiles.model.."};
    private static final String[] APPLICATION = {ROOT + ".identity.tasks..", ROOT + ".profiles.tasks.."};
    private static final String[] JAVA_BASE = {"java.lang..", "java.util..", "java.time.."};
    private static final JavaClasses PRODUCTION = new ClassFileImporter()
            .withImportOption(new ImportOption.DoNotIncludeTests())
            .importPackages(ROOT + ".identity", ROOT + ".profiles");

    private static final ArchRule DOMAIN_RULE = classes().that().resideInAnyPackage(DOMAIN)
            .should().onlyDependOnClassesThat().resideInAnyPackage(concat(DOMAIN, JAVA_BASE));

    @Test
    void domainHasNoOutwardDependencies() {
        DOMAIN_RULE.check(PRODUCTION);
    }

    @Test
    void applicationOnlyUsesItsOwnPortsAndDomain() {
        ArchRule rule = classes().that().resideInAnyPackage(APPLICATION)
                .should().onlyDependOnClassesThat().resideInAnyPackage(concat(APPLICATION, DOMAIN, JAVA_BASE));
        FreezingArchRule.freeze(rule).check(PRODUCTION);
    }

    @Test
    void packagesAreAcyclic() {
        FreezingArchRule.freeze(slices().matching(ROOT + ".(*).(*)..").should().beFreeOfCycles()).check(PRODUCTION);
    }

    @Test
    void domainRuleDetectsAnAccidentalJdbcDependency() {
        var fixture = new ClassFileImporter().importClasses(ForbiddenJdbcDependency.class);
        var result = DOMAIN_RULE.evaluate(fixture);
        assertThat(result.getFailureReport().getDetails()).anyMatch(line -> line.contains("java.sql.Connection"));
    }

    private static String[] concat(String[]... groups) {
        return java.util.Arrays.stream(groups).flatMap(java.util.Arrays::stream).toArray(String[]::new);
    }
}
