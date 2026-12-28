package cn.chlchun.yiyundomain.paper.command;

import static cn.chlchun.yiyundomain.paper.command.DomainCommands.string;
import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static io.papermc.paper.command.brigadier.Commands.argument;
import static io.papermc.paper.command.brigadier.Commands.literal;

import cn.chlchun.yiyundomain.paper.Permissions;
import cn.chlchun.yiyundomain.paper.command.DomainCommands.Call;
import cn.chlchun.yiyundomain.paper.config.ConfigException;
import cn.chlchun.yiyundomain.paper.config.ConfigFiles;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import java.math.BigDecimal;
import java.util.UUID;
import java.util.stream.Collectors;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

final class EconomyCommands {
    private EconomyCommands() { }

    static LiteralArgumentBuilder<CommandSourceStack> root(DomainCommands commands) {
        return literal("economy").requires(source -> source.getSender().hasPermission(Permissions.ADMIN))
                .then(literal("check").executes(commands.run((call, _) -> check(call))))
                .then(literal("info").then(commands.playerArgument()
                        .executes(commands.run((call, context) -> show(call, string(context, "player"), null, 0)))
                        .then(argument("world", StringArgumentType.string()).executes(commands.run((call, context) ->
                                show(call, string(context, "player"), string(context, "world"), 0))))))
                .then(literal("calculate").then(commands.playerArgument().then(argument("world", StringArgumentType.string())
                        .then(argument("units", LongArgumentType.longArg(1)).executes(commands.run((call, context) ->
                                show(call, string(context, "player"), string(context, "world"), LongArgumentType.getLong(context, "units"))))))));
    }

    private static void check(Call call) {
        var platform = call.platform();
        platform.schedulers().io("检查经济配置", () -> {
            var plugin = platform.plugin();
            var files = new ConfigFiles(plugin.getDataPath(), plugin.getClass().getClassLoader());
            try {
                var warnings = files.checkEconomy();
                call.send("economy.checked", arg("count", warnings.size()));
                warnings.forEach(warning -> call.line("limits.warning", arg("reason", warning)));
            } catch (ConfigException error) {
                call.send("economy.invalid", arg("reason", String.valueOf(error.getMessage())));
            }
        });
    }

    private static void show(Call call, String name, @Nullable String requested, long units) {
        UUID player = call.target(name);
        if (player == null) { return; }
        Player online = Bukkit.getPlayer(player);
        World world = requested != null ? Bukkit.getWorld(requested) : online != null ? online.getWorld()
                : call.sender() instanceof Player sender ? sender.getWorld() : Bukkit.getWorlds().getFirst();
        if (world == null) {
            call.send("limits.world", arg("world", String.valueOf(requested)));
            return;
        }
        var platform = call.platform();
        var pricing = platform.extensions().pricing();
        var rates = pricing.rates(player, world.getUID());
        call.send("economy.info", arg("player", name), arg("world", world.getName()), arg("profile", rates.profile()),
                arg("mode", platform.service().mode(world.getUID())));
        if (online == null) { call.line("limits.cached"); }
        if (!rates.economyAvailable()) { call.line("economy.unavailable"); }
        call.line("economy.claim", arg("price", decimal(rates.claimUnitPrice())), arg("multiplier", decimal(rates.claimMultiplier())),
                arg("effective", decimal(rates.effectiveClaimMultiplier())));
        if (rates.promotionActive()) {
            call.line(rates.stack() ? "economy.stack" : "economy.best", arg("multiplier", decimal(rates.promotionMultiplier())));
        }
        call.line("economy.upkeep", arg("enabled", rates.upkeepEnabled()), arg("price", decimal(rates.upkeepUnitPrice())),
                arg("multiplier", decimal(rates.upkeepMultiplier())));
        call.line("economy.fees", arg("rate", decimal(rates.tradeFeeRate().movePointRight(2))), arg("cost", platform.money(rates.teleportCost())));
        call.line("limits.sources", arg("files", "economy.yml → " + rates.sources().values().stream().sorted().collect(Collectors.joining(", "))));
        if (units > 0) {
            var result = pricing.quoteUnits(player, world.getUID(), units);
            call.line("economy.quote", arg("units", units), arg("base", platform.money(result.base())),
                    arg("original", platform.money(result.quote().original())), arg("total", platform.money(result.quote().total())));
        }
    }

    private static String decimal(BigDecimal value) { return value.stripTrailingZeros().toPlainString(); }
}
