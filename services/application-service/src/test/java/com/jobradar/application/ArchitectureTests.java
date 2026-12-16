package com.jobradar.application;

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
            .importPackages("com.jobradar.application");

    @Test
    void layersOnlyDependInwards() {
        layeredArchitecture().consideringOnlyDependenciesInLayers()
                .layer("api").definedBy("com.jobradar.application.api..")
                .layer("application").definedBy("com.jobradar.application.application..")
                .layer("domain").definedBy("com.jobradar.application.domain..")
                .layer("infra").definedBy("com.jobradar.application.infra..")
                .layer("config").definedBy("com.jobradar.application.config..")
                .whereLayer("api").mayNotBeAccessedByAnyLayer()
                .whereLayer("infra").mayOnlyBeAccessedByLayers("config")
                .whereLayer("application").mayOnlyBeAccessedByLayers("api", "infra", "config")
                .check(CLASSES);
    }

    @Test
    void theDomainIsPlainJavaWithPersistenceMappings() {
        classes().that().resideInAPackage("com.jobradar.application.domain..")
                .should().onlyDependOnClassesThat().resideInAnyPackage("java..", "com.jobradar.application.domain..",
                        "com.jobradar.contracts..", "jakarta.persistence..", "org.hibernate.annotations..",
                        "org.hibernate.type..")
                .check(CLASSES);
    }

    @Test
    void theApplicationDoesNotKnowHttpKafkaJdbcOrMail() {
        noClasses().that().resideInAPackage("com.jobradar.application.application..")
                .should().dependOnClassesThat().resideInAnyPackage("org.springframework.kafka..",
                        "org.springframework.jdbc..", "org.springframework.web..", "org.springframework.data..",
                        "org.springframework.mail..", "jakarta.servlet..", "jakarta.mail..", "java.sql..",
                        "java.net.http..")
                .check(CLASSES);
    }

    @Test
    void onlyTheMailAndGmailAdaptersBuildMessages() {
        noClasses().that().resideOutsideOfPackages("com.jobradar.application.infra.mail..",
                        "com.jobradar.application.infra.google..", "com.jobradar.application.config..")
                .should().dependOnClassesThat().resideInAnyPackage("jakarta.mail..", "org.springframework.mail..")
                .check(CLASSES);
    }

    @Test
    void controllersAreNotPublic() {
        classes().that().resideInAPackage("com.jobradar.application.api..")
                .and().haveSimpleNameEndingWith("Controller")
                .should().notBePublic()
                .check(CLASSES);
    }
}
