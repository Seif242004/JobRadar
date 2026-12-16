package com.jobradar.ingestion;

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
            .importPackages("com.jobradar.ingestion");

    @Test
    void layersOnlyDependInwards() {
        layeredArchitecture().consideringOnlyDependenciesInLayers()
                .layer("api").definedBy("com.jobradar.ingestion.api..")
                .layer("application").definedBy("com.jobradar.ingestion.application..")
                .layer("domain").definedBy("com.jobradar.ingestion.domain..")
                .layer("infra").definedBy("com.jobradar.ingestion.infra..")
                .layer("config").definedBy("com.jobradar.ingestion.config..")
                .whereLayer("api").mayNotBeAccessedByAnyLayer()
                .whereLayer("infra").mayOnlyBeAccessedByLayers("config")
                .whereLayer("application").mayOnlyBeAccessedByLayers("api", "infra", "config")
                .check(CLASSES);
    }

    @Test
    void theDomainIsPlainJava() {
        classes().that().resideInAPackage("com.jobradar.ingestion.domain..")
                .should().onlyDependOnClassesThat().resideInAnyPackage("java..", "com.jobradar.ingestion.domain..",
                        "com.jobradar.contracts..")
                .check(CLASSES);
    }

    @Test
    void theApplicationDoesNotKnowHttpClientsJdbcOrJsoup() {
        noClasses().that().resideInAPackage("com.jobradar.ingestion.application..")
                .should().dependOnClassesThat().resideInAnyPackage("org.springframework.kafka..",
                        "org.springframework.jdbc..", "org.springframework.web..", "java.sql..", "java.net.http..",
                        "org.jsoup..", "tools.jackson..")
                .check(CLASSES);
    }

    @Test
    void controllersAreNotPublic() {
        classes().that().resideInAPackage("com.jobradar.ingestion.api..")
                .and().haveSimpleNameEndingWith("Controller")
                .should().notBePublic()
                .check(CLASSES);
    }
}
