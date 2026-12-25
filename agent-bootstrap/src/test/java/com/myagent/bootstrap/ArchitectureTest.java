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

    /**
     * 铁律：领域层不得依赖任何 Spring 类型。
     * <p><b>注意：</b>一旦在实体或值对象上写 @Component、@Transactional，领域对象就只能由容器构造，
     * 单元测试与跨模块复用随之失效；该断言失败即表示分层被破坏，应把框架职责移到 infrastructure 适配器，
     * 而不是放宽规则或加 because 例外。
     */
    @ArchTest
    static final ArchRule domainMustNotDependOnSpring =
            noClasses().that().resideInAPackage("com.myagent.domain..")
                    .should().dependOnClassesThat().resideInAPackage("org.springframework..")
                    .because("领域层必须保持纯净，不得绑定任何框架");

    /**
     * 铁律：agent-core 绝不依赖 agent-infrastructure。
     * <p><b>注意：</b>core 只面向端口（接口），实现由 infrastructure 反向注入；该断言失败通常意味着有人图省事
     * 直接 new 了具体实现（仓储、HTTP 客户端），会把数据库与外部依赖拖进核心用例，
     * 正确做法是新增端口并在 infrastructure 侧实现，而不是修改这条规则。
     */
    @ArchTest
    static final ArchRule coreMustNotDependOnInfrastructure =
            noClasses().that().resideInAPackage("com.myagent.core..")
                    .should().dependOnClassesThat().resideInAPackage("com.myagent.infrastructure..")
                    .because("核心层只能依赖端口，实现由基础设施层反向注入");

    /**
     * 铁律：agent-api 绝不直接依赖 agent-infrastructure。
     * <p><b>注意：</b>接口层只能调用 core 的用例，绕过用例直连仓储或模型客户端会跳过限流、事务与审计；
     * 该断言失败说明 controller 里出现了具体实现类的 import，需改为注入用例接口。
     */
    @ArchTest
    static final ArchRule apiMustNotDependOnInfrastructure =
            noClasses().that().resideInAPackage("com.myagent.api..")
                    .should().dependOnClassesThat().resideInAPackage("com.myagent.infrastructure..")
                    .because("接口层只能面向用例，不得直连具体实现");
}
