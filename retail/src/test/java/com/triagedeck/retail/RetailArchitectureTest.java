package com.triagedeck.retail;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/** retail 模块边界（AGENTS.md §3）：只允许依赖 platform / security。 */
@AnalyzeClasses(packages = "com.triagedeck.retail", importOptions = ImportOption.DoNotIncludeTests.class)
class RetailArchitectureTest {

    @ArchTest
    static final ArchRule no_cross_module_business_dependencies = noClasses()
            .that().resideInAPackage("com.triagedeck.retail..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "com.triagedeck.alert..",
                    "com.triagedeck.audit..",
                    "com.triagedeck.ai..",
                    "com.triagedeck.notify..",
                    "com.triagedeck.site..",
                    "com.triagedeck.learn..");

    @ArchTest
    static final ArchRule api_does_not_depend_on_repository = noClasses()
            .that().resideInAPackage("com.triagedeck.retail.api..")
            .should().dependOnClassesThat().resideInAPackage("com.triagedeck.retail.repo..");
}
