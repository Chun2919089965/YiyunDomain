/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.permission;

import cn.chlchun.yiyundomain.core.flag.FlagTable;
import cn.chlchun.yiyundomain.core.flag.ResolvedRules;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Member;
import cn.chlchun.yiyundomain.core.model.MemberRole;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/// 把领地的规则编译成最终结果位集。
///
/// 权限类 flag 的判定顺序：
///
/// 1. 全服禁用时普通行为放行、能力不授予；强制规则优先于领地规则
/// 2. 管理员绕过只放行普通行为（由平台层判断）
/// 3. 主人放行普通行为，主人可显式获授能力（被锁定的出租人除外）
/// 4. 成员个人覆盖：成员链上的成员记录，最近的在前
/// 5. 身份的权限：同上
/// 6. 访客规则：规则链上的领地，最近的在前
/// 7. 世界默认规则
/// 8. flag 默认值
///
/// 分类的结果由它下面的具体权限决定。环境类 flag：规则链上的环境规则 → 世界默认 → 默认值。
///
/// 一个编译器实例只在一次快照构建内使用（写线程），会缓存规则集的解析结果；不是线程安全的。
public final class AccessCompiler {

    private final FlagTable table;
    private final long[] defaults;
    private final long[] disabled;
    private final long[] all;
    private final int words;
    private final long[] grants;
    private final long[] ownerGrants;
    private final Access implicit;
    private final Map<RuleSet, ResolvedRules> resolved = new IdentityHashMap<>();

    public AccessCompiler(FlagTable table) {
        this.table = table;
        this.defaults = table.defaultBits();
        this.disabled = table.disabledBits();
        this.all = table.allBits();
        this.words = table.words();
        this.grants = table.grantBits();
        this.ownerGrants = table.ownerGrantBits();
        long[] ordinary = all.clone();
        for (int word = 0; word < words; word++) { ordinary[word] &= ~grants[word]; }
        this.implicit = enforced(ordinary);
    }

    public FlagTable table() {
        return table;
    }

    public CompiledAccess compile(Domain domain, DomainGraph graph, WorldRules world) {
        Chain chain = Chain.of(domain, graph);

        List<ResolvedRules> guestLayers = new ArrayList<>();
        List<ResolvedRules> envLayers = new ArrayList<>();
        for (Domain level : chain.ruleLevels()) {
            guestLayers.add(resolve(level.guestRules()));
            envLayers.add(resolve(level.envRules()));
        }
        if (!world.domains().isEmpty()) {
            ResolvedRules worldRules = resolve(world.domains());
            guestLayers.add(worldRules);
            envLayers.add(worldRules);
        }
        long[] guest = combine(guestLayers);
        long[] environment = combine(envLayers);

        // 成员链上每个玩家的成员记录，最近的在前。
        Map<UUID, List<Member>> records = new LinkedHashMap<>();
        for (Domain level : chain.memberLevels()) {
            for (Member member : graph.members(level.id())) {
                records.computeIfAbsent(member.player(), _ -> new ArrayList<>()).add(member);
            }
        }

        Map<UUID, Access> players = new HashMap<>();
        Access ownerAccess = privileged(guest, true);
        for (Domain level : chain.memberLevels()) {
            if (!chain.lockedOwners().contains(level.owner())) {
                players.putIfAbsent(level.owner(), ownerAccess);
            }
        }
        records.forEach((player, memberRecords) -> {
            if (chain.lockedOwners().contains(player)) {
                return;
            }
            boolean owner = players.containsKey(player);
            players.put(player, compilePlayer(memberRecords, graph, owner, ownerAccess, guest, guestLayers));
        });
        return new CompiledAccess(guest, environment, Map.copyOf(players), Affiliations.compile(graph, chain, table));
    }

    private Access compilePlayer(List<Member> memberRecords, DomainGraph graph, boolean owner, Access ownerAccess,
                                 long[] guest, List<ResolvedRules> guestLayers) {
        long deadline = Long.MAX_VALUE;
        for (Member member : memberRecords) {
            deadline = Math.min(deadline, expiry(member));
        }
        Access active = resolvePlayer(memberRecords, graph, owner, ownerAccess, guest, guestLayers);
        if (deadline == Long.MAX_VALUE) { return active; }
        long cutoff = deadline;
        var remaining = memberRecords.stream().filter(member -> expiry(member) > cutoff).toList();
        return active.until(deadline, compilePlayer(remaining, graph, owner, ownerAccess, guest, guestLayers));
    }

    private static long expiry(Member member) {
        var instant = member.expiresAt();
        if (instant == null) { return Long.MAX_VALUE; }
        try { return instant.toEpochMilli(); }
        catch (ArithmeticException overflow) { return instant.isBefore(java.time.Instant.EPOCH) ? Long.MIN_VALUE : Long.MAX_VALUE; }
    }

    private Access resolvePlayer(List<Member> memberRecords, DomainGraph graph, boolean owner, Access ownerAccess,
                                 long[] guest, List<ResolvedRules> guestLayers) {
        boolean custom = false;
        for (Member member : memberRecords) {
            custom |= member.role() != null || !member.overrides().isEmpty();
        }
        if (!custom) {
            return owner ? ownerAccess : Access.direct(guest, new long[words]);
        }
        List<ResolvedRules> layers = new ArrayList<>();
        for (Member member : memberRecords) {
            layers.add(resolve(member.overrides()));
        }
        for (Member member : memberRecords) {
            MemberRole role = graph.role(member);
            if (role != null) {
                layers.add(resolve(role.rules()));
            }
        }
        long[] specified = new long[words];
        for (ResolvedRules layer : layers) {
            for (int word = 0; word < words; word++) { specified[word] |= layer.allow()[word] | layer.deny()[word]; }
        }
        layers.addAll(guestLayers);
        long[] bits = combine(layers);
        return owner ? privileged(bits, true) : Access.direct(Arrays.equals(bits, guest) ? guest : bits, specified);
    }

    private Access privileged(long[] rules, boolean owner) {
        long[] bits = null;
        for (int word = 0; word < words; word++) {
            long explicit = grants[word] & (rules[word] | (owner ? ownerGrants[word] : 0L));
            if (explicit == 0) { continue; }
            if (implicit.full) { return implicit; }
            if (bits == null) { bits = implicit.bits.clone(); }
            bits[word] |= explicit;
        }
        return bits == null ? implicit : enforced(bits);
    }

    private Access enforced(long[] bits) {
        table.enforce(bits);
        return Arrays.equals(bits, all) ? Access.FULL : Access.of(bits);
    }

    public long[] wilderness(WorldRules world) {
        long[] bits = all.clone();
        ResolvedRules rules = resolve(world.wilderness());
        for (int word = 0; word < words; word++) {
            bits[word] &= (~rules.deny()[word] | disabled[word]) & (~grants[word] | (rules.allow()[word] & ~disabled[word]));
        }
        table.summarize(bits);
        return bits;
    }

    private ResolvedRules resolve(RuleSet rules) {
        return resolved.computeIfAbsent(rules, table::resolve);
    }

    /// 按层叠加：每个 flag 取第一个明确设置了值的层；都没有设置就用默认值。
    private long[] combine(List<ResolvedRules> layers) {
        long[] result = new long[words];
        long[] undecided = all.clone();
        for (ResolvedRules layer : layers) {
            long[] allow = layer.allow();
            long[] deny = layer.deny();
            for (int i = 0; i < words; i++) {
                result[i] |= allow[i] & undecided[i];
                undecided[i] &= ~(allow[i] | deny[i]);
            }
        }
        for (int i = 0; i < words; i++) {
            result[i] |= (defaults[i] & undecided[i]) | disabled[i];
        }
        table.enforce(result);
        return result;
    }
}
