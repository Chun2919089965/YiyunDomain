/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.command;

import cn.chlchun.yiyundomain.paper.ui.page.GroupsPage;
import cn.chlchun.yiyundomain.paper.ui.page.RegionsPage;
import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.button;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;
import static io.papermc.paper.command.brigadier.Commands.argument;
import static io.papermc.paper.command.brigadier.Commands.literal;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainState;
import cn.chlchun.yiyundomain.api.domain.Face;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.FlagKind;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import cn.chlchun.yiyundomain.core.edit.FaceStop;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.model.Member;
import cn.chlchun.yiyundomain.core.model.Position;
import cn.chlchun.yiyundomain.core.permission.Role;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.core.snapshot.DomainRecord;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.paper.Permissions;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.paper.config.ConfigException;
import cn.chlchun.yiyundomain.paper.config.Settings;
import cn.chlchun.yiyundomain.paper.editor.Editor;
import cn.chlchun.yiyundomain.paper.editor.Pointer;
import cn.chlchun.yiyundomain.paper.session.PlayerSession;
import cn.chlchun.yiyundomain.paper.text.Messages;
import cn.chlchun.yiyundomain.paper.text.Texts;
import cn.chlchun.yiyundomain.paper.ui.page.CreatePage;
import cn.chlchun.yiyundomain.paper.ui.page.MainPage;
import cn.chlchun.yiyundomain.paper.ui.page.Pages;
import cn.chlchun.yiyundomain.paper.ui.page.Roles;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.argument.ArgumentTypes;
import io.papermc.paper.command.brigadier.argument.resolvers.BlockPositionResolver;
import io.papermc.paper.math.BlockPosition;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.ComponentLike;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

/// `/yd` 命令树。
///
/// 只留常用的十几条：圈地、调整、查看、传送、加人。权限、身份、交易、模板等在菜单里设置，那里能看到说明和现在的值。
///
/// 领地名可以是中文，而 Brigadier 的单词参数只接受 ASCII，所以它们总在命令末尾，用整行参数再自行拆分。
public final class DomainCommands {

    static final int MAX_SUGGESTIONS = 50;
    static final String REST = "domain";

    private final Supplier<@Nullable YiyunDomainPlatform> platforms;

    public DomainCommands(Supplier<@Nullable YiyunDomainPlatform> platforms) {
        this.platforms = platforms;
    }

    /// 一次命令执行的上下文。
    record Call(YiyunDomainPlatform platform, CommandSender sender) {

        Actor actor() {
            return sender instanceof Player player ? platform.sessions().actor(player) : Actor.console("console");
        }

        Messages messages() {
            return platform.messages();
        }

        DomainSnapshot snapshot() {
            return platform.snapshot();
        }

        String plain(Component component) {
            return messages().plain(sender, component);
        }

        /// 执行和领地无关的修改，成功后提示。
        void reply(CompletableFuture<? extends Result<?, List<Failure>>> change, String key, ComponentLike... arguments) {
            platform.respond(sender, change.thenApply(result -> result.map(_ -> true)), _ -> send(key, arguments));
        }

        void send(String key, ComponentLike... arguments) {
            messages().send(sender, key, arguments);
        }

        /// 不带前缀，接在上一条消息下面。
        void line(String key, ComponentLike... arguments) {
            messages().line(sender, text(key, arguments));
        }

        @Nullable Player player() {
            if (sender instanceof Player player) {
                return player;
            }
            send("command.players_only");
            return null;
        }

        /// 按名称查找领地；省略时用脚下的领地。找不到时已经提示过，返回 `null`。
        @Nullable Domain domain(String name) {
            if (!name.isBlank()) {
                Domain found = snapshot().byName(name.trim()).orElse(null);
                if (found == null) {
                    send("command.no_domain", arg("name", name.trim()));
                }
                return found;
            }
            Player player = player();
            if (player == null) {
                return null;
            }
            Location at = player.getLocation();
            Domain here = snapshot().at(player.getWorld().getUID(), at.getBlockX(), at.getBlockY(), at.getBlockZ());
            if (here == null) {
                send("command.not_in_domain");
            }
            return here;
        }

        /// 在线或来过服务器的玩家。不查询 Mojang。
        @Nullable UUID target(String name) {
            Player online = platform.plugin().getServer().getPlayerExact(name);
            if (online != null) {
                return online.getUniqueId();
            }
            UUID known = platform.names().find(name);
            if (known == null) {
                OfflinePlayer cached = platform.plugin().getServer().getOfflinePlayerIfCached(name);
                known = cached == null ? null : cached.getUniqueId();
            }
            if (known == null) {
                send("command.no_player", arg("name", name));
            }
            return known;
        }

        void apply(CompletableFuture<Result<Domain, List<Failure>>> change, String key,
                   ComponentLike... arguments) {
            platform.respond(sender, change, domain -> {
                ComponentLike[] all = Arrays.copyOf(arguments, arguments.length + 1);
                all[arguments.length] = arg("domain", Texts.domain(domain));
                send(key, all);
            });
        }
    }

    @FunctionalInterface
    interface Handler {
        void run(Call call, CommandContext<CommandSourceStack> context) throws CommandSyntaxException;
    }

    Command<CommandSourceStack> run(Handler handler) {
        return context -> {
            YiyunDomainPlatform platform = platforms.get();
            CommandSender sender = context.getSource().getSender();
            if (platform == null) {
                sender.sendMessage(Component.text("YiyunDomain is not running"));
                return 0;
            }
            var path = context.getNodes().stream().map(parsed -> parsed.getNode())
                    .filter(node -> node instanceof com.mojang.brigadier.tree.LiteralCommandNode<?>)
                    .map(com.mojang.brigadier.tree.CommandNode::getName).toList();
            if (path.contains("admin")) {
                platform.journal().record(sender instanceof Player player ? player.getUniqueId().toString() : sender.getName(),
                        String.join(".", path), "requested");
            }
            handler.run(new Call(platform, sender), context);
            return Command.SINGLE_SUCCESS;
        };
    }

    @FunctionalInterface
    interface PlayerHandler {
        void run(Call call, Player player, CommandContext<CommandSourceStack> context) throws CommandSyntaxException;
    }

    Command<CommandSourceStack> runPlayer(BiConsumer<Call, Player> handler) {
        return runPlayerContext((call, player, _) -> handler.accept(call, player));
    }

    Command<CommandSourceStack> runPlayerContext(PlayerHandler handler) {
        return run((call, context) -> {
            Player player = call.player();
            if (player != null) {
                handler.run(call, player, context);
            }
        });
    }

    @Nullable YiyunDomainPlatform platform() {
        return platforms.get();
    }

    static Predicate<CommandSourceStack> permission(String node) {
        return source -> source.getSender().hasPermission(node);
    }

    static String string(CommandContext<CommandSourceStack> context, String name) {
        return StringArgumentType.getString(context, name);
    }

    // ———————————————————————— 参数与补全 ————————————————————————

    /// 末尾可省略的领地参数：同一个处理器注册两次，省略时传入空字符串。
    <T extends ArgumentBuilder<CommandSourceStack, T>> T withDomain(T node, DomainHandler handler) {
        return node.executes(run((call, context) -> withDomain(call, "", domain -> handler.run(call, context, domain))))
                .then(domainArgument().executes(run((call, context) ->
                        withDomain(call, string(context, REST), domain -> handler.run(call, context, domain)))));
    }

    static void withDomain(Call call, String name, DomainConsumer consumer) throws CommandSyntaxException {
        Domain domain = call.domain(name);
        if (domain != null) {
            consumer.accept(domain);
        }
    }

    @FunctionalInterface
    interface DomainHandler {
        void run(Call call, CommandContext<CommandSourceStack> context, Domain domain) throws CommandSyntaxException;
    }

    @FunctionalInterface
    interface DomainConsumer {
        void accept(Domain domain) throws CommandSyntaxException;
    }

    RequiredArgumentBuilder<CommandSourceStack, String> domainArgument() {
        return argument(REST, StringArgumentType.greedyString()).suggests(domains(_ -> true));
    }

    private SuggestionProvider<CommandSourceStack> domains(Predicate<Domain> filter) {
        return suggest((platform, context) -> visibleDomains(platform, context.getSource().getSender(), filter,
                lastWord(context.getInput())));
    }

    /// 玩家只补全和自己有关的领地；管理员和控制台补全全部。
    ///
    /// @param prefix 名称的开头。先用它筛选：领地可能有上万块，而每输入一个字就要补全一次
    static List<String> visibleDomains(YiyunDomainPlatform platform, CommandSender sender, Predicate<Domain> filter, String prefix) {
        DomainSnapshot snapshot = platform.snapshot();
        boolean all = !(sender instanceof Player) || Permissions.isAdmin(sender);
        return snapshot.records().stream().map(DomainRecord::domain)
                .filter(domain -> domain.name().regionMatches(true, 0, prefix, 0, prefix.length())).filter(filter)
                .filter(domain -> all || Role.of(snapshot, domain, ((Player) sender).getUniqueId()).atLeast(Role.MEMBER))
                .map(Domain::name).sorted().toList();
    }

    /// 正在输入的最后一个词。
    static String lastWord(String input) {
        return input.substring(input.lastIndexOf(' ') + 1);
    }

    @FunctionalInterface
    interface Candidates {
        List<String> list(YiyunDomainPlatform platform, CommandContext<CommandSourceStack> context);
    }

    /// 补全正在输入的最后一个词。
    SuggestionProvider<CommandSourceStack> suggest(Candidates candidates) {
        return (context, builder) -> {
            YiyunDomainPlatform platform = platforms.get();
            if (platform == null) {
                return builder.buildFuture();
            }
            int lastSpace = builder.getRemaining().lastIndexOf(' ');
            SuggestionsBuilder word = lastSpace < 0 ? builder : builder.createOffset(builder.getStart() + lastSpace + 1);
            String prefix = word.getRemaining().toLowerCase(Locale.ROOT);
            candidates.list(platform, context).stream().filter(value -> value.toLowerCase(Locale.ROOT).startsWith(prefix))
                    .limit(MAX_SUGGESTIONS).forEach(word::suggest);
            return word.buildFuture();
        };
    }

    RequiredArgumentBuilder<CommandSourceStack, String> playerArgument() {
        return argument("player", StringArgumentType.word()).suggests((context, builder) -> {
            YiyunDomainPlatform platform = platforms.get();
            if (platform != null) {
                platform.names().startingWith(builder.getRemaining(), MAX_SUGGESTIONS).forEach(builder::suggest);
            }
            return builder.buildFuture();
        });
    }

    RequiredArgumentBuilder<CommandSourceStack, Key> flagArgument() {
        return argument("flag", ArgumentTypes.key()).suggests(suggest((platform, _) -> platform.snapshot().flags().keys()
                .stream().map(key -> key.namespace().equals(FlagKey.BUILTIN_NAMESPACE) ? key.path() : key.asString()).toList()));
    }

    /// 键参数省略命名空间时得到 `minecraft`，这里视为内置 flag。
    static @Nullable FlagKey flag(Call call, CommandContext<CommandSourceStack> context) {
        Key key = context.getArgument("flag", Key.class);
        FlagKey flag = Settings.parseFlag(
                key.namespace().equals(Key.MINECRAFT_NAMESPACE) ? key.value() : key.asString());
        if (flag == null || call.snapshot().flags().id(flag) < 0) {
            call.send("command.no_flag", arg("name", key.value()));
            return null;
        }
        return flag;
    }

    // ———————————————————————— 命令树 ————————————————————————

    public LiteralCommandNode<CommandSourceStack> build() {
        LiteralArgumentBuilder<CommandSourceStack> root = literal("yd").requires(permission(Permissions.USE))
                .executes(run((call, _) -> {
                    if (call.sender() instanceof Player player) {
                        call.platform().ui().open(player, new MainPage());
                    } else {
                        HelpMenu.show(call, HelpMenu.Section.START);
                    }
                }))
                .then(help())
                .then(literal("language").executes(runPlayer((call, player) -> language(call, player, "")))
                        .then(argument("language", StringArgumentType.word()).suggests(suggest((platform, _) -> platform.messages().languages()))
                                .executes(runPlayerContext((call, player, context) -> language(call, player, string(context, "language"))))))
                .then(literal("version").executes(run((call, _) -> call.send("ops.version",
                        arg("version", call.platform().plugin().getPluginMeta().getVersion()),
                        arg("api", cn.chlchun.yiyundomain.api.YiyunDomainApi.API_LEVEL)))))
                .then(literal("wand").requires(permission(Permissions.WAND)).executes(runPlayer((call, player) ->
                        call.platform().editor().giveWand(player))))
                .then(literal("group").executes(runPlayer((call, player) ->
                        GroupsPage.open(call.platform(), player))))
                .then(withDomain(literal("region"), (call, _, domain) -> {
                    Player player = call.player();
                    if (player != null) { call.platform().ui().open(player, new RegionsPage(domain.id())); }
                }))
                .then(select()).then(create()).then(resize()).then(delete()).then(rename())
                .then(withDomain(literal("info"), (call, _, domain) -> info(call, domain)))
                .then(literal("list").executes(runPlayer((call, player) -> list(call, player.getUniqueId())))
                        .then(playerArgument().requires(permission(Permissions.ADMIN)).executes(run((call, context) -> {
                            UUID target = call.target(string(context, "player"));
                            if (target != null) {
                                list(call, target);
                            }
                        }))))
                .then(teleport()).then(setTeleport()).then(member()).then(accessCommand("team")).then(accessCommand("access")).then(admin());
        new MenuCommands(this).addTo(root);
        new CommunityCommands(this).addTo(root);
        return root.build();
    }

    private static void language(Call call, Player player, String language) {
        var sessions = call.platform().sessions();
        var languages = call.messages().languages();
        if (languages.contains(language)) {
            sessions.preferences(player, sessions.of(player).preferences().withLanguage(language));
        }
        call.send("ops.language", arg("current", sessions.of(player).preferences().language()), arg("available", String.join(", ", languages)));
    }

    private LiteralArgumentBuilder<CommandSourceStack> help() {
        var root = literal("help").executes(run((call, _) -> HelpMenu.show(call, HelpMenu.Section.START)));
        for (var section : HelpMenu.Section.values()) {
            root.then(literal(section.id()).requires(source -> HelpMenu.forSender(source.getSender()).visible(section))
                    .executes(run((call, _) -> HelpMenu.show(call, section))));
        }
        return root;
    }

    // ———————————————————————— 圈地 ————————————————————————

    private LiteralArgumentBuilder<CommandSourceStack> select() {
        return literal("select").requires(permission(Permissions.CREATE))
                .executes(runPlayer((call, player) -> {
                    if (call.platform().sessions().of(player).editor().selection() == null) {
                        call.messages().fail(call.sender(), call.platform().editor().nothingSelected(player));
                    } else {
                        call.platform().editor().panel(player);
                    }
                }))
                .then(literal("around").then(argument("radius", IntegerArgumentType.integer(1, 10_000))
                        .executes(runPlayerContext((call, player, context) -> {
                            Editor editor = call.platform().editor();
                            if (editor.around(player, IntegerArgumentType.getInteger(context, "radius"))) { editor.panel(player); }
                        }))))
                .then(argument("from", ArgumentTypes.blockPosition()).then(argument("to", ArgumentTypes.blockPosition())
                        .executes(runPlayerContext((call, player, context) -> {
                            Editor editor = call.platform().editor();
                            if (editor.select(player, selection(context))) { editor.panel(player); }
                        }))
                        .then(literal("bounded").executes(runPlayerContext((call, player, context) ->
                                call.platform().editor().selectBounded(player, selection(context)))))));
    }

    private static Cuboid selection(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        BlockPosition first = context.getArgument("from", BlockPositionResolver.class).resolve(context.getSource());
        BlockPosition second = context.getArgument("to", BlockPositionResolver.class).resolve(context.getSource());
        return Cuboid.ofCorners(first.blockX(), first.blockY(), first.blockZ(), second.blockX(), second.blockY(), second.blockZ());
    }

    private LiteralArgumentBuilder<CommandSourceStack> create() {
        return literal("create").requires(permission(Permissions.CREATE))
                .executes(runPlayer((call, player) -> call.platform().ui().open(player, new CreatePage())))
                .then(argument("name", StringArgumentType.greedyString()).executes(run((call, context) -> {
                    Player player = call.player();
                    if (player != null) {
                        call.platform().editor().create(player, string(context, "name").trim());
                    }
                })));
    }

    // ———————————————————————— 扩缩 ————————————————————————

    private LiteralArgumentBuilder<CommandSourceStack> resize() {
        LiteralArgumentBuilder<CommandSourceStack> root = literal("resize")
                .executes(runPlayer((call, player) -> {
                    if (call.platform().sessions().of(player).editor().edit() != null) {
                        call.platform().editor().panel(player);
                        return;
                    }
                    Domain domain = call.domain("");
                    if (domain != null && call.platform().editor().begin(player, domain)) {
                        call.platform().editor().panel(player);
                    }
                }));
        resizeStep(root, "max", (session, limits) -> {
            session.fit(limits);
            return null;
        });
        resizeStep(root, "height", Editor::fullHeight);
        resizeStep(root, "undo", (session, _) -> {
            session.undo();
            return null;
        });
        resizeStep(root, "redo", (session, _) -> {
            session.redo();
            return null;
        });
        return root
                .then(literal("confirm").executes(runPlayer((call, player) -> call.platform().editor().commit(player))))
                .then(literal("cancel").executes(runPlayer((call, player) -> call.platform().editor().cancel(player))))
                .then(literal("look").then(argument("amount", StringArgumentType.greedyString()).executes(run((call, context) -> {
                    Player player = call.player();
                    Integer amount = CommandInput.integer(string(context, "amount").trim());
                    if (amount == null) {
                        call.send("command.resize_usage");
                    } else if (player != null) {
                        edit(call, player, (session, limits) -> {
                            Face face = Pointer.face(player, session, limits.flat());
                            if (face == null) {
                                call.send("edit.no_face");
                                return null;
                            }
                            return session.push(face, amount, limits);
                        });
                    }
                }))))
                .then(literal("set").then(argument("face", StringArgumentType.word())
                        .suggests(suggest((_, _) -> List.of("east", "west", "south", "north", "up", "down")))
                        .then(argument("coordinate", IntegerArgumentType.integer()).executes(run((call, context) -> {
                            Player player = call.player();
                            Face face = CommandInput.face(string(context, "face"));
                            if (face == null) {
                                call.send("command.resize_usage");
                            } else if (player != null) {
                                edit(call, player, (session, limits) ->
                                        session.moveTo(face, IntegerArgumentType.getInteger(context, "coordinate"), limits));
                            }
                        })))))
                .then(argument("steps", StringArgumentType.greedyString())
                        .suggests(suggest((_, _) -> List.of("east", "west", "south", "north", "up", "down")))
                        .executes(run((call, context) -> {
                            Player player = call.player();
                            if (player != null && string(context, "steps").equals("rebase")) {
                                // 只由聊天栏里的按钮使用，所以不出现在补全里。
                                call.platform().editor().rebase(player);
                                return;
                            }
                            List<CommandInput.FaceStep> steps = CommandInput.steps(string(context, "steps"));
                            if (steps.isEmpty()) {
                                call.send("command.resize_usage");
                            } else if (player != null) {
                                edit(call, player, (session, limits) -> {
                                    FaceStop stop = null;
                                    for (CommandInput.FaceStep step : steps) {
                                        FaceStop reached = session.push(step.face(), step.outward(), limits);
                                        stop = reached == null ? stop : reached;
                                    }
                                    return stop;
                                });
                            }
                        })));
    }

    private void resizeStep(LiteralArgumentBuilder<CommandSourceStack> root, String name, Editor.Operation operation) {
        root.then(literal(name).executes(runPlayer((call, player) -> edit(call, player, operation))));
    }

    /// 没有在编辑时，先对脚下的领地开始编辑。每次修改后在聊天栏显示结果，不拿圈地工具也能看到。
    private static void edit(Call call, Player player, Editor.Operation operation) {
        Editor editor = call.platform().editor();
        PlayerSession session = call.platform().sessions().of(player);
        if (session.editor().edit() == null && session.editor().selection() == null) {
            Domain domain = call.domain("");
            if (domain == null || !editor.begin(player, domain)) {
                return;
            }
        }
        editor.modify(player, (edit, limits) -> {
            FaceStop stop = operation.apply(edit, limits);
            if (stop != null) {
                call.messages().send(player, Texts.stop(call.snapshot(), stop));
            }
            return stop;
        });
        editor.panel(player);
    }

    // ———————————————————————— 删除、改名、列表 ————————————————————————

    private LiteralArgumentBuilder<CommandSourceStack> delete() {
        return literal("delete").then(domainArgument().executes(run((call, context) -> confirmed(call, string(context, REST),
                "/yd delete ", "delete.confirm", domain -> {
                    YiyunDomainPlatform platform = call.platform();
                    Component refund = Texts.refunded(platform.service().deleteRefund(call.snapshot(), call.actor(), domain).amount(), platform::money);
                    platform.respond(call.sender(), platform.service().delete(call.actor(), domain.id()), deleted ->
                            call.messages().send(call.sender(), text("delete.done", arg("domain", Texts.domain(deleted))).append(refund)));
                }))));
    }

    /// 危险操作要在末尾加 `confirm` 再执行一次。
    static void confirmed(Call call, String input, String command, String question,
                                  Consumer<Domain> action) {
        List<String> tokens = CommandInput.split(input);
        boolean confirmed = tokens.size() == 2 && tokens.get(1).equals("confirm");
        Domain domain = call.domain(tokens.isEmpty() ? "" : confirmed || tokens.size() == 1 ? tokens.getFirst() : input);
        if (domain == null) {
            return;
        }
        if (confirmed) {
            action.accept(domain);
        } else {
            call.messages().send(call.sender(), text(question, arg("domain", Texts.domain(domain)),
                    arg("children", call.snapshot().children(domain.id()).size())).append(Component.space())
                    .append(text("button.confirm").clickEvent(ClickEvent.runCommand(command + domain.name() + " confirm"))));
        }
    }

    private LiteralArgumentBuilder<CommandSourceStack> rename() {
        return literal("rename").then(argument("names", StringArgumentType.greedyString()).suggests(domains(_ -> true))
                .executes(run((call, context) -> {
                    List<String> names = CommandInput.split(string(context, "names"));
                    if (names.size() > 2) {
                        call.send("command.rename_usage");
                        return;
                    }
                    Domain domain = call.domain(names.size() == 2 ? names.getFirst() : "");
                    if (domain != null) {
                        call.apply(call.platform().service().rename(call.actor(), domain.id(), names.getLast()), "rename.done");
                    }
                })));
    }

    /// 领地信息；玩家还能看到自己在这里的权限。
    private static void info(Call call, Domain domain) {
        DomainSnapshot snapshot = call.platform().snapshot();
        Player player = call.sender() instanceof Player sender ? sender : null;
        Role role = player == null ? Role.GUEST : Role.of(snapshot, domain, player.getUniqueId());
        call.send("info.header", arg("domain", Texts.domain(domain)), arg("whose", Texts.whose(call.platform().names().name(domain.owner()),
                player != null && domain.owner().equals(player.getUniqueId()), role)));
        call.line("info.size", arg("size", Texts.extent(domain.shape())));
        if (domain.parentId() != null) {
            call.line("info.parent", arg("domain", Texts.domain(snapshot, domain.parentId())));
        }
        if (domain.state() != DomainState.ACTIVE) {
            call.line("info.state", arg("state", text("state." + domain.state().name().toLowerCase(Locale.ROOT))));
        }
        if (player == null) {
            return;
        }
        List<Component> flags = new ArrayList<>();
        for (FlagKey key : snapshot.flags().keys()) {
            int id = snapshot.flags().requireId(key);
            // 只列分类，细项在菜单里看。绿色全部可以，黄色部分可以，红色都不行。
            if (snapshot.flags().parent(id) < 0 && snapshot.flags().kind(id) == FlagKind.PRIVILEGE) {
                List<FlagKey> leaves = snapshot.flags().leaves(key);
                long allowed = leaves.stream().filter(leaf -> snapshot.explainPrivilege(domain, player.getUniqueId(), leaf).allowed()).count();
                flags.add(Texts.flag(key).color(allowed == leaves.size() ? NamedTextColor.GREEN : allowed == 0 ? NamedTextColor.RED : NamedTextColor.YELLOW));
            }
        }
        call.line("info.permissions", arg("flags", Component.join(JoinConfiguration.spaces(), flags)));
        List<Component> buttons = new ArrayList<>(List.of(Component.text(" "), button("button.manage", "/yd menu " + domain.name()),
                button("button.border", "/yd border " + domain.name())));
        if (player.hasPermission(Permissions.TELEPORT)) {
            buttons.add(button("button.teleport", "/yd tp " + domain.name()));
        }
        call.messages().line(player, Component.join(JoinConfiguration.spaces(), buttons));
    }

    private static void list(Call call, UUID owner) {
        List<Domain> domains = call.snapshot().ownedBy(owner);
        call.send("list.header", arg("player", call.platform().names().name(owner)), arg("count", domains.size()));
        domains.forEach(domain -> listLine(call, domain));
    }

    private static void listLine(Call call, Domain domain) {
        call.messages().line(call.sender(), text("list.entry", arg("domain", Texts.domain(domain)),
                arg("size", Texts.size(domain.shape())), arg("state", text("state." + domain.state().name().toLowerCase(Locale.ROOT))))
                .clickEvent(ClickEvent.runCommand("/yd info " + domain.name())));
    }

    // ———————————————————————— 传送 ————————————————————————

    private LiteralArgumentBuilder<CommandSourceStack> teleport() {
        return literal("tp").requires(permission(Permissions.TELEPORT)).then(domainArgument().executes(run((call, context) -> {
            Player player = call.player();
            Domain domain = player == null ? null : call.domain(string(context, REST));
            if (player != null && domain != null) {
                call.platform().teleports().start(player, domain);
            }
        })));
    }

    private LiteralArgumentBuilder<CommandSourceStack> setTeleport() {
        return withDomain(literal("settp"), (call, _, domain) -> {
            Player player = call.player();
            if (player == null) {
                return;
            }
            Location at = player.getLocation();
            if (!player.getWorld().getUID().equals(domain.world())) {
                call.send("command.not_in_domain");
                return;
            }
            call.apply(call.platform().service().setTeleport(call.actor(), domain.id(),
                    new Position(at.getX(), at.getY(), at.getZ(), at.getYaw(), at.getPitch())), "settp.done");
        });
    }

    /// 不带参数的命令：打开脚下领地的对应页面。
    Command<CommandSourceStack> openPage(String page, Role required) {
        return runPlayer((call, player) -> {
            Domain domain = call.domain("");
            if (domain != null && allowed(call, player, domain, required)) {
                call.platform().ui().open(player, Pages.of(page, domain.id()));
            }
        });
    }

    /// 身份不够时说明原因。
    static boolean allowed(Call call, Player player, Domain domain, Role required) {
        if (call.actor().bypassChecks() || required == Role.MANAGER && (call.actor().manages(domain)
                || java.util.Arrays.stream(cn.chlchun.yiyundomain.api.Management.values()).anyMatch(power ->
                        cn.chlchun.yiyundomain.core.permission.ManagementAccess.allows(call.snapshot(), domain, player.getUniqueId(), power)))
                || Role.of(call.snapshot(), domain, player.getUniqueId()).atLeast(required)) {
            return true;
        }
        call.send(required == Role.OWNER ? "ui.need.owner" : "ui.need.manager");
        return false;
    }

    // ———————————————————————— 成员 ————————————————————————

    private LiteralArgumentBuilder<CommandSourceStack> member() {
        return literal("member").executes(openPage("members", Role.MANAGER))
                .then(literal("temporary").then(playerArgument().then(flagArgument()
                        .then(argument("minutes", IntegerArgumentType.integer(1, 43_200)).executes(runPlayerContext((call, player, context) -> {
                            Domain domain = call.domain("");
                            UUID target = call.target(string(context, "player"));
                            FlagKey key = flag(call, context);
                            if (domain == null || target == null || key == null) { return; }
                            int minutes = IntegerArgumentType.getInteger(context, "minutes");
                            call.apply(call.platform().service().temporaryAccess(call.actor(), domain.id(), target, key, minutes,
                                    call.platform().limits(domain)), "member.temporary", arg("player", call.platform().names().name(target)),
                                    arg("flag", key.asString()), arg("minutes", minutes));
                        }))))))
                .then(literal("add").then(withDomain(playerArgument(), (call, context, domain) ->
                        addMember(call, context, domain))))
                .then(literal("remove").then(withDomain(playerArgument(), (call, context, domain) -> {
                    UUID target = call.target(string(context, "player"));
                    if (target != null) {
                        call.apply(call.platform().service().removeMember(call.actor(), domain.id(), target),
                                "member.removed", arg("player", call.platform().names().name(target)));
                    }
                })))
                .then(withDomain(literal("list"), (call, _, domain) -> {
                    DomainRecord record = call.snapshot().record(domain.id());
                    if (record == null) {
                        return;
                    }
                    call.send("member.list", arg("domain", Texts.domain(domain)), arg("count", record.residents().size()));
                    for (Member member : record.residents()) {
                        call.messages().line(call.sender(), text("member.entry",
                                arg("player", call.platform().names().name(member.player())),
                                arg("role", Roles.name(call.snapshot(), member)),
                                arg("expires", member.expiresAt() == null ? "-" : member.expiresAt())));
                    }
                }));
    }

    private static void addMember(Call call, CommandContext<CommandSourceStack> context, Domain domain) {
        UUID target = call.target(string(context, "player"));
        if (target != null) {
            var change = call.platform().service().addMember(call.actor(), domain.id(), target, null, null, call.platform().limits(domain));
            call.platform().respond(call.sender(), change, saved -> {
                var snapshot = call.snapshot();
                var member = snapshot.member(saved.id(), target);
                var role = member == null ? null : snapshot.role(member);
                call.send("member.added", arg("player", call.platform().names().name(target)),
                        arg("domain", Texts.domain(saved)), arg("role", Roles.name(role)));
                Roles.sensitive(snapshot.roles(saved.owner()), role, true).forEach(key -> call.line(key));
            });
        }
    }

    // ———————————————————————— 管理员 ————————————————————————

    private LiteralArgumentBuilder<CommandSourceStack> accessCommand(String name) {
        return literal(name).executes(runPlayer((call, player) -> AccessCommands.execute(call, player, name, name.equals("access") ? "menu" : "list")))
                .then(argument("options", StringArgumentType.greedyString()).executes(runPlayerContext((call, player, context) ->
                        AccessCommands.execute(call, player, name, string(context, "options")))));
    }

    private LiteralArgumentBuilder<CommandSourceStack> admin() {
        // 只能远程管理其他服的人也能进入，但下面直接列出的都是本服的操作。
        AdminCommands advanced = new AdminCommands(this);
        LiteralArgumentBuilder<CommandSourceStack> admin = literal("admin")
                .then(accessCommand("trace").requires(permission(Permissions.ADMIN)))
                .then(literal("reload").requires(permission(Permissions.ADMIN)).executes(run((call, _) -> reload(call)))
                        .then(literal("preview").executes(run((call, _) -> OperationsCommands.previewReload(call)))))
                .then(mapCommands())
                .then(literal("debug").requires(permission(Permissions.ADMIN)).executes(run((call, _) -> AdminCommands.debug(call))))
                .then(FlagCommands.root(this).requires(permission(Permissions.ADMIN)))
                .then(ImportCommands.root(this).requires(permission(Permissions.ADMIN)).then(advanced.importJson()));
        advanced.addTo(admin);
        var root = literal("admin").requires(source -> Permissions.isAdmin(source.getSender()) || Permissions.canBypass(source.getSender()));
        for (var child : admin.getArguments()) {
            var guarded = child.createBuilder().requires(source -> Permissions.isAdmin(source.getSender()) && child.canUse(source));
            child.getChildren().forEach(guarded::then);
            root.then(guarded);
        }
        return root.then(accessCommand("bypass").requires(source -> Permissions.canBypass(source.getSender()))
                .executes(runPlayer((call, player) -> {
                    if (!player.hasPermission(Permissions.ADMIN_BYPASS)) {
                        call.platform().ui().open(player, cn.chlchun.yiyundomain.paper.ui.page.Pages.of("bypass"));
                        return;
                    }
                    boolean enabled = call.platform().sessions().toggleBypass(player, "bypass");
                    call.send(enabled ? "bypass.enabled" : "bypass.disabled");
                })));
    }

    private LiteralArgumentBuilder<CommandSourceStack> mapCommands() {
        var commands = literal("map").requires(permission(Permissions.ADMIN));
        for (String action : List.of("status", "stats", "adapters")) {
            commands.then(literal(action).executes(run((call, _) -> call.send("admin.map.status", arg("status",
                    action.equals("adapters") ? call.platform().maps().adapters().toString() : call.platform().maps().status())))));
        }
        for (String action : List.of("refresh", "rebuild")) {
            commands.then(literal(action).executes(run((call, _) -> {
                call.platform().maps().reset();
                call.send("admin.map.refresh");
            })));
        }
        return commands.then(literal("reload").executes(run((call, _) -> reload(call))));
    }

    private static void reload(Call call) {
        call.platform().schedulers().io("重新加载配置", () -> {
            try {
                call.platform().reload().thenAccept(applied -> {
                    if (applied) {
                        call.messages().send(call.sender(), call.platform().reloaded());
                    } else {
                        call.send("failure.busy");
                    }
                });
            } catch (ConfigException | IOException e) {
                call.platform().plugin().getSLF4JLogger().warn("配置有误，继续使用旧配置：{}", e.getMessage());
                call.send("admin.reload_failed", arg("reason", String.valueOf(e.getMessage())));
            }
        });
    }
}
