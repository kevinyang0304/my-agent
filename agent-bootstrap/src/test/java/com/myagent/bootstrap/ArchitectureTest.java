package com.myagent.bootstrap;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * 架构守护测试。把分层依赖约束固化为可执行断言，防止后续演进破坏六边形边界。
 */
@AnalyzeClasses(packages = "com.myagent", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule domainMustNotDependOnSpring =
            noClasses().that().resideInAPackage("com.myagent.domain..")
                    .should().dependOnClassesThat().resideInAPackage("org.springframework..")
                    .because("领域层必须保持纯净，不得绑定任何框架");

    @ArchTest
    static final ArchRule coreMustNotDependOnInfrastructure =
            noClasses().that().resideInAPackage("com.myagent.core..")
                    .should().dependOnClassesThat().resideInAPackage("com.myagent.infrastructure..")
                    .because("核心层只能依赖端口，实现由基础设施层反向注入");

    @ArchTest
    static final ArchRule apiMustNotDependOnInfrastructure =
            noClasses().that().resideInAPackage("com.myagent.api..")
                    .should().dependOnClassesThat().resideInAPackage("com.myagent.infrastructure..")
                    .because("接口层只能面向用例，不得直连具体实现");
}
