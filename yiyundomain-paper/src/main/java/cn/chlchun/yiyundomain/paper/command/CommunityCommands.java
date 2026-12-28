package cn.chlchun.yiyundomain.paper.command;

import static cn.chlchun.yiyundomain.paper.command.DomainCommands.string;
import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.button;
import static io.papermc.paper.command.brigadier.Commands.argument;
import static io.papermc.paper.command.brigadier.Commands.literal;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.core.model.Domain;
import cn.chlchun.yiyundomain.core.rules.WorldBounds;
import cn.chlchun.yiyundomain.core.service.DomainService;
import cn.chlchun.yiyundomain.core.snapshot.SnapshotQueries;
import cn.chlchun.yiyundomain.paper.Permissions;
import cn.chlchun.yiyundomain.paper.command.DomainCommands.Call;
import cn.chlchun.yiyundomain.paper.text.Texts;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import java.util.List;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.entity.Player;

record CommunityCommands(DomainCommands commands) {
    void addTo(LiteralArgumentBuilder<CommandSourceStack> root) {
        root.then(literal("stats").executes(commands.runPlayer(CommunityCommands::statistics)));
        root.then(literal("recycle").executes(commands.runPlayer((call, player) -> show(call, call.snapshot().ownedBy(player.getUniqueId())
                        .stream().filter(DomainService::recycled).toList())))
                .then(commands.withDomain(literal("put"), (call, _, domain) -> call.send("recycle.confirm", arg("domain", Texts.domain(domain)),
                        arg("confirm", button("button.confirm", "/yd recycle confirm " + domain.id() + " " + domain.version())))))
                .then(literal("confirm").then(argument("id", StringArgumentType.word()).then(argument("version", LongArgumentType.longArg(1))
                        .executes(commands.runPlayerContext((call, player, context) -> {
                            DomainId id;
                            try { id = DomainId.parse(string(context, "id")); }
                            catch (IllegalArgumentException invalid) { call.send("ops.stale"); return; }
                            Domain domain = call.snapshot().domain(id);
                            if (domain == null) { call.send("ops.stale"); return; }
                            recycle(call, player, domain, LongArgumentType.getLong(context, "version"), false);
                        })))))
                .then(commands.withDomain(literal("restore").requires(DomainCommands.permission(Permissions.CREATE)), (call, _, domain) -> {
                    Player player = call.player();
                    if (player != null) { recycle(call, player, domain, domain.version(), true); }
                })));
    }

    private static void recycle(Call call, Player player, Domain domain, long version, boolean restore) {
        var world = player.getWorld();
        if (!world.getUID().equals(domain.world())) { call.send("failure.recycle"); return; }
        call.apply(call.platform().service().recycle(call.actor(), domain.id(), version, restore, call.platform().limits(domain),
                new WorldBounds(world.getMinHeight(), world.getMaxHeight() - 1)), restore ? "recycle.restored" : "recycle.stored");
    }

    private static void show(Call call, List<Domain> domains) {
        if (domains.isEmpty()) { call.send("ops.empty"); }
        domains.forEach(domain -> call.messages().line(call.sender(), Texts.domain(domain).clickEvent(
                ClickEvent.runCommand("/yd info " + domain.name()))));
    }

    private static void statistics(Call call, Player player) {
        var stats = SnapshotQueries.statistics(call.snapshot(), player.getUniqueId(), java.time.Instant.now());
        call.send("domain.statistics", arg("count", stats.count()), arg("area", stats.area()), arg("members", stats.members()),
                arg("frozen", stats.frozen()), arg("trades", stats.listings()));
    }
}
