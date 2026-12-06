package com.specshield.agentgate;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.specshield.agentgate.application.ApprovalService;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Module and layer rules over every production class of the application (core, mcp, playground and app are all on
 * this module's class path). auth-server has its own copy of AG-A02.
 */
class ArchitectureTest {

    private static final String ROOT = "com.specshield.agentgate";

    private static JavaClasses productionClasses;

    @BeforeAll
    static void importClasses() {
        productionClasses = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages(ROOT);
    }

    @Test
    @DisplayName("AG-A01 agentgate-mcp depends on core application services, never on core persistence")
    void mcpUsesApplicationServicesOnly() {
        noClasses()
                .that()
                .resideInAPackage(ROOT + ".mcp..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(ROOT + ".persistence..", "jakarta.persistence..", "org.springframework.data..")
                .because("MCP tools go through the same application services and policies as REST (AGENTS.md)")
                // agentgate-mcp has no classes until the MCP tools land; the rule applies from the first one.
                .allowEmptyShould(true)
                .check(productionClasses);
    }

    @Test
    @DisplayName("AG-A02 no class outside agentgate-playground uses the Anthropic SDK")
    void anthropicOnlyInPlayground() {
        noClasses()
                .that()
                .resideOutsideOfPackage(ROOT + ".playground..")
                .should()
                .dependOnClassesThat()
                .resideInAPackage("com.anthropic..")
                .because("only the playground talks to the Anthropic API (AGENTS.md)")
                .check(productionClasses);
    }

    @Test
    @DisplayName("domain depends on nothing in web, persistence, Spring or Jakarta Persistence")
    void domainIsFrameworkFree() {
        noClasses()
                .that()
                .resideInAPackage(ROOT + ".domain..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(
                        ROOT + ".web..",
                        ROOT + ".persistence..",
                        ROOT + ".mcp..",
                        "org.springframework..",
                        "jakarta.persistence..")
                .because("the domain must stay a plain Java model (AGENTS.md, architecture rules)")
                .check(productionClasses);
    }

    @Test
    @DisplayName("application depends on ports, not on web, persistence or mcp")
    void applicationUsesPorts() {
        noClasses()
                .that()
                .resideInAPackage(ROOT + ".application..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(ROOT + ".web..", ROOT + ".persistence..", ROOT + ".mcp..", "jakarta.persistence..")
                .because("persistence implements the application's ports (AGENTS.md)")
                .check(productionClasses);
    }

    @Test
    @DisplayName("web classes do not depend on persistence")
    void webDoesNotReachIntoPersistence() {
        noClasses()
                .that()
                .resideInAPackage(ROOT + ".web..")
                .should()
                .dependOnClassesThat()
                .resideInAPackage(ROOT + ".persistence..")
                .because("controllers go through the application layer, never repositories (AGENTS.md)")
                .check(productionClasses);
    }

    @Test
    @DisplayName("agent-facing modules never reach ApprovalService (only a human supervisor decides)")
    void agentsCannotReachApprovalDecisions() {
        noClasses()
                .that()
                .resideInAnyPackage(ROOT + ".mcp..", ROOT + ".playground..")
                .should()
                .dependOnClassesThat()
                .areAssignableTo(ApprovalService.class)
                .because("no tool may approve or close (AGENTS.md, section 2)")
                .allowEmptyShould(true)
                .check(productionClasses);
    }

    @Test
    @DisplayName("repositories never inherit unscoped CRUD methods (every query takes a tenant id)")
    void repositoriesAreTenantScoped() {
        noClasses()
                .that()
                .resideInAPackage(ROOT + ".persistence..")
                .should()
                .beAssignableTo(org.springframework.data.repository.CrudRepository.class)
                .orShould()
                .beAssignableTo(org.springframework.data.repository.ListCrudRepository.class)
                .orShould()
                .beAssignableTo(org.springframework.data.repository.PagingAndSortingRepository.class)
                .orShould()
                .beAssignableTo(org.springframework.data.jpa.repository.JpaRepository.class)
                .orShould()
                .beAssignableTo(org.springframework.data.repository.query.QueryByExampleExecutor.class)
                .because("findAll or findById would bypass row-level tenant filtering (AGENTS.md, rule 5)")
                .check(productionClasses);
    }

    @Test
    @DisplayName("AG-S07 agentgate-mcp makes no outbound HTTP calls, so it cannot pass a bearer token downstream")
    void mcpMakesNoHttpCalls() {
        noClasses()
                .that()
                .resideInAPackage(ROOT + ".mcp..")
                .should()
                .dependOnClassesThat()
                .resideInAnyPackage(
                        "java.net.http..",
                        "java.net",
                        "org.springframework.web.client..",
                        "org.springframework.web.reactive.function.client..",
                        "org.springframework.web.service..",
                        "org.apache.hc..",
                        "okhttp3..")
                .because("tools call application services in-process; tokens are never forwarded (MCP authorization)")
                .allowEmptyShould(true)
                .check(productionClasses);
    }
}
