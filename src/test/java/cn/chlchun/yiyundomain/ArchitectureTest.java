/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideOutsideOfPackages;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import java.util.concurrent.CompletableFuture;

/// 检查模块依赖方向、打包边界和核心层的状态隔离。
@AnalyzeClasses(packages = "cn.chlchun.yiyundomain", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    private static final String API = "cn.chlchun.yiyundomain.api..";
    private static final String API_PAPER = "cn.chlchun.yiyundomain.api.paper..";
    private static final String CORE = "cn.chlchun.yiyundomain.core..";
    private static final String STORAGE = "cn.chlchun.yiyundomain.storage..";
    private static final String NETWORK = "cn.chlchun.yiyundomain.network..";
    private static final String PAPER = "cn.chlchun.yiyundomain.paper..";
    private static final String MAP_ADAPTERS = "cn.chlchun.yiyundomain.paper.map.adapter..";
    private static final String NMS = "cn.chlchun.yiyundomain.nms..";
    private static final String NMS_IMPLEMENTATIONS = "cn.chlchun.yiyundomain.nms.*..";
    private static final String VELOCITY = "cn.chlchun.yiyundomain.velocity..";

    private static final String[] PAPER_PLATFORM = {"org.bukkit..", "io.papermc..", "com.destroystokyo..",
            "net.minecraft..", "com.mojang.."};
    private static final String[] VELOCITY_PLATFORM = {"com.velocitypowered.."};

    @ArchTest
    static final ArchRule sharedCodeDoesNotTouchAnyPlatform = noClasses()
            .that().resideInAnyPackage(API, CORE, STORAGE, NETWORK)
            // 事件必须是 Bukkit 事件，所以 API 里单独有一个只在 Paper 上使用的包。
            .and().resideOutsideOfPackage(API_PAPER)
            .should().dependOnClassesThat().resideInAnyPackage(PAPER_PLATFORM)
            .orShould().dependOnClassesThat().resideInAnyPackage(VELOCITY_PLATFORM)
            .orShould().dependOnClassesThat().resideInAnyPackage("net.kyori..")
            .because("共用代码在 Paper 和 Velocity 上都会加载，不能引用任何平台类");

    @ArchTest
    static final ArchRule apiDependsOnNothingElseOfTheProject = noClasses()
            .that().resideInAPackage(API)
            .should().dependOnClassesThat().resideInAnyPackage(CORE, STORAGE, NETWORK, PAPER, NMS, VELOCITY)
            .because("yiyundomain-api 以 MIT 协议发布，不能依赖 GPLv3 部分");

    @ArchTest
    static final ArchRule mapAdaptersUseOnlyPublicDomainApi = noClasses()
            .that().resideInAPackage(MAP_ADAPTERS)
            .should().dependOnClassesThat(resideInAPackage("cn.chlchun.yiyundomain..")
                    .and(resideOutsideOfPackages(API, MAP_ADAPTERS)))
            .because("内置地图适配器和第三方插件应通过同一套公开接口读取领地数据");

    @ArchTest
    static final ArchRule coreDependsOnlyOnApi = noClasses()
            .that().resideInAPackage(CORE)
            .should().dependOnClassesThat().resideInAnyPackage(STORAGE, NETWORK, PAPER, NMS, VELOCITY)
            .because("依赖方向：api ← core ← storage / network / paper / velocity");

    @ArchTest
    static final ArchRule velocityNeverTouchesPaperCode = noClasses()
            .that().resideInAPackage(VELOCITY)
            .should().dependOnClassesThat().resideInAnyPackage(PAPER, NMS)
            .orShould().dependOnClassesThat().resideInAnyPackage("org.bukkit..", "io.papermc..", "com.destroystokyo..", "net.minecraft..")
            .because("通用 jar 中 Velocity 部分不能加载任何 Paper 类");

    @ArchTest
    static final ArchRule paperNeverTouchesVelocityCode = noClasses()
            .that().resideInAnyPackage(PAPER, NMS)
            .should().dependOnClassesThat().resideInAnyPackage(VELOCITY)
            .orShould().dependOnClassesThat().resideInAnyPackage(VELOCITY_PLATFORM)
            .because("通用 jar 中 Paper 部分不能加载任何 Velocity 类");

    @ArchTest
    static final ArchRule nmsImplementationsOnlyThroughTheInterface = noClasses()
            .that().resideOutsideOfPackage(NMS_IMPLEMENTATIONS)
            .should().dependOnClassesThat().resideInAPackage(NMS_IMPLEMENTATIONS)
            .because("版本实现由 NmsSelector 按类名加载，业务代码只依赖 NmsAccess 接口");

    @ArchTest
    static final ArchRule coreHasNoMutableStaticState = fields()
            .that().areDeclaredInClassesThat().resideInAPackage(CORE)
            .and().areStatic()
            .should().beFinal()
            .because("领域核心不能有可变的静态状态，避免不同服务实例共享可变数据");

    @ArchTest
    static final ArchRule noLegacyBukkitScheduler = noClasses()
            .should().callMethod("org.bukkit.Bukkit", "getScheduler")
            .orShould().callMethod("org.bukkit.Server", "getScheduler")
            .because("Folia 没有主线程，只能使用区域、实体、全局调度器和 AsyncScheduler");

    @ArchTest
    static final ArchRule platformCodeNeverBlocksOnFutures = noClasses()
            .that().resideInAnyPackage(PAPER, NMS)
            .should().callMethod(CompletableFuture.class, "join")
            .orShould().callMethod(CompletableFuture.class, "get")
            .because("在区域线程上等待会卡住整个 Folia 区域");

    @ArchTest
    static final ArchRule onlyPaperCodeUsesTheEvents = noClasses()
            .that().resideInAnyPackage(CORE, STORAGE, NETWORK, VELOCITY)
            .should().dependOnClassesThat().resideInAPackage(API_PAPER)
            .because("api.paper 引用了 Bukkit，Velocity 上没有这些类");
}
