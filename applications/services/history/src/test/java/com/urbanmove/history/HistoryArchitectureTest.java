package com.urbanmove.history;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;
import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import com.urbanmove.history.domain.ForbiddenJdbcDependency;
import org.junit.jupiter.api.Test;

/** Reglas de la ADR-16, las mismas que Flota y sin excepciones: Historial nace cumpliéndolas. */
class HistoryArchitectureTest {
    private static final String ROOT = "com.urbanmove.history";
    private static final String DOMAIN = ROOT + ".domain..";
    private static final String APPLICATION = ROOT + ".application..";
    private static final String[] JAVA_BASE = {"java.lang..", "java.util..", "java.time..", "java.math.."};
    private static final JavaClasses PRODUCTION = new ClassFileImporter()
            .withImportOption(new ImportOption.DoNotIncludeTests())
            .importPackages(ROOT);

    private static final ArchRule DOMAIN_RULE = classes().that().resideInAPackage(DOMAIN)
            .should().onlyDependOnClassesThat().resideInAnyPackage(with(DOMAIN));

    @Test
    void domainHasNoOutwardDependencies() {
        DOMAIN_RULE.check(PRODUCTION);
    }

    @Test
    void applicationOnlyUsesItsOwnPortsAndDomain() {
        classes().that().resideInAPackage(APPLICATION)
                .should().onlyDependOnClassesThat().resideInAnyPackage(with(APPLICATION, DOMAIN))
                .check(PRODUCTION);
    }

    @Test
    void topLevelPackagesAreAcyclic() {
        slices().matching(ROOT + ".(*)..").should().beFreeOfCycles().check(PRODUCTION);
    }

    @Test
    void domainRuleDetectsAnAccidentalJdbcDependency() {
        var fixture = new ClassFileImporter().importClasses(ForbiddenJdbcDependency.class);
        var result = DOMAIN_RULE.evaluate(fixture);
        assertThat(result.getFailureReport().getDetails()).anyMatch(line -> line.contains("java.sql.Connection"));
    }

    private static String[] with(String... packages) {
        String[] allowed = new String[packages.length + JAVA_BASE.length];
        System.arraycopy(packages, 0, allowed, 0, packages.length);
        System.arraycopy(JAVA_BASE, 0, allowed, packages.length, JAVA_BASE.length);
        return allowed;
    }
}
