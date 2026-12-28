/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.flag;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.FlagSpec;
import cn.chlchun.yiyundomain.api.flag.FlagVisibility;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.testing.Fixtures;
import java.util.Map;
import org.junit.jupiter.api.Test;

class FlagRegistryTest {

    private static final FlagKey ADDON_ROOT = FlagKey.of("myaddon", "magic");
    private static final FlagKey ADDON_CHILD = FlagKey.of("myaddon", "magic.fireball");

    @Test
    void parentsAlwaysGetSmallerIdsEvenWhenRegisteredLater() {
        FlagRegistry registry = new FlagRegistry();
        registry.register(FlagSpec.privilege(ADDON_CHILD).parent(ADDON_ROOT).build());
        registry.register(FlagSpec.privilege(ADDON_ROOT).build());
        FlagTable table = registry.freeze(Map.of());
        int root = table.requireId(ADDON_ROOT);
        int child = table.requireId(ADDON_CHILD);
        assertTrue(root < child);
        assertEquals(root, table.parent(child));
        assertEquals(-1, table.parent(root));
    }

    @Test
    void builtinTreeIsValidAndOrdered() {
        FlagTable table = Fixtures.flags();
        assertTrue(table.size() > 100, "内置 flag 数量: " + table.size());
        for (int id = 0; id < table.size(); id++) {
            assertTrue(table.parent(id) < id);
            if (table.parent(id) >= 0) {
                assertEquals(table.kind(table.parent(id)), table.kind(id));
                assertEquals(FlagVisibility.ADVANCED, table.spec(id).visibility());
            } else if (table.spec(id).grant()) {
                assertEquals(BuiltinFlags.GRANT_FLIGHT, table.key(id));
                assertEquals(FlagVisibility.ADMIN, table.spec(id).visibility());
                assertFalse(table.defaultValue(id));
            } else {
                assertEquals(FlagVisibility.BASIC, table.spec(id).visibility());
            }
        }
        assertEquals("yiyundomain.flag.container.chest", table.spec(table.requireId(BuiltinFlags.CONTAINER_CHEST)).translationKey());
    }

    @Test
    void explicitGrantsCannotBeSilentlyExpandedThroughCategories() {
        assertThrows(IllegalArgumentException.class, () -> FlagSpec.grant(ADDON_CHILD).parent(ADDON_ROOT).build());
        FlagRegistry registry = new FlagRegistry();
        registry.register(FlagSpec.grant(ADDON_ROOT).build());
        registry.register(FlagSpec.privilege(ADDON_CHILD).parent(ADDON_ROOT).build());
        assertThrows(IllegalStateException.class, () -> registry.freeze(Map.of()));
        assertFalse(Fixtures.flags().leaves(FlagKey.builtin("movement")).contains(BuiltinFlags.GRANT_FLIGHT));
    }

    @Test
    void cyclicAddonFlagsCannotSilentlyDisappear() {
        FlagRegistry registry = new FlagRegistry();
        BuiltinFlags.registerAll(registry);
        registry.register(FlagSpec.privilege(ADDON_ROOT).parent(ADDON_CHILD).build());
        registry.register(FlagSpec.privilege(ADDON_CHILD).parent(ADDON_ROOT).build());
        var error = assertThrows(IllegalStateException.class, () -> registry.freeze(Map.of()));
        assertTrue(error.getMessage().contains(ADDON_CHILD.asString()));
        assertFalse(registry.isFrozen());
    }

    @Test
    void registrationWindowClosesOnFreeze() {
        FlagRegistry registry = new FlagRegistry();
        registry.register(FlagSpec.privilege(ADDON_ROOT).build());
        registry.freeze(Map.of());
        assertTrue(registry.isFrozen());
        assertThrows(IllegalStateException.class, () -> registry.register(FlagSpec.privilege(ADDON_CHILD).build()));
        assertThrows(IllegalStateException.class, () -> registry.freeze(Map.of()));
    }

    @Test
    void rejectsDuplicatesMissingParentsAndKindMismatch() {
        FlagRegistry duplicate = new FlagRegistry();
        duplicate.register(FlagSpec.privilege(ADDON_ROOT).build());
        assertThrows(IllegalArgumentException.class, () -> duplicate.register(FlagSpec.environment(ADDON_ROOT).build()));

        FlagRegistry orphan = new FlagRegistry();
        orphan.register(FlagSpec.privilege(ADDON_CHILD).parent(ADDON_ROOT).build());
        assertThrows(IllegalStateException.class, () -> orphan.freeze(Map.of()));

        FlagRegistry mixed = new FlagRegistry();
        mixed.register(FlagSpec.environment(ADDON_ROOT).build());
        mixed.register(FlagSpec.privilege(ADDON_CHILD).parent(ADDON_ROOT).build());
        assertThrows(IllegalStateException.class, () -> mixed.freeze(Map.of()));
    }

    @Test
    void overridesDisableFlagsAndChangeDefaults() {
        FlagKey unknown = FlagKey.of("gone", "flag");
        FlagTable table = Fixtures.builtinFlags(Map.of(
                BuiltinFlags.COMBAT_PVP, FlagOverride.disabled(),
                BuiltinFlags.BUILD, FlagOverride.defaultValue(true),
                unknown, FlagOverride.disabled()));
        assertTrue(table.isDisabled(table.requireId(BuiltinFlags.COMBAT_PVP)));
        assertTrue(table.defaultValue(table.requireId(BuiltinFlags.BUILD)));
        assertTrue(table.defaultValue(table.requireId(BuiltinFlags.BUILD_PLACE)), "对分类的覆盖作用于每个子项");
        assertEquals(-1, table.id(unknown), "没有注册的权限被忽略");
    }

    @Test
    void removingAnAddonHidesOnlyItsRulesAndReinstallingRecoversThem() {
        RuleSet mixed = RuleSet.builder().deny(ADDON_CHILD).allow(BuiltinFlags.BUILD_PLACE).build();
        FlagTable absent = Fixtures.flags();
        assertEquals(Map.of(BuiltinFlags.BUILD_PLACE, TriState.ALLOW), absent.registered(mixed).values());
        assertTrue(absent.registered(RuleSet.builder().deny(ADDON_CHILD).build()).isEmpty());
        FlagRegistry registry = new FlagRegistry();
        BuiltinFlags.registerAll(registry);
        registry.register(FlagSpec.privilege(ADDON_CHILD).build());
        FlagTable restored = registry.freeze(Map.of());
        assertSame(mixed, restored.registered(mixed));
        assertEquals(TriState.DENY, restored.valueOf(mixed, restored.requireId(ADDON_CHILD)));
        assertSame(mixed, restored.withOverrides(Map.of(ADDON_CHILD, FlagOverride.disabled())).registered(mixed));
    }

    @Test
    void categoriesAreReplacedByTheirPermissions() {
        FlagTable table = Fixtures.flags();
        RuleSet rules = RuleSet.builder().deny(BuiltinFlags.BUILD).allow(BuiltinFlags.BUILD_PLACE).build();
        RuleSet expanded = table.expand(rules);
        assertEquals(TriState.INHERIT, expanded.get(BuiltinFlags.BUILD));
        assertEquals(TriState.ALLOW, expanded.get(BuiltinFlags.BUILD_PLACE), "单独写的优先");
        assertEquals(TriState.DENY, expanded.get(BuiltinFlags.BUILD_BREAK));
        assertEquals(table.leaves(BuiltinFlags.BUILD).size(), expanded.size());
        org.junit.jupiter.api.Assertions.assertSame(expanded, table.expand(expanded), "没有分类时原样返回");
        RuleSet all = table.with(rules, BuiltinFlags.BUILD, TriState.ALLOW);
        assertEquals(TriState.ALLOW, all.get(BuiltinFlags.BUILD_BREAK));
        assertFalse(table.isCategory(table.requireId(BuiltinFlags.MOVEMENT_TELEPORT)));
    }

    @Test
    void resolveInheritsFromParentWithinTheSameRuleSet() {
        FlagTable table = Fixtures.flags();
        RuleSet rules = RuleSet.builder()
                .deny(BuiltinFlags.BUILD)
                .allow(BuiltinFlags.BUILD_PLACE)
                .allow(FlagKey.of("unregistered", "flag"))
                .build();
        ResolvedRules resolved = table.resolve(rules);
        int build = table.requireId(BuiltinFlags.BUILD);
        int place = table.requireId(BuiltinFlags.BUILD_PLACE);
        int breaking = table.requireId(BuiltinFlags.BUILD_BREAK);
        int chest = table.requireId(BuiltinFlags.CONTAINER_CHEST);
        assertTrue(Bits.test(resolved.deny(), build));
        assertTrue(Bits.test(resolved.allow(), place), "子 flag 的明确设置优先");
        assertTrue(Bits.test(resolved.deny(), breaking), "未设置的子 flag 沿用父 flag");
        assertFalse(Bits.test(resolved.allow(), chest) || Bits.test(resolved.deny(), chest), "其他分支仍是继承");
        assertEquals(TriState.DENY, table.valueOf(rules, breaking));
        assertEquals(build, table.decidingAncestor(rules, breaking));
        assertEquals(1, rules.values().keySet().stream().filter(k -> k.namespace().equals("unregistered")).count(),
                "未注册的 flag 原样保留在规则集中");
    }

    /// 只用于显示：整个分类相同时合并，有一项不同就逐项列出。
    @Test
    void compactIsTheInverseOfExpand() {
        FlagTable flags = Fixtures.flags();
        FlagKey build = FlagKey.builtin("build");
        RuleSet all = flags.with(RuleSet.EMPTY, build, TriState.ALLOW);
        assertEquals(Map.of(build, TriState.ALLOW), flags.compact(all).values());
        assertEquals(all, flags.expand(flags.compact(all)));
        RuleSet mixed = all.with(FlagKey.builtin("build.break"), TriState.DENY);
        RuleSet compact = flags.compact(mixed);
        assertEquals(TriState.ALLOW, compact.get(FlagKey.builtin("build.liquid")));
        assertEquals(TriState.INHERIT, compact.get(build));
        assertEquals(mixed, flags.expand(compact));
    }
}
