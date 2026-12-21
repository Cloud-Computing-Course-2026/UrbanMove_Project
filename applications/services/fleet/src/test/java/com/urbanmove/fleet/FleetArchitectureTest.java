package com.urbanmove.fleet;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import com.urbanmove.fleet.domain.ForbiddenJdbcDependency;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;
import static org.assertj.core.api.Assertions.assertThat;

class FleetArchitectureTest {
    private static final String ROOT = "com.urbanmove.fleet";
    private static final String DOMAIN = ROOT + ".domain..";
    private static final String APPLICATION = ROOT + ".application..";
    private static final JavaClasses PRODUCTION = new ClassFileImporter()
            .withImportOption(new ImportOption.DoNotIncludeTests())
            .importPackages(ROOT);

    private static final ArchRule DOMAIN_RULE = classes().that().resideInAPackage(DOMAIN)
            .should().onlyDependOnClassesThat().resideInAnyPackage(
                    DOMAIN, "java.lang..", "java.util..", "java.time..");

    @Test
    void domainHasNoOutwardDependencies() {
        DOMAIN_RULE.check(PRODUCTION);
    }

    @Test
    void applicationOnlyUsesItsOwnPortsAndDomain() {
        classes().that().resideInAPackage(APPLICATION)
                .should().onlyDependOnClassesThat().resideInAnyPackage(
                        APPLICATION, DOMAIN, "java.lang..", "java.util..", "java.time..")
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
}
