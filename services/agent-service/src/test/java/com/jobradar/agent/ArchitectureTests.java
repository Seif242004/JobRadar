package com.jobradar.agent;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.Architectures.layeredArchitecture;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.Test;

class ArchitectureTests {

    private static final JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.jobradar.agent");

    @Test
    void layersOnlyDependInwards() {
        layeredArchitecture().consideringOnlyDependenciesInLayers()
                .layer("api").definedBy("com.jobradar.agent.api..")
                .layer("application").definedBy("com.jobradar.agent.application..")
                .layer("domain").definedBy("com.jobradar.agent.domain..")
                .layer("infra").definedBy("com.jobradar.agent.infra..")
                .layer("config").definedBy("com.jobradar.agent.config..")
                .whereLayer("api").mayNotBeAccessedByAnyLayer()
                .whereLayer("infra").mayOnlyBeAccessedByLayers("config")
                .whereLayer("application").mayOnlyBeAccessedByLayers("api", "infra", "config")
                .check(CLASSES);
    }

    @Test
    void theDomainIsPlainJavaWithPersistenceMappings() {
        // JSON trees are part of the domain's vocabulary (tool arguments, stored results), so Jackson's
        // tree model is allowed; nothing else from a framework is.
        classes().that().resideInAPackage("com.jobradar.agent.domain..")
                .should().onlyDependOnClassesThat().resideInAnyPackage("java..", "com.jobradar.agent.domain..",
                        "com.jobradar.contracts..", "jakarta.persistence..", "org.hibernate.annotations..",
                        "org.hibernate.type..", "tools.jackson.databind..", "tools.jackson.core..")
                .check(CLASSES);
    }

    @Test
    void theApplicationDoesNotKnowHttpKafkaOrJdbc() {
        noClasses().that().resideInAPackage("com.jobradar.agent.application..")
                .should().dependOnClassesThat().resideInAnyPackage("org.springframework.kafka..",
                        "org.springframework.jdbc..", "org.springframework.web..", "org.springframework.data..",
                        "jakarta.servlet..", "java.sql..", "java.net.http..")
                .check(CLASSES);
    }

    @Test
    void theAgentLoopAndItsToolsDoNotDependOnSpring() {
        // The loop, the tools and the prompts are plain classes wired in config, testable without a context.
        noClasses().that().resideInAnyPackage("com.jobradar.agent.application.agent..",
                        "com.jobradar.agent.application.tool..", "com.jobradar.agent.application.tools..",
                        "com.jobradar.agent.application.prompt..")
                .should().dependOnClassesThat().resideInAnyPackage("org.springframework..")
                .check(CLASSES);
    }

    @Test
    void noCodeCanApproveSendOrSubmit() {
        // The agent proposes; the user approves in the web app. No port, adapter or tool may even name such
        // an action, so an injected instruction has nothing to call.
        methods().that().areDeclaredInClassesThat().resideInAnyPackage("com.jobradar.agent.application.port..",
                        "com.jobradar.agent.infra.http..", "com.jobradar.agent.application.tools..")
                .should().haveNameNotMatching("(?i).*(approve|send|submit).*")
                .check(CLASSES);
    }

    @Test
    void controllersAreNotPublic() {
        classes().that().resideInAPackage("com.jobradar.agent.api..")
                .and().haveSimpleNameEndingWith("Controller")
                .should().notBePublic()
                .check(CLASSES);
    }
}
