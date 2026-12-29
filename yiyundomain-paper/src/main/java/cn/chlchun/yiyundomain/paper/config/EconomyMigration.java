package cn.chlchun.yiyundomain.paper.config;

import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.spongepowered.configurate.ConfigurationNode;

/// 开发版 V1 → 公开 V1。旧键只在升级计划里读取，正常加载绝不同时使用新旧两套价格。
final class EconomyMigration {
    private static final String FILE = ConfigFiles.ECONOMY;
    private static final Map<String, String> DISCOUNTS = Map.of("claim-rate", "claim-multiplier",
            "upkeep-rate", "upkeep-multiplier", "trade-fee-rate", "trade-fee-multiplier");
    private static final Map<String, String> PRICES = Map.of("price-per-block", "claim-price-per-block",
            "upkeep-per-block", "upkeep-price-per-block");

    private EconomyMigration() { }

    static void rejectLegacy(String name, ConfigurationNode node) throws ConfigException {
        String key = legacy(name, node);
        if (!key.isEmpty()) {
            throw new ConfigException(name, key, "旧经济选项已汇入 economy.yml，请检查迁移冲突或执行 /yd admin config upgrade preview");
        }
    }

    private static String legacy(String name, ConfigurationNode node) {
        if (name.equals(FILE)) {
            if (!node.node("price").virtual()) { return "price"; }
            if (!node.node("upkeep", "per-block").virtual()) { return "upkeep.per-block"; }
            if (!node.node("promotion", "rate").virtual()) { return "promotion.rate"; }
        } else if (name.startsWith("limitations/") || name.startsWith("worlds/")) {
            if (!node.node("economy").virtual()) { return "economy"; }
            if (name.startsWith("limitations/") && !node.node("teleport", "cost").virtual()) { return "teleport.cost"; }
        }
        return "";
    }

    static void plan(ConfigFiles files, ConfigUpgrade plan) throws ConfigException {
        String original = Files.exists(files.checkedPath(FILE)) ? files.readOwn(FILE) : null;
        ConfigurationNode root = checked(FILE, original == null ? "{}" : original);
        Settings.require(original == null || !root.childrenMap().isEmpty(), FILE, "", "经济配置为空，无法安全迁移");
        boolean changed = !legacy(FILE, root).isEmpty();
        for (String directory : List.of("limitations", "worlds")) {
            for (String file : files.categories(directory)) {
                String source = files.readOwn(file);
                if (!source.contains("economy") && !source.contains("cost")) { continue; }
                ConfigurationNode node = checked(file, source);
                if (legacy(file, node).isEmpty()) { continue; }
                changed = true;
                if (directory.equals("limitations")) { profile(file, node, root); }
                else { world(file, node, root); }
                node.removeChild("economy");
                String text = ConfigText.withoutEconomy(file, source, node);
                if (node.node("schema-version").virtual()) {
                    text = "schema-version: 1" + (source.contains("\r\n") ? "\r\n" : "\n") + (node.empty() ? "" : text);
                }
                if (files.isBundled(file)) {
                    var update = ConfigText.addMissing(text, files.bundledText(file));
                    if (update != null) { text = update.text(); }
                }
                plan.replace(file, source, text, "经济选项 → economy.yml");
            }
        }
        if (!changed) { return; }
        var price = root.node("price");
        if (!price.virtual()) {
            Settings.require(price.isMap(), FILE, "price", "旧价格应为配置节");
            for (var entry : price.childrenMap().entrySet()) {
                String key = switch (entry.getKey().toString()) {
                    case "per-block" -> "price-per-block";
                    case "subdomain-rate" -> "subdomain-multiplier";
                    case "tiers", "extra-per-domain" -> entry.getKey().toString();
                    default -> throw new ConfigException(FILE, "price." + entry.getKey(), "不认识的旧价格选项，请手动迁移");
                };
                put(FILE, entry.getValue(), root.node("claim", key));
            }
            root.removeChild("price");
        }
        rename(root.node("upkeep"), "per-block", "price-per-block");
        rename(root.node("promotion"), "rate", "multiplier");
        String template = EconomyResolver.template(root, files.bundledText(FILE));
        ConfigFiles.fill(root, ConfigFiles.parse(FILE, template));
        String updated = ConfigText.economyTemplate(Objects.requireNonNullElse(original, ""), template, root);
        plan.replace(FILE, original, updated, "统一价格、世界单价、档案倍率和传送费");
        files.checkEconomy(plan);
    }

    private static ConfigurationNode checked(String file, String source) throws ConfigException {
        var lines = ConfigText.parse(file, source);
        if (!lines.duplicates().isEmpty()) { throw new ConfigException(file, lines.duplicates().getFirst(), "重复的配置项").at(lines); }
        var node = ConfigFiles.parse(file, source);
        ConfigUpgrade.validate(file, node);
        Settings.require(node.isMap() || node.raw() == null, file, "", "文件最外层应为配置映射");
        return node;
    }

    private static void profile(String file, ConfigurationNode node, ConfigurationNode root) throws ConfigException {
        String name = Limits.id(ConfigFiles.profileName(file));
        Settings.require(!name.isEmpty(), file, "", "档案名无效");
        var profiles = root.node("profiles");
        var target = Limits.overrides(FILE, profiles).getOrDefault(name, profiles.node(name));
        transfer(file, node.node("economy"), target, DISCOUNTS);
        var teleport = node.node("teleport");
        if (!teleport.node("cost").virtual()) {
            put(file, teleport.node("cost"), file.equals(ConfigFiles.LIMITS) ? root.node("teleport", "cost") : target.node("teleport-cost"));
            teleport.removeChild("cost");
            if (teleport.empty()) { node.removeChild("teleport"); }
        }
    }

    private static void world(String file, ConfigurationNode node, ConfigurationNode root) throws ConfigException {
        var economy = node.node("economy");
        if (file.equals(ConfigFiles.WORLDS)) {
            // 旧版 worlds/default.yml 优先于旧全局单价。先还原实际生效值，再检测与新版字段的冲突。
            checkKeys(file, economy, PRICES);
            for (String key : PRICES.keySet()) {
                if (!economy.node(key).virtual()) {
                    var section = root.node(key.equals("price-per-block") ? "price" : "upkeep");
                    Settings.require(section.virtual() || section.isMap(), FILE, ConfigFiles.path(section), "价格应写在配置节下");
                    section.node("per-block").from(economy.node(key));
                }
            }
            return;
        }
        var names = node.node("worlds");
        for (String name : names.virtual() ? List.of(ConfigFiles.profileName(file)) : Limits.strings(file, names)) {
            transfer(file, economy, root.node("worlds", name), PRICES);
        }
    }

    private static void checkKeys(String file, ConfigurationNode source, Map<String, String> keys) throws ConfigException {
        Settings.require(source.virtual() || source.isMap(), file, "economy", "旧经济设置应为配置节");
        for (var key : source.childrenMap().keySet()) {
            Settings.require(keys.containsKey(key), file, "economy." + key, "不认识的旧经济选项，请手动迁移");
        }
    }

    private static void transfer(String file, ConfigurationNode source, ConfigurationNode target, Map<String, String> keys) throws ConfigException {
        checkKeys(file, source, keys);
        for (var entry : source.childrenMap().entrySet()) {
            put(file, entry.getValue(), target.node(keys.get(entry.getKey())));
        }
    }

    private static void rename(ConfigurationNode parent, String before, String after) throws ConfigException {
        if (parent.node(before).virtual()) { return; }
        put(FILE, parent.node(before), parent.node(after));
        parent.removeChild(before);
    }

    private static void put(String file, ConfigurationNode source, ConfigurationNode target) throws ConfigException {
        for (var parent = target.parent(); parent != null; parent = parent.parent()) {
            Settings.require(parent.virtual() || parent.isMap(), FILE, ConfigFiles.path(parent), "价格应写在配置节下");
        }
        if (!target.virtual() && !Objects.equals(target.raw(), source.raw())) {
            throw new ConfigException(file, ConfigFiles.path(source), "与 economy.yml 的 " + ConfigFiles.path(target) + " 冲突，未自动覆盖");
        }
        target.from(source);
    }
}
