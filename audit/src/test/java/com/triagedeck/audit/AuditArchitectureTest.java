package com.triagedeck.audit;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * audit 模块分层约束：api → service → repo → domain；跨模块只允许 platform / security。
 */
@AnalyzeClasses(packages = "com.triagedeck.audit", importOptions = ImportOption.DoNotIncludeTests.class)
class AuditArchitectureTest {

    @ArchTest
    static final ArchRule domain_is_independent_of_other_layers = noClasses()
            .that().resideInAPackage("com.triagedeck.audit.domain..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "com.triagedeck.audit.api..",
                    "com.triagedeck.audit.service..",
                    "com.triagedeck.audit.repo..",
                    "com.triagedeck.audit.config..");

    @ArchTest
    static final ArchRule repository_does_not_depend_on_api = noClasses()
            .that().resideInAPackage("com.triagedeck.audit.repo..")
            .should().dependOnClassesThat().resideInAPackage("com.triagedeck.audit.api..");

    @ArchTest
    static final ArchRule service_does_not_depend_on_api = noClasses()
            .that().resideInAPackage("com.triagedeck.audit.service..")
            .should().dependOnClassesThat().resideInAPackage("com.triagedeck.audit.api..");

    /**
     * 只有 service 可以直接使用 repository。
     * 已知例外：{@code AuditController} 仍直连 repo（列表/导出逻辑尚未收进 service），收编后删除该例外。
     */
    @ArchTest
    static final ArchRule only_service_uses_repository = noClasses()
            .that().resideOutsideOfPackage("com.triagedeck.audit.service..")
            .and().resideOutsideOfPackage("com.triagedeck.audit.repo..")
            .and().doNotHaveSimpleName("AuditController")
            .should().dependOnClassesThat().resideInAPackage("com.triagedeck.audit.repo..");

    @ArchTest
    static final ArchRule no_cross_module_business_dependencies = noClasses()
            .that().resideInAPackage("com.triagedeck.audit..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "com.triagedeck.alert..",
                    "com.triagedeck.ai..",
                    "com.triagedeck.notify..");
}
