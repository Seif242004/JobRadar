package com.jobradar.llmgateway;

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
            .importPackages("com.jobradar.llmgateway");

    @Test
    void layersOnlyDependInwards() {
        layeredArchitecture().consideringOnlyDependenciesInLayers()
                .layer("api").definedBy("com.jobradar.llmgateway.api..")
                .layer("application").definedBy("com.jobradar.llmgateway.application..")
                .layer("domain").definedBy("com.jobradar.llmgateway.domain..")
                .layer("infra").definedBy("com.jobradar.llmgateway.infra..")
                .layer("config").definedBy("com.jobradar.llmgateway.config..")
                .whereLayer("api").mayNotBeAccessedByAnyLayer()
                .whereLayer("infra").mayOnlyBeAccessedByLayers("config")
                .whereLayer("application").mayOnlyBeAccessedByLayers("api", "infra", "config")
                .check(CLASSES);
    }

    @Test
    void theDomainIsPlainJavaPlusJsonTypes() {
        // Tool arguments and JSON schemas are JSON by nature, so the domain may hold Jackson trees.
        classes().that().resideInAPackage("com.jobradar.llmgateway.domain..")
                .should().onlyDependOnClassesThat().resideInAnyPackage("java..", "com.jobradar.llmgateway.domain..",
                        "tools.jackson.databind..", "com.fasterxml.jackson.annotation..")
                .check(CLASSES);
    }

    @Test
    void theApplicationDoesNotKnowHttpKafkaJdbcOrRedis() {
        noClasses().that().resideInAPackage("com.jobradar.llmgateway.application..")
                .should().dependOnClassesThat().resideInAnyPackage("org.springframework.kafka..",
                        "org.springframework.jdbc..", "org.springframework.web..", "org.springframework.data..",
                        "java.sql..", "java.net.http..")
                .check(CLASSES);
    }

    @Test
    void onlyAdaptersTalkToProviders() {
        noClasses().that().resideOutsideOfPackage("com.jobradar.llmgateway.infra..")
                .should().dependOnClassesThat().resideInAnyPackage("java.net.http..")
                .check(CLASSES);
    }

    @Test
    void controllersAreNotPublic() {
        classes().that().resideInAPackage("com.jobradar.llmgateway.api..")
                .and().haveSimpleNameEndingWith("Controller")
                .should().notBePublic()
                .check(CLASSES);
    }
}
