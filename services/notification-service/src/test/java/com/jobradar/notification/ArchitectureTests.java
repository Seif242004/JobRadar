package com.jobradar.notification;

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
            .importPackages("com.jobradar.notification");

    @Test
    void layersOnlyDependInwards() {
        layeredArchitecture().consideringOnlyDependenciesInLayers()
                .layer("api").definedBy("com.jobradar.notification.api..")
                .layer("application").definedBy("com.jobradar.notification.application..")
                .layer("domain").definedBy("com.jobradar.notification.domain..")
                .layer("infra").definedBy("com.jobradar.notification.infra..")
                .layer("config").definedBy("com.jobradar.notification.config..")
                .whereLayer("api").mayNotBeAccessedByAnyLayer()
                .whereLayer("infra").mayOnlyBeAccessedByLayers("config")
                .whereLayer("application").mayOnlyBeAccessedByLayers("api", "infra", "config")
                .check(CLASSES);
    }

    @Test
    void theDomainIsPlainJavaWithPersistenceMappings() {
        // The alert, quiet-hours, digest and retry rules stay unit-testable without Spring.
        classes().that().resideInAPackage("com.jobradar.notification.domain..")
                .should().onlyDependOnClassesThat().resideInAnyPackage("java..", "com.jobradar.notification.domain..",
                        "com.jobradar.contracts..", "jakarta.persistence..", "org.hibernate.annotations..")
                .check(CLASSES);
    }

    @Test
    void theApplicationDoesNotKnowHttpKafkaJdbcOrMail() {
        noClasses().that().resideInAPackage("com.jobradar.notification.application..")
                .should().dependOnClassesThat().resideInAnyPackage("org.springframework.kafka..",
                        "org.springframework.jdbc..", "org.springframework.web..", "org.springframework.data..",
                        "org.springframework.mail..", "jakarta.servlet..", "java.sql..", "java.net.http..")
                .check(CLASSES);
    }

    @Test
    void channelSendersNeverUseTheStartersTokenCarryingRestClient() {
        // RestClient.Builder from the starter adds the caller's JobRadar token; it must never reach ntfy,
        // Telegram or a browser push service.
        noClasses().that().resideInAPackage("com.jobradar.notification.infra.channel..")
                .should().dependOnClassesThat().resideInAnyPackage("org.springframework.web.client..")
                .check(CLASSES);
    }

    @Test
    void onlyTheEmailAdapterUsesSpringMail() {
        noClasses().that().resideOutsideOfPackages("com.jobradar.notification.infra.channel.email..",
                        "com.jobradar.notification.config..")
                .should().dependOnClassesThat().resideInAnyPackage("org.springframework.mail..")
                .check(CLASSES);
    }

    @Test
    void controllersAreNotPublic() {
        classes().that().resideInAPackage("com.jobradar.notification.api..")
                .and().haveSimpleNameEndingWith("Controller")
                .should().notBePublic()
                .check(CLASSES);
    }
}
