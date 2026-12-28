package com.triagedeck.invest;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import org.junit.jupiter.api.Test;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;

class InvestArchitectureTest {

    private static final JavaClasses CLASSES = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("com.triagedeck.invest");

    @Test
    void should_not_depend_on_other_business_modules() {
        noClasses().that().resideInAPackage("com.triagedeck.invest..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "com.triagedeck.alert..", "com.triagedeck.audit..", "com.triagedeck.ai..",
                        "com.triagedeck.notify..", "com.triagedeck.site..", "com.triagedeck.learn..",
                        "com.triagedeck.retail..")
                .check(CLASSES);
    }

    @Test
    void should_not_let_api_depend_on_repository() {
        noClasses().that().resideInAPackage("com.triagedeck.invest.api..")
                .should().dependOnClassesThat().resideInAPackage("com.triagedeck.invest.repo..")
                .check(CLASSES);
    }
}
