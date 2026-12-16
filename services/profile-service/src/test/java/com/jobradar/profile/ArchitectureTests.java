package com.jobradar.profile;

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
            .importPackages("com.jobradar.profile");

    @Test
    void layersOnlyDependInwards() {
        layeredArchitecture().consideringOnlyDependenciesInLayers()
                .layer("api").definedBy("com.jobradar.profile.api..")
                .layer("application").definedBy("com.jobradar.profile.application..")
                .layer("domain").definedBy("com.jobradar.profile.domain..")
                .layer("infra").definedBy("com.jobradar.profile.infra..")
                .layer("config").definedBy("com.jobradar.profile.config..")
                .whereLayer("api").mayNotBeAccessedByAnyLayer()
                .whereLayer("infra").mayOnlyBeAccessedByLayers("config")
                .whereLayer("application").mayOnlyBeAccessedByLayers("api", "infra", "config")
                .check(CLASSES);
    }

    @Test
    void theDomainIsPlainJavaWithPersistenceMappings() {
        // Entities carry their JPA/Hibernate mapping annotations; nothing else from a framework is allowed,
        // which keeps the parser, the validator and the onboarding rules unit-testable without Spring.
        classes().that().resideInAPackage("com.jobradar.profile.domain..")
                .should().onlyDependOnClassesThat().resideInAnyPackage("java..", "com.jobradar.profile.domain..",
                        "com.jobradar.contracts..", "jakarta.persistence..", "org.hibernate.annotations..",
                        "org.hibernate.type..")
                .check(CLASSES);
    }

    @Test
    void theApplicationDoesNotKnowHttpKafkaJdbcOrPdfBox() {
        noClasses().that().resideInAPackage("com.jobradar.profile.application..")
                .should().dependOnClassesThat().resideInAnyPackage("org.springframework.kafka..",
                        "org.springframework.jdbc..", "org.springframework.web..", "org.springframework.data..",
                        "jakarta.servlet..", "java.sql..", "org.apache.pdfbox..")
                .check(CLASSES);
    }

    @Test
    void onlyThePdfAdapterUsesPdfBox() {
        noClasses().that().resideOutsideOfPackage("com.jobradar.profile.infra.pdf..")
                .should().dependOnClassesThat().resideInAnyPackage("org.apache.pdfbox..")
                .check(CLASSES);
    }

    @Test
    void controllersAreNotPublic() {
        classes().that().resideInAPackage("com.jobradar.profile.api..")
                .and().haveSimpleNameEndingWith("Controller")
                .should().notBePublic()
                .check(CLASSES);
    }
}
