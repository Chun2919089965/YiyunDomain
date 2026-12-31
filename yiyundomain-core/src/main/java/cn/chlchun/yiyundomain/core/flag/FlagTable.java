/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.flag;

import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.FlagKind;
import cn.chlchun.yiyundomain.api.flag.FlagSpec;
import cn.chlchun.yiyundomain.api.flag.FlagVisibility;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

/// 注册窗口关闭后得到的 flag 表：每个 flag 有一个运行时整数编号，用作位集下标。不可变。
///
/// 有子项的 flag 是**分类**：只用来归类，自己没有值。领地里保存的规则只写具体的权限（见 [#expand]）；
/// 配置文件里写分类名，等于写它下面的每一项。检查一个分类，等于检查它下面的全部权限。
///
/// 编号按 flag 树的先序遍历分配，所以**分类的编号一定小于它的子项**，
/// 按编号顺序扫描一遍就能完成 flag 树的解析。
public final class FlagTable {
    private final cn.chlchun.yiyundomain.core.permission.ExternalIdentities identities =
            new cn.chlchun.yiyundomain.core.permission.ExternalIdentities();

    public cn.chlchun.yiyundomain.core.permission.ExternalIdentities identities() { return identities; }

    /// 注册时的原始信息，重新应用 `flags/` 的覆盖时以它为准。
    private final FlagSpec[] registered;
    private final FlagSpec[] specs;
    private final int[] parents;
    private final Map<FlagKey, Integer> ids;
    /// 每个 flag 下面的具体权限；不是分类时只有它自己。
    private final int[][] leaves;
    private final long[] defaults;
    private final long[] disabled;
    private final long[] grants;
    private final long[] ownerGrants;
    private final long[] all;
    private final long[] forcedAllow;
    private final long[] forcedDeny;

    private FlagTable(FlagSpec[] registered, FlagSpec[] specs, int[] parents, Map<FlagKey, Integer> ids, long[] defaults, long[] disabled,
                      long[] forcedAllow, long[] forcedDeny, long[] ownerGrants) {
        this.registered = registered;
        this.specs = specs;
        this.parents = parents;
        this.ids = ids;
        this.leaves = leaves(parents);
        this.defaults = defaults;
        this.disabled = disabled;
        this.ownerGrants = ownerGrants;
        this.grants = new long[disabled.length];
        for (int id = 0; id < specs.length; id++) {
            if (specs[id].grant()) { Bits.set(grants, id); }
        }
        this.forcedAllow = forcedAllow;
        this.forcedDeny = forcedDeny;
        this.all = Bits.ones(specs.length);
    }

    static FlagTable create(FlagSpec[] registered, int[] parents, Map<FlagKey, Integer> ids,
                            Map<FlagKey, FlagOverride> overrides) {
        int size = registered.length;
        FlagSpec[] specs = new FlagSpec[size];
        long[] defaults = new long[Bits.words(size)];
        long[] disabled = new long[Bits.words(size)];
        long[] forcedAllow = new long[disabled.length];
        long[] forcedDeny = new long[disabled.length];
        long[] ownerGrants = new long[disabled.length];
        for (int id = 0; id < size; id++) {
            FlagSpec spec = registered[id];
            FlagOverride direct = overrides.get(spec.key());
            if (spec.grant() && direct != null && direct.grantOwner()) { Bits.set(ownerGrants, id); }
            // 对分类的覆盖作用于它下面的每一项，单独写了的以单独写的为准。
            Boolean enabled = nearest(registered, parents, overrides, id, FlagOverride::enabled);
            Boolean changedDefault = nearest(registered, parents, overrides, id, FlagOverride::defaultValue);
            FlagVisibility visibility = nearest(registered, parents, overrides, id, FlagOverride::visibility);
            if (visibility != null && (visibility != FlagVisibility.ADVANCED || spec.visibility() == FlagVisibility.ADMIN)) {
                spec = new FlagSpec(spec.key(), spec.kind(), spec.parent(), spec.defaultValue(),
                        visibility, spec.icon(), spec.translationKey(), spec.grant(), spec.category());
            }
            if (changedDefault != null ? changedDefault : spec.defaultValue()) {
                Bits.set(defaults, id);
            }
            Boolean forced = nearest(registered, parents, overrides, id, FlagOverride::forced);
            if (Boolean.FALSE.equals(enabled)) {
                Bits.set(disabled, id);
            } else if (forced != null) {
                Bits.set(forced ? forcedAllow : forcedDeny, id);
            }
            specs[id] = spec;
        }
        return new FlagTable(registered, specs, parents, ids, defaults, disabled, forcedAllow, forcedDeny, ownerGrants);
    }

    private static <T> @Nullable T nearest(FlagSpec[] registered, int[] parents, Map<FlagKey, FlagOverride> overrides, int id,
                                           Function<FlagOverride, @Nullable T> field) {
        for (int current = id; current >= 0; current = parents[current]) {
            FlagOverride override = overrides.get(registered[current].key());
            T value = override == null ? null : field.apply(override);
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private static int[][] leaves(int[] parents) {
        boolean[] category = new boolean[parents.length];
        for (int parent : parents) {
            if (parent >= 0) {
                category[parent] = true;
            }
        }
        List<List<Integer>> found = new ArrayList<>();
        for (int id = 0; id < parents.length; id++) {
            found.add(new ArrayList<>());
            if (!category[id]) {
                for (int current = id; current >= 0; current = parents[current]) {
                    found.get(current).add(id);
                }
            }
        }
        return found.stream().map(list -> list.stream().mapToInt(Integer::intValue).toArray()).toArray(int[][]::new);
    }

    /// 用新的 `flags/` 覆盖生成新表（热重载）。编号保持不变，所以各处缓存的编号仍然有效；
    /// 快照要用 [cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot#reconfigure] 重新编译后才生效。
    public FlagTable withCustom(Map<FlagKey, FlagKind> definitions,
                                Map<FlagKey, FlagOverride> overrides) {
        if (definitions.isEmpty() && ids.keySet().stream().noneMatch(key -> key.namespace().equals("custom"))) {
            return withOverrides(overrides);
        }
        FlagRegistry registry = new FlagRegistry();
        for (FlagSpec spec : registered) {
            if (!spec.key().namespace().equals("custom")) { registry.register(spec); }
        }
        new java.util.TreeMap<>(definitions).forEach((key, kind) -> {
            if (!key.namespace().equals("custom")) { throw new IllegalArgumentException(key.asString()); }
            registry.register((kind == FlagKind.PRIVILEGE
                    ? FlagSpec.privilege(key) : FlagSpec.environment(key)).build());
        });
        return registry.freeze(overrides);
    }

    public boolean sameDefinitions(FlagTable other) {
        return Arrays.equals(registered, other.registered);
    }

    public FlagTable withOverrides(Map<FlagKey, FlagOverride> overrides) {
        return create(registered, parents, ids, overrides);
    }

    public int size() {
        return specs.length;
    }

    /// 位集需要的 `long` 个数。
    public int words() {
        return all.length;
    }

    /// flag 的编号；未注册时返回 -1。
    public int id(FlagKey key) {
        Integer id = ids.get(key);
        return id == null ? -1 : id;
    }

    public RuleSet registered(RuleSet rules) {
        if (ids.keySet().containsAll(rules.values().keySet())) { return rules; }
        var result = new LinkedHashMap<>(rules.values());
        result.keySet().retainAll(ids.keySet());
        return RuleSet.of(result);
    }

    /// flag 的编号。
    ///
    /// @throws IllegalArgumentException flag 未注册
    public int requireId(FlagKey key) {
        int id = id(key);
        if (id < 0) {
            throw new IllegalArgumentException("未注册的 flag: " + key);
        }
        return id;
    }

    public FlagSpec spec(int id) {
        return specs[id];
    }

    public FlagKey key(int id) {
        return specs[id].key();
    }

    public FlagKind kind(int id) {
        return specs[id].kind();
    }

    /// 是否是分类：只用来归类，自己没有值。
    public int leafCount(int id) { return leaves[id].length; }
    public int leaf(int id, int index) { return leaves[id][index]; }

    public boolean isCategory(int id) {
        return leaves[id].length != 1 || leaves[id][0] != id;
    }

    /// 一个分类下面的全部具体权限；不是分类时只有它自己。
    public List<FlagKey> leaves(FlagKey key) {
        int id = id(key);
        return id < 0 ? List.of(key) : Arrays.stream(leaves[id]).mapToObj(this::key).toList();
    }

    /// 全部分类和它们下面的具体权限。
    public Map<FlagKey, List<FlagKey>> categories() {
        Map<FlagKey, List<FlagKey>> categories = new LinkedHashMap<>();
        for (int id = specs.length - 1; id >= 0; id--) {
            // 从里到外：多层分类时，离具体权限最近的先生效。
            if (isCategory(id)) {
                categories.put(key(id), leaves(key(id)));
            }
        }
        return categories;
    }

    /// 设置一项权限。`key` 是分类时，设置它下面的每一项。
    public RuleSet with(RuleSet rules, FlagKey key, TriState value) {
        RuleSet result = rules;
        for (FlagKey leaf : leaves(key)) {
            result = result.with(leaf, value);
        }
        return result;
    }

    /// 把规则集里的分类换成它下面的每一项，已经单独写了的以单独写的为准。没有写分类时原样返回。
    public RuleSet expand(RuleSet rules) {
        if (rules.values().keySet().stream().noneMatch(key -> id(key) >= 0 && isCategory(id(key)))) {
            return rules;
        }
        RuleSet.Builder result = RuleSet.builder();
        rules.values().forEach((key, value) -> {
            int id = id(key);
            if (id < 0 || !isCategory(id)) {
                result.set(key, value);
                return;
            }
            for (int leaf : leaves[id]) {
                if (decidingAncestor(rules, leaf) == id) {
                    result.set(key(leaf), value);
                }
            }
        });
        return result.build();
    }

    /// [#expand] 的反向，只用于显示：整个分类的值都相同时合并成一条。
    public RuleSet compact(RuleSet rules) {
        RuleSet result = rules;
        for (int index = 0; index < specs.length; index++) {
            if (!isCategory(index)) { continue; }
            int[] children = leaves[index];
            TriState first = result.get(key(children[0]));
            if (!first.isSet()) { continue; }
            boolean uniform = true;
            for (int child : children) {
                if (result.get(key(child)) != first) {
                    uniform = false;
                    break;
                }
            }
            if (uniform) {
                for (int child : children) {
                    result = result.with(key(child), TriState.INHERIT);
                }
                result = result.with(key(index), first);
            }
        }
        return result;
    }

    /// 根据具体权限的结果算出分类的结果：全部允许才算允许。
    public void summarize(long[] bits) {
        for (int id = 0; id < specs.length; id++) {
            if (isCategory(id)) {
                boolean all = Arrays.stream(leaves[id]).allMatch(leaf -> Bits.test(bits, leaf));
                bits[id >> 6] = all ? bits[id >> 6] | 1L << id : bits[id >> 6] & ~(1L << id);
            }
        }
    }

    /// 所属分类的编号；没有时返回 -1。
    public int parent(int id) {
        return parents[id];
    }

    public @Nullable Boolean forced(int id) {
        if (Bits.test(forcedAllow, id)) {
            return Boolean.TRUE;
        }
        return Bits.test(forcedDeny, id) ? Boolean.FALSE : null;
    }

    public boolean locked(int id) {
        return isDisabled(id) || forced(id) != null;
    }

    public List<FlagKey> requestable(FlagKey key) {
        return leaves(key).stream().filter(leaf -> {
            int index = id(leaf);
            return index >= 0 && kind(index) == FlagKind.PRIVILEGE && !locked(index) && !spec(index).grant()
                    && spec(index).visibility() != FlagVisibility.ADMIN;
        }).toList();
    }

    public void enforce(long[] result) {
        for (int word = 0; word < result.length; word++) {
            result[word] = (result[word] | forcedAllow[word]) & ~forcedDeny[word] & ~(disabled[word] & grants[word]);
        }
        summarize(result);
    }

    public boolean isDisabled(int id) {
        return Bits.test(disabled, id);
    }

    public boolean defaultValue(int id) {
        return Bits.test(defaults, id);
    }

    /// 默认值为允许的 flag 组成的位集（副本）。
    public long[] defaultBits() {
        return defaults.clone();
    }

    /// 在全服被禁用的 flag 组成的位集（副本）。
    public long[] disabledBits() {
        return disabled.clone();
    }

    public long[] grantBits() {
        return grants.clone();
    }

    public boolean grantsOwner(int id) { return Bits.test(ownerGrants, id); }

    public long[] ownerGrantBits() { return ownerGrants.clone(); }

    /// 所有已注册 flag 组成的位集（副本）。
    public long[] allBits() {
        return all.clone();
    }

    public List<FlagKey> keys() {
        List<FlagKey> keys = new ArrayList<>(specs.length);
        for (FlagSpec spec : specs) {
            keys.add(spec.key());
        }
        return keys;
    }

    /// 把规则集解析成位集。写了分类的（只会来自配置文件），作用于没有单独写的子项。
    /// 未注册的 flag 键被忽略（但仍保留在规则集里，不会丢失）。
    public ResolvedRules resolve(RuleSet rules) {
        long[] allow = new long[words()];
        long[] deny = new long[words()];
        rules.values().forEach((key, value) -> {
            int id = id(key);
            if (id >= 0) {
                Bits.set(value == TriState.ALLOW ? allow : deny, id);
            }
        });
        for (int id = 0; id < specs.length; id++) {
            int parent = parents[id];
            if (parent < 0 || Bits.test(allow, id) || Bits.test(deny, id)) {
                continue;
            }
            if (Bits.test(allow, parent)) {
                Bits.set(allow, id);
            } else if (Bits.test(deny, parent)) {
                Bits.set(deny, id);
            }
        }
        return new ResolvedRules(allow, deny);
    }

    /// 在一个规则集里沿 flag 树向上查找第一个明确设置的祖先（包括自己）。
    /// 返回该祖先的编号；整条链都是"继承"时返回 -1。供拒绝原因说明使用。
    public int decidingAncestor(RuleSet rules, int id) {
        for (int current = id; current >= 0; current = parents[current]) {
            if (rules.get(specs[current].key()).isSet()) {
                return current;
            }
        }
        return -1;
    }

    /// 某个 flag 在规则集中按 flag 树解析后的值。
    public TriState valueOf(RuleSet rules, int id) {
        int deciding = decidingAncestor(rules, id);
        return deciding < 0 ? TriState.INHERIT : rules.get(specs[deciding].key());
    }

    @Override
    public String toString() {
        return "FlagTable[" + specs.length + " flags]";
    }
}
