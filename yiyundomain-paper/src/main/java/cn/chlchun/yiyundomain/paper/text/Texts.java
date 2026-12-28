/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.text;

import cn.chlchun.yiyundomain.api.domain.DomainShape;
import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.Axis;
import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.core.edit.FaceStop;
import cn.chlchun.yiyundomain.core.mail.Notice;
import cn.chlchun.yiyundomain.core.model.ClaimMode;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.permission.Decision;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Function;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.minimessage.tag.standard.StandardTags;
import org.jspecify.annotations.Nullable;

/// 把核心层的结构化结果（失败原因、判定、停住原因）转换成可翻译的文本。
public final class Texts {

    private static final FlagKey ENTER = FlagKey.builtin("movement.enter");
    private static final String PREFIX = "yiyundomain.";
    /// 名称和进出消息由玩家填写，只允许颜色和样式，不允许点击、悬停等可以骗人的标签。
    private static final MiniMessage PLAYER_TEXT = MiniMessage.builder()
            .tags(TagResolver.resolver(
                    StandardTags.color(),
                    StandardTags.decorations(),
                    StandardTags.gradient(),
                    StandardTags.rainbow(),
                    StandardTags.reset()))
            .build();

    private static final Pattern PACKET_TAG = Pattern.compile("<(?=(?:image|glyph|l10n|shift|offset|global|papi)\\b)");

    private Texts() {
    }

    public static Component playerText(String source) {
        return source.indexOf('<') < 0 ? Component.text(source) : inert(PLAYER_TEXT.deserialize(source).compact());
    }

    /// CraftEngine 会在发送时替换文字里的 `<image:…>`、`<papi:…>` 等标签。玩家写的文字不应该有这个能力：
    /// 在尖括号后面插入一个不显示的字符。
    public static Component inert(Component text) {
        return text.replaceText(builder -> builder.match(PACKET_TAG).replacement("<\u200C"));
    }

    public static Component domain(Domain domain) {
        return domain.displayName() == null ? Component.text(domain.name()) : playerText(domain.displayName());
    }

    /// 是谁的领地，看的人在里面是什么身份。
    ///
    /// @param own 看的人就是主人
    public static Component whose(String owner, boolean own, Role role) {
        return own ? text("ui.card.mine") : role == Role.GUEST ? text("ui.card.of", arg("owner", owner))
                : text("ui.card.of_role", arg("owner", owner), arg("role", text("role." + role.name().toLowerCase(Locale.ROOT))));
    }

    public static Component domain(DomainSnapshot snapshot, DomainId id) {
        Domain domain = snapshot.domain(id);
        return domain == null ? Component.text(id.toString()) : domain(domain);
    }

    private static Component domains(DomainSnapshot snapshot, List<DomainId> ids) {
        return Component.join(JoinConfiguration.commas(true), ids.stream().limit(5).map(id -> domain(snapshot, id)).toList());
    }

    public static Component flag(FlagKey key) {
        // 没有单独翻译的 flag 直接显示键名。
        return Component.translatable(key.namespace() + ".flag." + key.path(), key.path());
    }

    public static Component size(DomainShape shape) {
        if (shape.flat()) { return text("ui.regions.flat", arg("count", shape.regions().size()), arg("area", shape.footprintArea())); }
        return shape.regions().size() == 1 ? size(shape.envelope()) : text("ui.regions.summary",
                arg("count", shape.regions().size()), arg("area", shape.footprintArea()), arg("volume", shape.volume()));
    }

    public static Component extent(DomainShape shape) {
        return shape.regions().size() == 1 ? extent(shape.envelope(), shape.flat() ? ClaimMode.FLAT : ClaimMode.CUBOID) : size(shape);
    }

    public static Component footprint(DomainShape shape) {
        return shape.regions().size() == 1 ? footprint(shape.envelope()) : text("format.area", arg("value", shape.footprintArea()));
    }

    public static Component size(Cuboid bounds) {
        return text("format.size", arg("length", bounds.sizeX()), arg("height", bounds.sizeY()), arg("width", bounds.sizeZ()));
    }

    /// 大小和计价用的格数：三维模式是体积，平面模式是面积。
    public static Component extent(Cuboid bounds, ClaimMode mode) {
        return text(mode == ClaimMode.CUBOID ? "ui.card.size_volume" : "ui.card.size_area", arg("size", mode == ClaimMode.FLAT ? footprint(bounds) : size(bounds)),
                arg("count", mode.measure(bounds)));
    }

    /// 从上往下看有多大。
    public static Component footprint(Cuboid bounds) {
        return text("format.flat", arg("length", bounds.sizeX()), arg("width", bounds.sizeZ()));
    }

    /// 接在"已删除""调整好了"后面，说明退了多少钱；没有退款时什么都没有。
    public static Component refunded(BigDecimal amount, Function<BigDecimal, Component> money) {
        return amount.signum() > 0 ? text("refund.done", arg("money", money.apply(amount))) : Component.empty();
    }

    /// 天、小时、分钟里最大的两个单位。
    public static Component duration(Duration duration) {
        long days = duration.toDays();
        int hours = duration.toHoursPart();
        int minutes = duration.toMinutesPart();
        if (days > 0) {
            return hours == 0 ? text("time.days", arg("days", days)) : text("time.days_hours", arg("days", days), arg("hours", hours));
        }
        return hours > 0 ? minutes == 0 ? text("time.hours", arg("hours", hours))
                : text("time.hours_minutes", arg("hours", hours), arg("minutes", minutes))
                : text("time.minutes", arg("minutes", Math.max(1, minutes)));
    }

    /// 将来或过去的时刻，写成"3 天后""2 小时前"。
    public static Component relative(Instant at, Instant now) {
        if (!at.isAfter(now) && at.plusSeconds(60).isAfter(now)) {
            return text("time.now");
        }
        return at.isBefore(now) ? text("time.ago", arg("time", duration(Duration.between(at, now))))
                : text("time.later", arg("time", duration(Duration.between(now, at))));
    }

    /// 收件箱通知。参数的类型写在值的前缀里，见 [Notice]。
    public static Component notice(YiyunDomainPlatform platform, Notice notice, Instant now) {
        return notice(platform.names()::name, platform::money, notice, now);
    }

    public static Component notice(Function<UUID, String> names, Function<BigDecimal, Component> money, Notice notice,
                                   Instant now) {
        ComponentLike[] arguments = notice.arguments().entrySet().stream()
                .map(entry -> arg(entry.getKey(), argument(names, money, entry.getValue(), now))).toArray(ComponentLike[]::new);
        return Component.translatable(notice.key(), arguments);
    }

    private static Component argument(Function<UUID, String> names, Function<BigDecimal, Component> money, String typed,
                                      Instant now) {
        int colon = typed.indexOf(':');
        String value = typed.substring(colon + 1);
        return switch (typed.substring(0, Math.max(0, colon))) {
            case "domain" -> playerText(value.substring(value.indexOf(':') + 1));
            case "player" -> Component.text(names.apply(UUID.fromString(value)));
            case "money" -> money.apply(new BigDecimal(value));
            case "time" -> relative(Instant.ofEpochMilli(Long.parseLong(value)), now);
            case "flag" -> flag(FlagKey.parse(value));
            case "term" -> Component.translatable(value);
            default -> inert(Component.text(value));
        };
    }

    /// 历史记录里的操作名。没有翻译时（例如更新的版本写下的）显示原文。
    public static Component action(String action) {
        return Component.translatable("yiyundomain.action." + action, action);
    }

    /// 同一批失败原因合并成一条消息。
    public static Component failures(DomainSnapshot snapshot, List<Failure> failures, Function<BigDecimal, Component> money) {
        return Component.join(JoinConfiguration.separator(text("failure.separator")),
                failures.stream().distinct().map(failure -> failure(snapshot, failure, money)).toList());
    }

    private static Component failure(DomainSnapshot snapshot, Failure failure, Function<BigDecimal, Component> money) {
        return switch (failure) {
            case Failure.NameInvalid(_, String reason) -> translated(reason);
            case Failure.NameTaken(String name, _) -> text("failure.name_taken", arg("name", name));
            case Failure.SizeOutOfRange(var axis, int value, int min, int max) -> text("failure.size",
                    arg("axis", axis(axis)), arg("value", value), arg("min", min),
                    arg("max", max == Integer.MAX_VALUE ? text("ui.limit.unlimited") : max));
            case Failure.HeightOutOfRange(_, _, int min, int max) -> text("failure.height", arg("min", min), arg("max", max));
            case Failure.OutsideParent(DomainId parent) -> text("failure.outside_parent", arg("domain", domain(snapshot, parent)));
            case Failure.Overlap(List<DomainId> conflicts) -> text("failure.overlap", arg("domains", domains(snapshot, conflicts)));
            case Failure.TooClose(List<DomainId> conflicts, int distance) -> text("failure.too_close",
                    arg("domains", domains(snapshot, conflicts)), arg("distance", distance));
            case Failure.DepthExceeded(_, int max) -> text("failure.depth", arg("max", max));
            case Failure.WouldOrphanChildren(List<DomainId> children) -> text("failure.orphans", arg("domains", domains(snapshot, children)));
            case Failure.LimitExceeded(var limit, long current, long max) -> text(
                    "failure.limit." + limit.name().toLowerCase(Locale.ROOT), arg("current", current), arg("max", max));
            case Failure.ProtectedArea(String source) -> text("failure.protected_area", arg("source", source));
            case Failure.ConstraintViolated(_, String reason) -> translated(reason);
            case Failure.NotFound _ -> text("failure.not_found");
            case Failure.InvalidState(DomainId id, var state) -> text("failure.state." + state.name().toLowerCase(Locale.ROOT),
                    arg("domain", domain(snapshot, id)));
            case Failure.NoPermission(DomainId id, boolean ownerOnly) -> text(
                    ownerOnly ? "failure.owner_only" : "failure.manager_only", arg("domain", domain(snapshot, id)));
            case Failure.Stale _ -> text("failure.stale");
            case Failure.InvalidRequest(String reason) -> translated(reason);
            case Failure.ServerBusy _ -> text("failure.busy");
            case Failure.ServerOffline(String server) -> text("failure.server_offline", arg("server", server));
            case Failure.NoResponse(String server) -> text("failure.no_response", arg("server", server));
            case Failure.Cancelled(String reason) -> reason.isBlank() ? text("failure.cancelled") : translated(reason);
            case Failure.StorageError _ -> text("failure.storage");
            case Failure.InsufficientFunds(BigDecimal required, BigDecimal balance) -> text("failure.funds",
                    arg("required", money.apply(required)), arg("balance", money.apply(balance)));
            case Failure.EconomyUnavailable _ -> text("failure.economy");
            case Failure.Leased(DomainId id) -> text("failure.leased", arg("domain", domain(snapshot, id)));
        };
    }

    private static Component axis(Axis axis) {
        return text("axis." + axis.name().toLowerCase(Locale.ROOT));
    }

    private static Component translated(String key) {
        return key.startsWith(PREFIX) ? text(key.substring(PREFIX.length())) : Component.translatable(key);
    }

    public static Component stop(DomainSnapshot snapshot, FaceStop stop) {
        return switch (stop) {
            case FaceStop.Neighbor(DomainId id, int distance) -> distance == 0
                    ? text("stop.neighbor", arg("domain", domain(snapshot, id)))
                    : text("stop.neighbor_distance", arg("domain", domain(snapshot, id)), arg("distance", distance));
            case FaceStop.Parent(DomainId id) -> text("stop.parent", arg("domain", domain(snapshot, id)));
            case FaceStop.Child(DomainId id) -> text("stop.child", arg("domain", domain(snapshot, id)));
            case FaceStop.MaxSize(var axis, int max) -> text("stop.max_size", arg("axis", axis(axis)), arg("max", max));
            case FaceStop.MinSize(var axis, int min) -> text("stop.min_size", arg("axis", axis(axis)), arg("min", min));
            case FaceStop.Height(int y) -> text("stop.height", arg("y", y));
            case FaceStop.AreaBudget(long max) -> text("stop.area", arg("max", max));
            case FaceStop.Balance(BigDecimal price, BigDecimal balance) -> text("stop.balance",
                    arg("price", price.toPlainString()), arg("balance", balance.toPlainString()));
            case FaceStop.Constraint(_, String reason) -> translated(reason);
        };
    }

    /// 拒绝提示，例如"✘ 你不能在 Steve 的领地 打开箱子"；鼠标移上去显示原因。
    ///
    /// @param at 所在的领地，在荒野里时为空
    public static Component denied(Titles titles, @Nullable Domain at, FlagKey flag, Decision decision) {
        if (at == null) {
            return because(text("denied.wilderness", arg("flag", flag(flag))), reason(titles.snapshot(), decision));
        }
        Component message = !flag.equals(ENTER) ? text("denied", arg("domain", titles.of(at)), arg("flag", flag(flag)))
                : titles.isNamed(at) ? text("denied.enter.named", arg("domain", titles.of(at)), arg("owner", titles.names().name(at.owner())))
                : text("denied.enter", arg("domain", titles.of(at)));
        return because(message, reason(titles.snapshot(), at, decision));
    }

    private static Component because(Component message, Component reason) {
        return message.hoverEvent(text("denied.why", arg("reason", reason)));
    }

    /// 同上，由默认值决定时说明是 `at` 没有单独设置。
    public static Component reason(DomainSnapshot snapshot, Domain at, Decision decision) {
        return decision.domain() != null || decision.landlordRestricted() ? reason(snapshot, decision)
                : text("reason." + decision.reason().name().toLowerCase(Locale.ROOT), arg("domain", domain(at)));
    }

    /// 判定的依据：由哪一层、哪块领地决定。
    public static Component reason(DomainSnapshot snapshot, Decision decision) {
        Component where = decision.domain() == null ? Component.empty() : domain(snapshot, decision.domain());
        return decision.landlordRestricted() ? text("reason.landlord")
                : text("reason." + decision.reason().name().toLowerCase(Locale.ROOT), arg("domain", where));
    }
}
