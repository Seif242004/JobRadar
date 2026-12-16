package com.jobradar.matching;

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
            .importPackages("com.jobradar.matching");

    @Test
    void layersOnlyDependInwards() {
        layeredArchitecture().consideringOnlyDependenciesInLayers()
                .layer("api").definedBy("com.jobradar.matching.api..")
                .layer("application").definedBy("com.jobradar.matching.application..")
                .layer("domain").definedBy("com.jobradar.matching.domain..")
                .layer("infra").definedBy("com.jobradar.matching.infra..")
                .layer("config").definedBy("com.jobradar.matching.config..")
                .whereLayer("api").mayNotBeAccessedByAnyLayer()
                .whereLayer("infra").mayOnlyBeAccessedByLayers("config")
                .whereLayer("application").mayOnlyBeAccessedByLayers("api", "infra", "config")
                .check(CLASSES);
    }

    @Test
    void theDomainIsPlainJava() {
        classes().that().resideInAPackage("com.jobradar.matching.domain..")
                .should().onlyDependOnClassesThat().resideInAnyPackage("java..", "com.jobradar.matching.domain..",
                        "com.jobradar.contracts..")
                .check(CLASSES);
    }

    @Test
    void theApplicationDoesNotKnowHttpClientsKafkaOrJdbc() {
        // Jackson is allowed: the reranker parses the LLM's JSON verdict, which is domain logic, not transport.
        noClasses().that().resideInAPackage("com.jobradar.matching.application..")
                .should().dependOnClassesThat().resideInAnyPackage("org.springframework.kafka..",
                        "org.springframework.jdbc..", "org.springframework.web..", "java.sql..")
                .check(CLASSES);
    }

    @Test
    void controllersAreNotPublic() {
        classes().that().resideInAPackage("com.jobradar.matching.api..")
                .and().haveSimpleNameEndingWith("Controller")
                .should().notBePublic()
                .check(CLASSES);
    }
}
