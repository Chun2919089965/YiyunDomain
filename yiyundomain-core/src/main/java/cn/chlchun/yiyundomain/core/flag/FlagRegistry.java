/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.flag;

import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.FlagSpec;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/// flag 注册表。只在插件引导阶段开放注册（注册窗口），启用时调用 [#freeze] 关闭窗口并分配编号。
///
/// 线程安全：注册可能来自多个插件的引导代码。
public final class FlagRegistry {

    private final Map<FlagKey, FlagSpec> specs = new LinkedHashMap<>();
    private @Nullable FlagTable frozen;

    /// 注册一个 flag。
    ///
    /// @throws IllegalStateException    注册窗口已关闭
    /// @throws IllegalArgumentException 键已被注册
    public synchronized void register(FlagSpec spec) {
        if (frozen != null) {
            throw new IllegalStateException("flag 注册窗口已关闭，只能在引导阶段注册: " + spec.key());
        }
        if (specs.putIfAbsent(spec.key(), spec) != null) {
            throw new IllegalArgumentException("flag 已被注册: " + spec.key());
        }
    }

    public synchronized void registerAll(Collection<FlagSpec> all) {
        all.forEach(this::register);
    }

    public synchronized boolean isFrozen() {
        return frozen != null;
    }

    /// 关闭注册窗口，按 flag 树先序遍历分配编号，并应用 `flags/` 中的覆盖。只能调用一次；
    /// 之后修改 `flags/` 用 [FlagTable#withOverrides] 重新应用覆盖，编号不变。
    ///
    /// @throws IllegalStateException 已经关闭过，或者有 flag 的父节点未注册、父子种类不一致
    public synchronized FlagTable freeze(Map<FlagKey, FlagOverride> overrides) {
        if (frozen != null) {
            throw new IllegalStateException("flag 注册窗口已经关闭过");
        }
        Map<FlagKey, List<FlagSpec>> children = new HashMap<>();
        List<FlagSpec> roots = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        for (FlagSpec spec : specs.values()) {
            FlagKey parentKey = spec.parent();
            if (parentKey == null) {
                roots.add(spec);
                continue;
            }
            FlagSpec parent = specs.get(parentKey);
            if (parent == null) {
                problems.add(spec.key() + " 的父节点 " + parentKey + " 未注册");
            } else if (parent.grant()) {
                problems.add(parentKey + " 是授予型权限，不能作为分类");
            } else if (parent.kind() != spec.kind()) {
                problems.add(spec.key() + " 与父节点 " + parentKey + " 的种类不一致");
            } else {
                children.computeIfAbsent(parentKey, _ -> new ArrayList<>()).add(spec);
            }
        }
        if (!problems.isEmpty()) {
            throw new IllegalStateException("flag 树不合法: " + String.join("; ", problems));
        }

        List<FlagSpec> ordered = new ArrayList<>(specs.size());
        for (FlagSpec root : roots) {
            visit(root, children, ordered);
        }

        if (ordered.size() != specs.size()) {
            var unresolved = new java.util.LinkedHashSet<>(specs.keySet());
            ordered.forEach(spec -> unresolved.remove(spec.key()));
            throw new IllegalStateException("flag 父节点存在循环引用，受影响的权限: " + unresolved);
        }
        int size = ordered.size();
        FlagSpec[] table = new FlagSpec[size];
        int[] parents = new int[size];
        Map<FlagKey, Integer> ids = new HashMap<>();
        for (int id = 0; id < size; id++) {
            FlagSpec spec = ordered.get(id);
            table[id] = spec;
            ids.put(spec.key(), id);
            parents[id] = spec.parent() == null ? -1 : ids.get(spec.parent());
        }
        frozen = FlagTable.create(table, parents, Map.copyOf(ids), overrides);
        return frozen;
    }

    private static void visit(FlagSpec spec, Map<FlagKey, List<FlagSpec>> children, List<FlagSpec> out) {
        out.add(spec);
        for (FlagSpec child : children.getOrDefault(spec.key(), List.of())) {
            visit(child, children, out);
        }
    }
}
