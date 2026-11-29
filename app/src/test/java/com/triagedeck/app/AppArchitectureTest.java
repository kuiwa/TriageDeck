package com.triagedeck.app;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * app 只做装配（main + config）：没有任何模块可以反向依赖它，它自己也不碰 repository。
 */
@AnalyzeClasses(packages = "com.triagedeck", importOptions = ImportOption.DoNotIncludeTests.class)
class AppArchitectureTest {

    @ArchTest
    static final ArchRule nobody_depends_on_app_module = noClasses()
            .that().resideOutsideOfPackage("com.triagedeck.app..")
            .should().dependOnClassesThat().resideInAPackage("com.triagedeck.app..");

    @ArchTest
    static final ArchRule app_config_does_not_use_repositories = noClasses()
            .that().resideInAPackage("com.triagedeck.app..")
            .should().dependOnClassesThat().resideInAnyPackage("..repo..");
}
