package cn.chlchun.yiyundomain.paper.ui;

import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.FlagKind;
import cn.chlchun.yiyundomain.paper.config.ConfigException;
import cn.chlchun.yiyundomain.paper.config.ConfigFiles;
import cn.chlchun.yiyundomain.paper.config.ItemSource;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.kyori.adventure.key.Key;
import org.jspecify.annotations.Nullable;
import org.spongepowered.configurate.ConfigurationNode;

public record FlagMenus(Map<FlagKey, Group> byKey, Map<FlagKey, Icon> icons, boolean stateIcons,
                        Map<FlagKey, String> names, Map<FlagKey, List<String>> descriptions, boolean hideEmpty) {
    public static final FlagMenus EMPTY = new FlagMenus(List.of(), Map.of(), false);

    public record Group(String id, FlagKind kind, @Nullable String name, Icon icon, List<FlagKey> flags,
                        boolean batchEdit, List<String> description) {
        public Group {
            flags = List.copyOf(flags);
            description = List.copyOf(description);
        }

        public Group(String id, FlagKind kind, @Nullable String name, Icon icon, List<FlagKey> flags) {
            this(id, kind, name, icon, flags, true, List.of());
        }

        public FlagKey key() {
            return FlagKey.of("menu", kind.name().toLowerCase(Locale.ROOT) + "." + id);
        }
    }

    public FlagMenus {
        byKey = Collections.unmodifiableMap(new LinkedHashMap<>(byKey));
        icons = Map.copyOf(icons);
        names = Map.copyOf(names);
        descriptions = Map.copyOf(descriptions);
    }

    public FlagMenus(List<Group> groups, Map<FlagKey, Icon> icons, boolean stateIcons) {
        this(index(groups), icons, stateIcons, Map.of(), Map.of(), true);
    }

    public static Map<FlagKey, Group> index(List<Group> groups) {
        Map<FlagKey, Group> index = new LinkedHashMap<>();
        groups.forEach(group -> index.put(group.key(), group));
        return index;
    }

    public Collection<Group> groups() {
        return byKey.values();
    }

    public static Icon icon(ConfigFiles files, String file, ConfigurationNode node) {
        Look look;
        try {
            look = Look.load(file, node);
        } catch (ConfigException | IllegalArgumentException error) {
            files.warn(file, ConfigFiles.path(node), "图标无法使用，改用默认外观：" + error.getMessage());
            look = Look.NONE;
        }
        String dialog = node.node("dialog-icon").getString();
        if (dialog != null && !dialog.isEmpty() && !validSprite(dialog)) {
            files.warn(file, ConfigFiles.path(node.node("dialog-icon")), "请写 命名空间:图集/贴图 或 CraftEngine 物品，已改用自动图标");
            dialog = null;
        }
        String material = look.material() == null ? "minecraft:paper" : node.node("material").getString();
        return new Icon(null, material, null, look, dialog);
    }

    private static boolean validSprite(String value) {
        if (value.startsWith(ItemSource.CUSTOM)) {
            return ItemSource.parse(value) != null;
        }
        int slash = value.indexOf('/');
        return value.indexOf(':') > 0 && slash > value.indexOf(':') + 1 && slash < value.length() - 1
                && Key.parseable(value.substring(0, slash)) && Key.parseable(value.substring(slash + 1));
    }
}
