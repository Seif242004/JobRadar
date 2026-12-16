package com.jobradar.tailoring;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.Architectures.layeredArchitecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

class ArchitectureTests {

    private static final JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.jobradar.tailoring");

    @Test
    void layersOnlyDependInwards() {
        layeredArchitecture().consideringOnlyDependenciesInLayers()
                .layer("api").definedBy("com.jobradar.tailoring.api..")
                .layer("application").definedBy("com.jobradar.tailoring.application..")
                .layer("domain").definedBy("com.jobradar.tailoring.domain..")
                .layer("infra").definedBy("com.jobradar.tailoring.infra..")
                .layer("config").definedBy("com.jobradar.tailoring.config..")
                .whereLayer("api").mayNotBeAccessedByAnyLayer()
                .whereLayer("infra").mayOnlyBeAccessedByLayers("config")
                .whereLayer("application").mayOnlyBeAccessedByLayers("api", "infra", "config")
                .whereLayer("domain").mayOnlyBeAccessedByLayers("application", "api", "infra", "config")
                .check(CLASSES);
    }

    @Test
    void theDomainIsPlainJava() {
        // The no-invention rules, keyword extraction and ATS scoring must be testable without Spring.
        classes().that().resideInAPackage("com.jobradar.tailoring.domain..")
                .should().onlyDependOnClassesThat().resideInAnyPackage("java..", "com.jobradar.tailoring.domain..",
                        "com.jobradar.contracts..")
                .check(CLASSES);
    }

    @Test
    void theApplicationDoesNotKnowHttpKafkaJdbcPdfOrS3() {
        noClasses().that().resideInAPackage("com.jobradar.tailoring.application..")
                .should().dependOnClassesThat().resideInAnyPackage("org.springframework.kafka..",
                        "org.springframework.jdbc..", "org.springframework.web..", "java.sql..",
                        "org.apache.pdfbox..", "software.amazon..")
                .check(CLASSES);
    }

    @Test
    void controllersAreNotPublic() {
        classes().that().resideInAPackage("com.jobradar.tailoring.api..")
                .and().haveSimpleNameEndingWith("Controller")
                .should().notBePublic()
                .check(CLASSES);
    }
}
