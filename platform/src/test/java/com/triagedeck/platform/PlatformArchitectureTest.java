package com.triagedeck.platform;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * platform 是共享内核（AGENTS.md §3）：不得依赖任何业务模块。
 */
@AnalyzeClasses(packages = "com.triagedeck.platform", importOptions = ImportOption.DoNotIncludeTests.class)
class PlatformArchitectureTest {

    @ArchTest
    static final ArchRule platform_has_no_business_dependencies = noClasses()
            .that().resideInAPackage("com.triagedeck.platform..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "com.triagedeck.alert..",
                    "com.triagedeck.audit..",
                    "com.triagedeck.ai..",
                    "com.triagedeck.notify..",
                    "com.triagedeck.security..",
                    "com.triagedeck.app..");
}
