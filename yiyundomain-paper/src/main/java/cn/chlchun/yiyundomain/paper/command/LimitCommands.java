package cn.chlchun.yiyundomain.paper.command;

import static cn.chlchun.yiyundomain.paper.command.DomainCommands.string;
import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static io.papermc.paper.command.brigadier.Commands.argument;
import static io.papermc.paper.command.brigadier.Commands.literal;

import cn.chlchun.yiyundomain.core.rules.DomainRules;
import cn.chlchun.yiyundomain.core.rules.LimitProfile;
import cn.chlchun.yiyundomain.paper.Permissions;
import cn.chlchun.yiyundomain.paper.command.DomainCommands.Call;
import cn.chlchun.yiyundomain.paper.config.ConfigException;
import cn.chlchun.yiyundomain.paper.config.ConfigFiles;
import cn.chlchun.yiyundomain.paper.config.Limits;
import cn.chlchun.yiyundomain.paper.config.Settings;
import cn.chlchun.yiyundomain.paper.config.Tier;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

final class LimitCommands {
    private LimitCommands() {
    }

    static LiteralArgumentBuilder<CommandSourceStack> root(DomainCommands commands) {
        return literal("limits").requires(source -> source.getSender().hasPermission(Permissions.ADMIN))
                .executes(commands.run((call, _) -> list(call)))
                .then(literal("list").executes(commands.run((call, _) -> list(call))))
                .then(literal("check").executes(commands.run((call, _) -> check(call))))
                .then(literal("create").then(argument("name", StringArgumentType.word())
                        .executes(commands.run((call, context) -> create(call, string(context, "name"), "default")))
                        .then(argument("parent", StringArgumentType.word())
                                .suggests(commands.suggest((platform, _) -> platform.settings().tiers().stream().map(Tier::name).toList()))
                                .executes(commands.run((call, context) -> create(call, string(context, "name"), string(context, "parent")))))))
                .then(commands.playerArgument().executes(commands.run((call, context) -> show(call, string(context, "player"), null)))
                        .then(argument("world", StringArgumentType.greedyString()).executes(commands.run((call, context) ->
                                show(call, string(context, "player"), string(context, "world"))))));
    }

    private static void list(Call call) {
        call.send("limits.list", arg("count", call.platform().settings().tiers().size()));
        for (Tier tier : call.platform().settings().tiers()) {
            call.line("limits.profile", arg("name", tier.name()), arg("priority", tier.priority()),
                    arg("permissions", tier.permissions().isEmpty() ? "*" : String.join(" / ", tier.permissions())),
                    arg("chain", String.join(" → ", tier.ancestry())));
        }
    }

    record Creation(String name, String parent) {
        Creation {
            name = Limits.id(name);
            parent = Limits.id(parent);
        }

        @Nullable String problem(Predicate<String> loaded) {
            if (name.equals("default")) { return "limits.reserved"; }
            if (!Limits.validName(name)) { return "limits.invalid_name"; }
            if (loaded.test(name)) { return "limits.exists"; }
            return loaded.test(parent) ? null : "limits.parent_missing";
        }

        void write(Path directory) throws IOException {
            Files.createDirectories(directory);
            String filename = name + ".yml";
            try (var files = Files.list(directory)) {
                if (files.anyMatch(file -> filename.equalsIgnoreCase(file.getFileName().toString()))) {
                    throw new FileAlreadyExistsException(filename);
                }
            }
            String content = """
                    # 只填写与父档案不同的选项。参考 default.yml；修改后执行 /yd admin reload。
                    schema-version: 1
                    extends: "%s"
                    # 同时有多项权限时，优先级高的生效。
                    priority: 0
                    permissions:
                      - yiyundomain.limit.%s
                    # 示例：去掉下面两行的注释后，名额为 10。
                    # domains:
                    #   max: 10
                    # 折扣和传送费用在 economy.yml 的 profiles.%s 下设置，未写的选项继承父档案。
                    """.formatted(parent, name, name);
            Files.writeString(directory.resolve(filename), content, StandardOpenOption.CREATE_NEW);
        }
    }

    private static void create(Call call, String name, String parent) {
        var creation = new Creation(name, parent);
        String problem = creation.problem(call.platform().settings().tierIndex()::contains);
        if (problem != null) {
            call.send(problem, arg("name", name), arg("parent", parent));
            return;
        }
        call.platform().schedulers().io("创建限制档案", () -> {
            try {
                creation.write(call.platform().plugin().getDataPath().resolve("rules/limitations"));
                call.send("limits.created", arg("name", creation.name()));
            } catch (FileAlreadyExistsException exists) {
                call.send("limits.exists", arg("name", creation.name()));
            } catch (IOException error) {
                call.send("limits.failed", arg("reason", String.valueOf(error.getMessage())));
            }
        });
    }

    private static void check(Call call) {
        call.platform().schedulers().io("检查限制档案", () -> {
            var plugin = call.platform().plugin();
            var files = new ConfigFiles(plugin.getDataPath(), plugin.getClass().getClassLoader());
            try {
                var checked = Settings.load(files, call.platform().settings().flags()::withOverrides);
                call.send("limits.checked", arg("count", checked.tiers().size()), arg("warnings", files.warnings().size()));
                files.warnings().forEach(warning -> call.line("limits.warning", arg("reason", warning)));
            } catch (ConfigException error) {
                call.send("limits.failed", arg("reason", String.valueOf(error.getMessage())));
            }
        });
    }

    private static void show(Call call, String name, @Nullable String requested) {
        UUID player = call.target(name);
        if (player == null) {
            return;
        }
        Player online = Bukkit.getPlayer(player);
        World world = requested != null ? Bukkit.getWorld(requested) : online != null ? online.getWorld()
                : call.sender() instanceof Player sender ? sender.getWorld() : Bukkit.getWorlds().getFirst();
        if (world == null) {
            call.send("limits.world", arg("world", String.valueOf(requested)));
            return;
        }
        var platform = call.platform();
        var snapshot = call.snapshot();
        Tier tier = online == null ? platform.settings().tier(platform.sessions().tier(player)) : platform.tier(online);
        LimitProfile limits = platform.extensions().applyQuota(player, world.getUID(),
                tier.limits(world.getName()).plus(platform.writer().mailbox().quota(player)));
        call.send("limits.effective", arg("player", name), arg("world", world.getName()), arg("chain", String.join(" → ", tier.ancestry())),
                arg("enabled", platform.settings().claimEnabled(world.getName())), arg("scope", limits.countScope()));
        if (online == null) {
            call.line("limits.cached");
        }
        DomainRules.Usage usage = DomainRules.usage(snapshot, player, world.getUID(), limits);
        call.line("limits.usage", arg("used", usage.count()),
                arg("max", cap(limits.maxDomains())), arg("here", usage.here()),
                arg("local", cap(limits.maxDomainsInWorld())), arg("area", usage.area()),
                arg("budget", limits.areaBudget() == Long.MAX_VALUE ? "∞" : limits.areaBudget()));
        call.line("limits.size", arg("x", range(limits.sizeX())), arg("y", range(limits.sizeY())), arg("z", range(limits.sizeZ())),
                arg("min", Math.max(world.getMinHeight(), limits.minY())), arg("max", Math.min(world.getMaxHeight() - 1, limits.maxY())),
                arg("distance", limits.minTopLevelDistance()));
        call.line("limits.members", arg("members", cap(limits.maxMembersPerDomain())), arg("roles", cap(limits.maxRoles())),
                arg("depth", cap(limits.maxDepth())), arg("children", cap(limits.maxSubdomainsPerDomain())), arg("count", limits.countSubdomains()));
        var profile = platform.settings().economy().resolver().profile(tier);
        call.line("limits.prices", arg("claim", profile.claimMultiplier()), arg("upkeep", profile.upkeepMultiplier()), arg("fee", profile.tradeFeeMultiplier()),
                arg("enabled", tier.teleport().enabled()), arg("cooldown", tier.teleport().cooldownSeconds()),
                arg("warmup", tier.teleport().warmupSeconds()), arg("cost", platform.money(profile.teleportCost())));
        call.line("limits.sources", arg("files", "economy.yml → " + profile.sources().values().stream().sorted().collect(Collectors.joining(", "))));
        String prefix = tier.worlds().containsKey(world.getName()) ? world.getName() + ":" : ":";
        Map<String, List<String>> sources = tier.sources().entrySet().stream()
                .filter(entry -> entry.getKey().startsWith(prefix) || entry.getKey().startsWith(":teleport."))
                .collect(Collectors.groupingBy(Map.Entry::getValue, TreeMap::new,
                        Collectors.mapping(entry -> entry.getKey().substring(entry.getKey().lastIndexOf(':') + 1), Collectors.toList())));
        sources.forEach((file, options) -> call.line("limits.sources", arg("files", file + " → "
                + options.stream().sorted().collect(Collectors.joining(", ")))));
    }

    private static String range(LimitProfile.Range range) {
        return range.min() + "–" + cap(range.max());
    }

    private static String cap(int value) {
        return value == Integer.MAX_VALUE ? "∞" : Integer.toString(value);
    }
}
