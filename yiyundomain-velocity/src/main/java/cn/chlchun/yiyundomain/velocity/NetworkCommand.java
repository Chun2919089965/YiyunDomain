/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.velocity;

import static cn.chlchun.yiyundomain.velocity.ProxyTexts.arg;
import static cn.chlchun.yiyundomain.velocity.ProxyTexts.text;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.core.model.ServerId;
import cn.chlchun.yiyundomain.core.query.AdminOperations;
import cn.chlchun.yiyundomain.core.query.DomainSearch;
import cn.chlchun.yiyundomain.core.service.Actor;
import cn.chlchun.yiyundomain.core.service.AdminScope;
import cn.chlchun.yiyundomain.network.Message;
import cn.chlchun.yiyundomain.network.ProxyNode;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.velocitypowered.api.command.BrigadierCommand;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.Player;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;

/// `/ydnet`：在代理上查找和管理全网的领地。
final class NetworkCommand {

    static final String PERMISSION_SEARCH = "yiyundomain.network.search";
    static final String PERMISSION_ADMIN = "yiyundomain.network.admin";
    private static final int MAX_LINES = 20;
    private static final int MAX_SUGGESTIONS = 50;

    private final ProxyNode node;
    private final ProxyTexts texts;

    NetworkCommand(ProxyNode node, ProxyTexts texts) {
        this.node = node;
        this.texts = texts;
    }

    BrigadierCommand create() {
        return new BrigadierCommand(BrigadierCommand.literalArgumentBuilder("ydnet")
                .requires(source -> source.hasPermission(PERMISSION_SEARCH) || source.hasPermission(PERMISSION_ADMIN))
                .executes(run((source, _) -> texts.send(source, "help", arg("name", text("help.name")))))
                .then(BrigadierCommand.literalArgumentBuilder("search")
                        .executes(run((source, _) -> search(source, "")))
                        .then(BrigadierCommand.requiredArgumentBuilder("query", StringArgumentType.greedyString())
                                .suggests(words(this::searchWords))
                                .executes(run((source, context) -> search(source, StringArgumentType.getString(context, "query"))))))
                .then(BrigadierCommand.literalArgumentBuilder("info")
                        .then(BrigadierCommand.requiredArgumentBuilder("domain", StringArgumentType.greedyString())
                                .suggests(words(_ -> domainNames()))
                                .executes(run((source, context) -> info(source, StringArgumentType.getString(context, "domain").strip())))))
                .then(BrigadierCommand.literalArgumentBuilder("servers").executes(run((source, _) -> servers(source))))
                .then(BrigadierCommand.literalArgumentBuilder("admin")
                        .requires(source -> source.hasPermission(PERMISSION_ADMIN))
                        .then(BrigadierCommand.requiredArgumentBuilder("line", StringArgumentType.greedyString())
                                .suggests(words(this::adminWords))
                                .executes(run((source, context) -> admin(source, StringArgumentType.getString(context, "line"))))))
                .build());
    }

    private static Command<CommandSource> run(BiConsumer<CommandSource, CommandContext<CommandSource>> handler) {
        return context -> {
            handler.accept(context.getSource(), context);
            return Command.SINGLE_SUCCESS;
        };
    }

    // ———————————————————————— 补全 ————————————————————————

    /// 补全正在输入的最后一个词。
    private static SuggestionProvider<CommandSource> words(Function<List<String>, Stream<String>> candidates) {
        return (_, builder) -> {
            String typed = builder.getRemaining();
            SuggestionsBuilder word = builder.createOffset(builder.getStart() + typed.lastIndexOf(' ') + 1);
            String prefix = word.getRemaining().toLowerCase(Locale.ROOT);
            candidates.apply(List.of(typed.split(" +", -1))).filter(value -> value.toLowerCase(Locale.ROOT).startsWith(prefix))
                    .distinct().limit(MAX_SUGGESTIONS).forEach(word::suggest);
            return word.buildFuture();
        };
    }

    private Stream<String> domainNames() {
        return node.listings().stream().map(Message.Listing::name).sorted();
    }

    private Stream<String> searchWords(List<String> typed) {
        String word = typed.getLast().toLowerCase(Locale.ROOT);
        if (word.startsWith("server:")) {
            return node.backends().stream().map(backend -> "server:" + backend.id());
        }
        if (word.startsWith("owner:")) {
            return node.playerNames().stream().map(name -> "owner:" + name);
        }
        if (word.startsWith("world:")) {
            return node.listings().stream().map(listing -> node.world(listing.world())).filter(Objects::nonNull).map(name -> "world:" + name);
        }
        // 目录里没有离线时间。
        return word.isEmpty() ? DomainSearch.KEYS.stream().filter(key -> !key.startsWith("inactive"))
                : Stream.concat(DomainSearch.KEYS.stream().filter(key -> !key.startsWith("inactive")), domainNames());
    }

    private Stream<String> adminWords(List<String> typed) {
        return switch (typed.size()) {
            case 1 -> domainNames();
            case 2 -> AdminOperations.NAMES.stream();
            case 3 -> AdminOperations.takesPlayer(typed.get(1)) ? node.playerNames().stream().sorted()
                    : AdminOperations.arguments(typed.get(1)).stream();
            default -> Stream.empty();
        };
    }

    // ———————————————————————— 执行 ————————————————————————

    private boolean isLoaded(CommandSource source) {
        if (!node.isReady()) {
            texts.send(source, "loading");
        }
        return node.isReady();
    }

    private Component world(Message.Listing listing) {
        return Component.text(Objects.requireNonNullElse(node.world(listing.world()), "?"));
    }

    private static String size(Cuboid bounds) {
        return bounds.sizeX() + "×" + bounds.sizeY() + "×" + bounds.sizeZ();
    }

    private void search(CommandSource source, String query) {
        if (!isLoaded(source)) {
            return;
        }
        List<Message.Listing> found;
        try {
            found = node.search(DomainSearch.parse(query, node, Instant.now()));
        } catch (DomainSearch.InvalidTermException e) {
            texts.send(source, "search.invalid", arg("term", e.term()));
            return;
        }
        texts.send(source, "search.found", arg("count", found.size()));
        found.stream().limit(MAX_LINES).forEach(listing -> texts.line(source, text("search.line", arg("domain", listing.name()),
                arg("owner", node.name(listing.owner())), arg("server", node.displayName(listing.server())), arg("world", world(listing)),
                arg("size", size(listing.bounds()))).clickEvent(ClickEvent.runCommand("/ydnet info " + listing.name()))));
        if (found.size() > MAX_LINES) {
            texts.line(source, text("search.more", arg("count", found.size() - MAX_LINES)));
        }
    }

    private void info(CommandSource source, String name) {
        if (!isLoaded(source)) {
            return;
        }
        Message.Listing listing = node.find(name);
        if (listing == null) {
            texts.send(source, "info.missing", arg("name", name));
            return;
        }
        Cuboid b = listing.bounds();
        texts.send(source, "info.header", arg("domain", listing.name()));
        texts.line(source, text("info.owner", arg("owner", node.name(listing.owner()))));
        texts.line(source, text("info.place", arg("server", node.displayName(listing.server())), arg("world", world(listing)),
                arg("from", b.minX() + ", " + b.minY() + ", " + b.minZ()), arg("to", b.maxX() + ", " + b.maxY() + ", " + b.maxZ())));
        texts.line(source, text("info.size", arg("size", size(b)), arg("area", listing.shape().footprintArea())));
        texts.line(source, text("info.state", arg("state", text("state." + listing.state().name().toLowerCase(Locale.ROOT)))));
    }

    private void servers(CommandSource source) {
        List<ProxyNode.Backend> backends = node.backends();
        texts.send(source, backends.isEmpty() ? "servers.none" : "servers.header");
        Map<ServerId, Long> counts = node.listings().stream().collect(Collectors.groupingBy(Message.Listing::server, Collectors.counting()));
        backends.forEach(backend -> texts.line(source, text("servers.line", arg("server", backend.displayName()), arg("id", backend.id()),
                arg("state", text(backend.online() ? "servers." + backend.health().name().toLowerCase(java.util.Locale.ROOT) : "servers.offline")), arg("players", backend.players()),
                arg("domains", counts.getOrDefault(backend.id(), 0L)))));
    }

    private void admin(CommandSource source, String line) {
        Actor actor = source instanceof Player player
                ? new Actor(player.getUniqueId(), player.getUsername(), true).withScope(AdminScope.NETWORK) : Actor.console("proxy");
        node.command(actor, line, texts.locale(source).toLanguageTag()).thenAccept(reply -> reply.ifPresentOrElse(
                lines -> lines.forEach(json -> source.sendMessage(GsonComponentSerializer.gson().deserialize(json))),
                () -> texts.send(source, "admin.no_server")));
    }
}
