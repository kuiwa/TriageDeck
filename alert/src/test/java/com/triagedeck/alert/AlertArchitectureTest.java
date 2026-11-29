package com.triagedeck.alert;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * alert 模块分层约束（AGENTS.md §3 §5）：
 * api → service → repo → domain；跨模块只允许 platform / security。
 */
@AnalyzeClasses(packages = "com.triagedeck.alert", importOptions = ImportOption.DoNotIncludeTests.class)
class AlertArchitectureTest {

    @ArchTest
    static final ArchRule domain_is_independent_of_other_layers = noClasses()
            .that().resideInAPackage("com.triagedeck.alert.domain..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "com.triagedeck.alert.api..",
                    "com.triagedeck.alert.service..",
                    "com.triagedeck.alert.repo..",
                    "com.triagedeck.alert.kafka..");

    @ArchTest
    static final ArchRule repository_does_not_depend_on_api = noClasses()
            .that().resideInAPackage("com.triagedeck.alert.repo..")
            .should().dependOnClassesThat().resideInAPackage("com.triagedeck.alert.api..");

    @ArchTest
    static final ArchRule api_does_not_depend_on_repository = noClasses()
            .that().resideInAPackage("com.triagedeck.alert.api..")
            .should().dependOnClassesThat().resideInAPackage("com.triagedeck.alert.repo..");

    /** service 只允许依赖 domain/repo；唯一例外是跨模块只读端口的实现 AlertReadPortImpl。 */
    @ArchTest
    static final ArchRule service_does_not_depend_on_api_except_port_impl = noClasses()
            .that().resideInAPackage("com.triagedeck.alert.service..")
            .and().doNotHaveSimpleName("AlertReadPortImpl")
            .should().dependOnClassesThat().resideInAPackage("com.triagedeck.alert.api..");

    @ArchTest
    static final ArchRule no_cross_module_business_dependencies = noClasses()
            .that().resideInAPackage("com.triagedeck.alert..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "com.triagedeck.audit..",
                    "com.triagedeck.ai..",
                    "com.triagedeck.notify..");
}
