package com.triagedeck.security;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * security 模块约束：不依赖业务模块；auth 是底层，api/config 才能反向依赖它。
 */
@AnalyzeClasses(packages = "com.triagedeck.security", importOptions = ImportOption.DoNotIncludeTests.class)
class SecurityArchitectureTest {

    @ArchTest
    static final ArchRule security_has_no_business_dependencies = noClasses()
            .that().resideInAPackage("com.triagedeck.security..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "com.triagedeck.alert..",
                    "com.triagedeck.audit..",
                    "com.triagedeck.ai..",
                    "com.triagedeck.notify..",
                    "com.triagedeck.app..");

    @ArchTest
    static final ArchRule auth_layer_does_not_depend_on_upper_layers = noClasses()
            .that().resideInAPackage("com.triagedeck.security.auth..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "com.triagedeck.security.api..",
                    "com.triagedeck.security.config..");
}
