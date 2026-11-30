package com.triagedeck.ai;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * ai 模块约束（AGENTS.md §2.1.8 §3）：只读、且只能通过 alert 的只读端口访问告警。
 */
@AnalyzeClasses(packages = "com.triagedeck.ai", importOptions = ImportOption.DoNotIncludeTests.class)
class AiArchitectureTest {

    /** 只允许 alert.api（含 api.port 契约类型），不得触碰 alert 内部实现。 */
    @ArchTest
    static final ArchRule alert_access_is_read_only_and_via_contract = noClasses()
            .that().resideInAPackage("com.triagedeck.ai..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "com.triagedeck.alert.repo..",
                    "com.triagedeck.alert.service..",
                    "com.triagedeck.alert.kafka..",
                    "com.triagedeck.audit..",
                    "com.triagedeck.notify..",
                    "com.triagedeck.security..");

    @ArchTest
    static final ArchRule service_does_not_depend_on_api = noClasses()
            .that().resideInAPackage("com.triagedeck.ai.service..")
            .should().dependOnClassesThat().resideInAPackage("com.triagedeck.ai.api..");

    @ArchTest
    static final ArchRule domain_does_not_depend_on_upper_layers = noClasses()
            .that().resideInAPackage("com.triagedeck.ai.domain..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "com.triagedeck.ai.api..",
                    "com.triagedeck.ai.service..");
}
