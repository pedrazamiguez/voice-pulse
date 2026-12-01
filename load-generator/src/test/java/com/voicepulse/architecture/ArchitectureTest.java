package com.voicepulse.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Architectural Invariants Verification - Load Generator")
public class ArchitectureTest extends AbstractArchitectureTest {

    @Test
    @DisplayName("Domain must NOT depend on Gatling simulation or DSL classes")
    void domainMustNotDependOnGatling() {
        noClasses()
                .that()
                .resideInAPackage("..domain..")
                .should()
                .dependOnClassesThat()
                .resideInAPackage("io.gatling..")
                .allowEmptyShould(true)
                .check(classes);
    }
}
