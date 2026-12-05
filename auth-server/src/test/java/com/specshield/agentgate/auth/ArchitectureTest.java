package com.specshield.agentgate.auth;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ArchitectureTest {

    @Test
    @DisplayName("AG-A02 no class in auth-server uses the Anthropic SDK")
    void noAnthropicInAuthServer() {
        JavaClasses classes = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("com.specshield.agentgate.auth");
        noClasses()
                .should()
                .dependOnClassesThat()
                .resideInAPackage("com.anthropic..")
                .because("only agentgate-playground talks to the Anthropic API (AGENTS.md)")
                .check(classes);
    }
}
