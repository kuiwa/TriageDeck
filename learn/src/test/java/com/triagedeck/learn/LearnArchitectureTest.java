package com.triagedeck.learn;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/** learn 模块边界（AGENTS.md §3）：只允许依赖 platform / security，不能反向依赖其它业务模块。 */
@AnalyzeClasses(packages = "com.triagedeck.learn", importOptions = ImportOption.DoNotIncludeTests.class)
class LearnArchitectureTest {

    @ArchTest
    static final ArchRule no_cross_module_business_dependencies = noClasses()
            .that().resideInAPackage("com.triagedeck.learn..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "com.triagedeck.alert..",
                    "com.triagedeck.audit..",
                    "com.triagedeck.ai..",
                    "com.triagedeck.notify..",
                    "com.triagedeck.site..");

    @ArchTest
    static final ArchRule api_does_not_depend_on_repository = noClasses()
            .that().resideInAPackage("com.triagedeck.learn.api..")
            .should().dependOnClassesThat().resideInAPackage("com.triagedeck.learn.repo..");
}
