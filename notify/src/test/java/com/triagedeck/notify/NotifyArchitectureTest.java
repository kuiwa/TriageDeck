package com.triagedeck.notify;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * notify 模块约束（AGENTS.md §3）：只依赖 platform（领域事件），不反向依赖业务模块。
 */
@AnalyzeClasses(packages = "com.triagedeck.notify", importOptions = ImportOption.DoNotIncludeTests.class)
class NotifyArchitectureTest {

    @ArchTest
    static final ArchRule notify_depends_only_on_platform = noClasses()
            .that().resideInAPackage("com.triagedeck.notify..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "com.triagedeck.alert..",
                    "com.triagedeck.audit..",
                    "com.triagedeck.ai..",
                    "com.triagedeck.security..",
                    "com.triagedeck.app..");
}
