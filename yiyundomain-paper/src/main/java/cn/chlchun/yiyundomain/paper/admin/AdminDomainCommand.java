/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.admin;

import cn.chlchun.yiyundomain.core.service.Delivery;
import cn.chlchun.yiyundomain.core.service.DomainAction;
import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.Face;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.flag.FlagTable;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Member;
import cn.chlchun.yiyundomain.core.model.RuleSet;
import cn.chlchun.yiyundomain.core.query.AdminOperations;
import cn.chlchun.yiyundomain.core.rules.WorldBounds;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.core.service.DomainService;
import cn.chlchun.yiyundomain.core.service.Revision;
import cn.chlchun.yiyundomain.core.service.RuleSubject;
import cn.chlchun.yiyundomain.core.service.Services;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.paper.command.CommandInput;
import cn.chlchun.yiyundomain.paper.config.Settings;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.page.Roles;
import cn.chlchun.yiyundomain.storage.HistoryStore;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.translation.GlobalTranslator;
import org.jspecify.annotations.Nullable;

/// `/yd admin domain <领地> <操作> [参数]`：在任何一台服务器上管理任意一块领地。代理上的 `/ydnet admin` 也由它执行。
///
/// 只依赖文本输入和输出，不需要玩家在场；需要在场的 `open`、`tp`、`edit` 由命令树处理。
public final class AdminDomainCommand {

    private static final int HISTORY = 15;

    private final YiyunDomainPlatform platform;

    public AdminDomainCommand(YiyunDomainPlatform platform) {
        this.platform = platform;
    }

    /// 执行代理发来的命令。代理只有控制台和有权限的人能用，消息本身经过认证。
    ///
    /// @return 每行一个 JSON 文本组件，已经翻译好
    public CompletableFuture<List<String>> remote(Actor actor, String line, Locale locale) {
        List<Component> lines = Collections.synchronizedList(new ArrayList<>());
        return run(actor, line, _ -> true, lines::add).thenApply(_ -> lines.stream()
                .map(text -> GsonComponentSerializer.gson().serialize(GlobalTranslator.render(text, locale))).toList());
    }

    /// 一次执行。
    private final class Run {

        final Actor actor;
        final Domain domain;
        final List<String> arguments;
        final Consumer<Component> out;

        Run(Actor actor, Domain domain, List<String> arguments, Consumer<Component> out) {
            this.actor = actor;
            this.domain = domain;
            this.arguments = arguments;
            this.out = out;
        }

        CompletableFuture<Void> done() {
            return CompletableFuture.completedFuture(null);
        }

        CompletableFuture<Void> say(String key, ComponentLike... values) {
            out.accept(text(key, values));
            return done();
        }

        CompletableFuture<Void> usage(String usage) {
            return say("admin.domain.usage", arg("usage", domain.name() + " " + usage));
        }

        CompletableFuture<Void> apply(CompletableFuture<Result<Domain, List<Failure>>> change, String key, ComponentLike... values) {
            return change.handle((result, error) -> {
                if (error != null) {
                    platform.plugin().getSLF4JLogger().error("修改领地时出错", error);
                    out.accept(text("failure.internal"));
                } else if (result.isOk()) {
                    ComponentLike[] all = Arrays.copyOf(values, values.length + 1);
                    all[values.length] = arg("domain", Texts.domain(result.value()));
                    out.accept(text(key, all));
                } else {
                    out.accept(platform.failures(result.error()));
                }
                return null;
            });
        }

        /// 见过的玩家；找不到时已经说明，返回空。
        @Nullable UUID player(String name) {
            UUID found = platform.names().find(name);
            if (found == null) {
                say("command.no_player", arg("name", name));
            }
            return found;
        }

        boolean confirmed(int index) {
            return arguments.size() > index && arguments.get(index).equals("confirm");
        }
    }

    /// @param allowed 执行者能否管理这块领地
    public CompletableFuture<Void> run(Actor actor, String line, Predicate<Domain> allowed, Consumer<Component> out) {
        List<String> tokens = line.isBlank() ? List.of() : List.of(line.trim().split("\\s+"));
        Domain domain = tokens.isEmpty() ? null : platform.snapshot().byName(tokens.getFirst()).orElse(null);
        if (domain == null) {
            out.accept(text("command.no_domain", arg("name", tokens.isEmpty() ? "" : tokens.getFirst())));
            return CompletableFuture.completedFuture(null);
        }
        if (!allowed.test(domain)) {
            out.accept(text("admin.not_yours", arg("domain", Texts.domain(domain)),
                    arg("server", platform.network().displayName(domain.server()))));
            return CompletableFuture.completedFuture(null);
        }
        Run run = new Run(actor.withBypass(), domain, tokens.subList(Math.min(2, tokens.size()), tokens.size()), out);
        return execute(run, tokens.size() < 2 ? "info" : tokens.get(1).toLowerCase(Locale.ROOT));
    }

    private CompletableFuture<Void> execute(Run run, String operation) {
        DomainService domains = platform.service();
        Services services = platform.services();
        DomainId id = run.domain.id();
        List<String> arguments = run.arguments;
        String first = arguments.isEmpty() ? "" : arguments.getFirst();
        return switch (operation) {
            case "info" -> info(run);
            case "delivery" -> {
                var hold = Delivery.pending(run.domain).orElse(null);
                if (hold == null) { yield run.say("admin.delivery.clear"); }
                if (first.equals(hold.contract().toString()) && run.confirmed(1)) {
                    yield run.apply(domains.delivery(run.actor, new DomainAction.DeliveryHold(
                            id, hold.contract(), null)), "ui.saved");
                }
                run.say("admin.delivery.held", arg("provider", hold.provider()), arg("reason", hold.reason()));
                yield run.usage("delivery " + hold.contract() + " confirm");
            }
            case "members" -> members(run);
            case "rules" -> rules(run);
            case "history" -> history(run);
            case "rewind" -> rewind(run, first);
            case "rename" -> first.isEmpty() ? run.usage("rename <name>")
                    : run.apply(domains.rename(run.actor, id, first), "rename.done");
            case "transfer" -> {
                UUID target = first.isEmpty() ? null : run.player(first);
                yield target != null ? run.apply(services.sales().assign(run.actor, id, target, false), "admin.transferred")
                        : first.isEmpty() ? run.usage("transfer <player>") : run.done();
            }
            case "resize" -> resize(run);
            case "add", "remove" -> {
                UUID target = first.isEmpty() ? null : run.player(first);
                yield target == null ? first.isEmpty() ? run.usage(operation + " <player>") : run.done()
                        : operation.equals("add") ? run.apply(domains.addMember(run.actor, id, target, null,
                        null, platform.limits(run.domain)), "member.added",
                        arg("player", platform.names().name(target)), arg("role", Roles.name(platform.service().newcomer(platform.snapshot(), run.domain.owner()))))
                        : run.apply(domains.removeMember(run.actor, id, target), "member.removed",
                        arg("player", platform.names().name(target)));
            }
            case "rule" -> rule(run);
            case "keep-inactive" -> run.apply(services.inactivity().setExempt(run.actor, id, !first.equals("false")), "ui.saved");
            case "upkeep-exempt" -> run.apply(services.upkeep().setExempt(run.actor, id, !first.equals("false")), "ui.saved");
            default -> {
                AdminChange change = AdminChange.of(operation);
                yield change == null ? run.say("admin.domain.operations", arg("operations", String.join(", ", AdminOperations.NAMES)))
                        : change.isIrreversible() && !run.confirmed(0)
                        ? run.say("admin.domain.confirm", arg("command", run.domain.name() + " " + operation + " confirm"))
                        : run.apply(change.apply(platform, run.actor, run.domain), change.done());
            }
        };
    }

    private CompletableFuture<Void> info(Run run) {
        Domain domain = run.domain;
        DomainSnapshot snapshot = platform.snapshot();
        DomainRecord record = Objects.requireNonNull(snapshot.record(domain.id()));
        Cuboid b = domain.bounds();
        run.say("info.header", arg("domain", Texts.domain(domain)),
                arg("whose", text("ui.card.of", arg("owner", platform.names().name(domain.owner())))));
        Component remote = platform.network().label(domain, true);
        if (remote != null) {
            run.out.accept(remote);
        }
        run.say("admin.domain.id", arg("id", domain.id()), arg("version", domain.version()));
        String world = platform.network().worldName(domain.world());
        run.say("admin.domain.place", arg("server", platform.network().displayName(domain.server())), arg("world", world == null ? "?" : world),
                arg("from", b.minX() + ", " + (domain.isFlat() ? "−∞" : b.minY()) + ", " + b.minZ()),
                arg("to", b.maxX() + ", " + (domain.isFlat() ? "+∞" : b.maxY()) + ", " + b.maxZ()));
        run.say("info.size", arg("size", Texts.extent(domain.shape())));
        if (domain.parentId() != null) {
            run.say("info.parent", arg("domain", Texts.domain(snapshot, domain.parentId())));
        }
        run.say("info.state", arg("state", text("state." + domain.state().name().toLowerCase(Locale.ROOT))));
        Instant seen = platform.sessions().lastSeen(domain.owner());
        run.say("admin.domain.counts", arg("members", record.members().size()), arg("roles", platform.snapshot().roles(domain.owner()).roles().size()),
                arg("children", snapshot.children(domain.id()).size()),
                arg("seen", seen == null ? "?" : Texts.relative(seen, Instant.now())));
        return run.done();
    }

    private CompletableFuture<Void> members(Run run) {
        DomainRecord record = Objects.requireNonNull(platform.snapshot().record(run.domain.id()));
        run.say("member.list", arg("domain", Texts.domain(run.domain)), arg("count", record.members().size()));
        for (Member member : record.members().values()) {
            run.say("member.entry", arg("player", platform.names().name(member.player())),
                    arg("role", Roles.name(platform.snapshot(), member)),
                    arg("expires", member.expiresAt() == null ? "-" : Texts.relative(member.expiresAt(), Instant.now())));
        }
        return run.done();
    }

    private CompletableFuture<Void> rules(Run run) {
        DomainRecord record = Objects.requireNonNull(platform.snapshot().record(run.domain.id()));
        run.say("rule.list", arg("domain", Texts.domain(run.domain)));
        rules(run, text("subject.environment"), run.domain.envRules());
        rules(run, text("subject.guest"), run.domain.guestRules());
        Roles.used(platform.snapshot(), record).forEach(role -> rules(run, text("subject.role", arg("name", Roles.name(role))), role.rules()));
        record.members().values().forEach(member -> rules(run,
                text("subject.member", arg("name", platform.names().name(member.player()))), member.overrides()));
        return run.done();
    }

    private static void rules(Run run, Component subject, RuleSet rules) {
        rules.values().entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(rule ->
                run.say("rule.entry", arg("subject", subject), arg("flag", Texts.flag(rule.getKey())), arg("key", rule.getKey().path()),
                        arg("value", text("value." + rule.getValue().name().toLowerCase(Locale.ROOT)))));
    }

    private CompletableFuture<Void> history(Run run) {
        CompletableFuture<Void> done = new CompletableFuture<>();
        platform.schedulers().io("读取历史记录", () -> {
            try {
                List<HistoryStore.Line> lines = platform.history().lines(run.domain.id(), HISTORY);
                run.say("admin.history", arg("domain", Texts.domain(run.domain)), arg("count", lines.size()));
                lines.forEach(line -> run.say("admin.history_line", arg("time", Texts.relative(line.at(), Instant.now())),
                        arg("actor", line.actor()), arg("action", Texts.action(line.action())), arg("id", shortId(line)),
                        arg("origin", line.mode() == Actor.Mode.LOCAL ? Component.empty() : text("mode."
                                + line.mode().name().toLowerCase(Locale.ROOT), arg("server", platform.network().displayName(line.origin()))))));
            } finally {
                done.complete(null);
            }
        });
        return done;
    }

    /// 历史记录在命令里的编号：结尾几位是随机数。开头几位是时间，一分钟之内的记录都一样，不能用。
    private static String shortId(HistoryStore.Line line) {
        String id = line.id().toString();
        return id.substring(id.length() - 8);
    }

    /// `rewind <编号> confirm`：把内容退回到这次修改之前。编号见 `history`。
    private CompletableFuture<Void> rewind(Run run, String id) {
        if (id.isEmpty()) {
            return run.usage("rewind <id> confirm");
        }
        if (!run.confirmed(1)) {
            return run.say("admin.domain.confirm", arg("command", run.domain.name() + " rewind " + id + " confirm"));
        }
        WorldBounds height = platform.network().height(run.domain);
        if (height == null) {
            return run.say("failure.world_missing");
        }
        CompletableFuture<Void> done = new CompletableFuture<>();
        platform.schedulers().io("读取历史记录", () -> {
            CompletableFuture<Void> applied = null;
            try {
                DomainRecord record = platform.snapshot().record(run.domain.id());
                HistoryStore.Line line = platform.history().lines(run.domain.id(), HISTORY).stream()
                        .filter(candidate -> shortId(candidate).equals(id)).findFirst().orElse(null);
                Revision revision = record == null || line == null || !line.reversible() ? null : platform.history().before(record, line.id());
                applied = revision == null ? run.say("failure.no_revision") : run.apply(platform.service().rewind(run.actor, run.domain.id(),
                        record.domain().version(), revision, height), "admin.rewound");
            } finally {
                (applied == null ? run.done() : applied).whenComplete((_, _) -> done.complete(null));
            }
        });
        return done;
    }

    /// 按格数扩缩，例如 `resize east +5 north -3`。
    private CompletableFuture<Void> resize(Run run) {
        List<CommandInput.FaceStep> steps = CommandInput.steps(String.join(" ", run.arguments));
        WorldBounds height = platform.network().height(run.domain);
        if (steps.isEmpty()) {
            return run.usage("resize <east|west|up|down|south|north> <±n> …");
        }
        if (height == null) {
            return run.say("failure.world_missing");
        }
        Cuboid bounds = run.domain.bounds();
        for (CommandInput.FaceStep step : steps) {
            Face face = step.face();
            if (run.domain.isFlat() && (face == Face.UP || face == Face.DOWN)) { return run.say("failure.claim_dimension"); }
            int moved = bounds.coordinate(face) + face.direction() * step.outward();
            int opposite = bounds.coordinate(face.opposite());
            if (face.direction() * (moved - opposite) < 0) {
                return run.say("command.resize_usage");
            }
            bounds = bounds.withFace(face, moved);
        }
        return run.apply(platform.service().resize(run.actor, run.domain.id(), bounds, run.domain.version(),
                platform.limits(run.domain), height), "admin.domain.resized", arg("size", run.domain.isFlat() ? Texts.footprint(bounds) : Texts.size(bounds)));
    }

    /// `rule <flag> <allow|deny|inherit> [guest|env|player:<名称>]`。
    private CompletableFuture<Void> rule(Run run) {
        FlagTable flags = platform.snapshot().flags();
        FlagKey flag = run.arguments.isEmpty() ? null : Settings.parseFlag(run.arguments.getFirst());
        TriState value = run.arguments.size() < 2 ? null : Arrays.stream(TriState.values())
                .filter(option -> option.name().equalsIgnoreCase(run.arguments.get(1))).findFirst().orElse(null);
        if (value == null) {
            return run.usage("rule <flag> <allow|deny|inherit> [guest|env|player:<name>]");
        }
        if (flag == null || flags.id(flag) < 0) {
            return run.say("command.no_flag", arg("name", run.arguments.getFirst()));
        }
        CommandInput.SubjectText parsed = CommandInput.subject(run.arguments.size() < 3 ? "" : run.arguments.get(2));
        RuleSubject subject = switch (parsed.type()) {
            case null -> CommandInput.defaultSubject(flags.kind(flags.requireId(flag)));
            case "guest" -> new RuleSubject.Guest();
            case "env" -> new RuleSubject.Environment();
            default -> {
                UUID player = platform.names().find(parsed.name());
                yield player == null ? null : new RuleSubject.OfMember(player);
            }
        };
        return subject == null ? run.say("command.no_player",
                arg("name", parsed.name())) : run.apply(platform.service().setRule(run.actor, run.domain.id(), subject, flag, value),
                "rule.done", arg("flag", Texts.flag(flag)), arg("value", text("value." + value.name().toLowerCase(Locale.ROOT))));
    }

    /// 补全 `<领地> <操作> [参数]` 中正在输入的词。
    public List<String> suggest(String typed, Predicate<Domain> allowed) {
        String[] tokens = typed.split("\\s+", -1);
        return switch (tokens.length) {
            case 0, 1 -> platform.snapshot().records().stream().map(DomainRecord::domain)
                    .filter(domain -> domain.name().regionMatches(true, 0, tokens[0], 0, tokens[0].length()))
                    .filter(allowed).map(Domain::name).sorted().toList();
            case 2 -> AdminOperations.NAMES;
            default -> {
                if (tokens.length == 3 && AdminOperations.takesPlayer(tokens[1])) {
                    yield platform.names().startingWith(tokens[2], 50);
                }
                if (!tokens[1].equals("rule")) {
                    yield AdminOperations.arguments(tokens[1]);
                }
                yield tokens.length == 3 ? platform.snapshot().flags().keys().stream()
                        .map(key -> key.namespace().equals(FlagKey.BUILTIN_NAMESPACE) ? key.path() : key.asString()).toList()
                        : tokens.length == 4 ? List.of("allow", "deny", "inherit") : List.of("guest", "env");
            }
        };
    }
}
