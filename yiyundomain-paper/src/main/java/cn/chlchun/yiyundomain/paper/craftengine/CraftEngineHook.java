/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.craftengine;

import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.paper.config.CustomItems;
import cn.chlchun.yiyundomain.paper.protection.Guard;
import io.papermc.paper.datacomponent.DataComponentType;
import io.papermc.paper.datacomponent.DataComponentTypes;
import java.io.IOException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import net.kyori.adventure.key.Key;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.api.CraftEngineItems;
import net.momirealms.craftengine.bukkit.api.event.AsyncResourcePackGenerateEvent;
import net.momirealms.craftengine.bukkit.api.event.CraftEngineReloadEvent;
import net.momirealms.craftengine.bukkit.item.BukkitItemDefinition;
import net.momirealms.craftengine.bukkit.item.BukkitItemManager;
import net.momirealms.craftengine.bukkit.plugin.BukkitCraftEngine;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.plugin.config.Config;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;

/// 装了 CraftEngine 时的实现。
final class CraftEngineHook implements CraftEngineBridge, Listener {

    /// 上次生成的资源包的位置。CraftEngine 默认不在启动时重新生成，重启后要靠它找回来。
    private static final String LAST_PACK = "data/cache/craftengine-pack.txt";

    /// 只影响外观的组件。各个版本的服务端有的组件不完全一样，所以按名称查找，没有的跳过。
    private static final Set<DataComponentType> APPEARANCE = Stream.of("item_model", "custom_model_data", "dyed_color", "profile",
                    "enchantment_glint_override", "trim", "banner_patterns", "base_color", "potion_contents", "map_color", "tooltip_style")
            .map(name -> Registry.DATA_COMPONENT_TYPE.get(NamespacedKey.minecraft(name))).filter(Objects::nonNull)
            .collect(Collectors.toUnmodifiableSet());

    private final YiyunDomainPlatform platform;
    private final CustomEntityIds entityIds;
    private final Set<String> reported = ConcurrentHashMap.newKeySet();
    private volatile PackIndex pack = PackIndex.EMPTY;
    private volatile @Nullable CraftEngineRules rules;

    CraftEngineHook(YiyunDomainPlatform platform) {
        this.platform = platform;
        entityIds = CustomEntityIds.connect(failure -> platform.plugin().getSLF4JLogger().warn(
                "CraftEngine 自定义生物接口不可用，按原版实体检查权限。按生物 ID 指定权限和自定义生物的攻击前检查已停用：{}",
                failure.toString()));
    }

    @Override
    public boolean start(@Nullable Guard guard) {
        try {
            platform.plugin().getServer().getPluginManager().registerEvents(this, platform.plugin());
            if (guard != null) {
                CraftEngineRules rules = new CraftEngineRules(guard);
                this.rules = rules;
                CraftEngineProtection protection = new CraftEngineProtection(guard, rules);
                platform.plugin().getServer().getPluginManager().registerEvents(protection, platform.plugin());
                platform.plugin().getServer().getPluginManager().registerEvents(new CraftEngineArrows(guard, rules), platform.plugin());
                BukkitCraftEngine.instance().registerProtectionProvider(protection.provider());
            }
        } catch (LinkageError | RuntimeException e) {
            CraftEngineBridge.unsupported(platform, e);
            return false;
        }
        if (guard == null) {
            platform.plugin().getSLF4JLogger().warn("CraftEngine 家具、自定义方块和物品的保护已关闭");
        }
        platform.schedulers().io("读取 CraftEngine 资源包", this::readLast);
        return true;
    }

    // ———————————————————————— 物品 ————————————————————————

    @Override
    public CustomItems items(Player viewer) {
        return new CustomItems() {
            @Override
            public @Nullable ItemStack icon(String id) {
                return look(id, viewer);
            }

            @Override
            public @Nullable Sprite sprite(String id) {
                // 混淆之后贴图换了路径，文字里没法引用。
                if (Config.enableObfuscation() || pack.sprites().isEmpty()) {
                    return null;
                }
                ItemStack item = look(id, viewer);
                Key model = item == null ? null : item.getData(DataComponentTypes.ITEM_MODEL);
                return model == null ? null : pack.sprite(model.asString());
            }
        };
    }

    /// 自定义物品的模型、名称等可能只在发给客户端时才加上，所以先转换成客户端看到的样子，再只取外观：
    /// 这样得到的物品 CraftEngine 不会再改动，界面写的名称和说明不会被覆盖，也不带原物品的功能。
    private @Nullable ItemStack look(String id, Player viewer) {
        BukkitItemDefinition definition = CraftEngineItems.byId(id);
        if (definition == null) {
            if (reported.add(id)) {
                platform.plugin().getSLF4JLogger().warn("CraftEngine 里没有物品 {}，界面里用纸代替", id);
            }
            return null;
        }
        ItemStack item = definition.buildBukkitItem(viewer);
        ItemStack sent = BukkitItemManager.instance().s2c(item.clone(), BukkitAdaptor.adapt(viewer)).orElse(item);
        ItemStack look = ItemStack.of(sent.getType());
        look.copyDataFrom(sent, APPEARANCE::contains);
        return look;
    }

    @Override
    public @Nullable ItemStack create(String id, Player player) {
        BukkitItemDefinition definition = CraftEngineItems.byId(id);
        return definition == null ? null : definition.buildBukkitItem(player);
    }

    @Override
    public @Nullable String id(ItemStack item) {
        net.momirealms.craftengine.core.util.Key id = CraftEngineItems.getCustomItemId(item);
        return id == null ? null : id.asString();
    }

    @Override
    public boolean isCrop(Block block) {
        ImmutableBlockState state = CraftEngineBlocks.getCustomBlockState(block);
        return state != null && CraftEngineRules.isCrop(state.behavior());
    }

    @Override
    public @Nullable String id(Entity entity) {
        return entityIds.id(entity);
    }

    // ———————————————————————— 资源包 ————————————————————————

    /// 对话框的按钮只能放平面贴图，所以要从生成好的资源包里找出每个物品用的是哪一张。
    @EventHandler
    void onGenerate(AsyncResourcePackGenerateEvent event) {
        try {
            pack = PackIndex.read(event.resourcePackFolder());
            Path file = platform.plugin().getDataPath().resolve(LAST_PACK);
            Files.createDirectories(file.getParent());
            Files.writeString(file, event.zipFilePath().toAbsolutePath().toString());
        } catch (IOException | RuntimeException e) {
            platform.plugin().getSLF4JLogger().warn("读不了 CraftEngine 生成的资源包，对话框里不显示自定义物品的图标：{}", e.toString());
        }
        platform.ui().repaint();
    }

    private void readLast() {
        try {
            Path file = platform.plugin().getDataPath().resolve(LAST_PACK);
            Path zip = Files.exists(file) ? Path.of(Files.readString(file).strip())
                    : platform.plugin().getDataPath().resolveSibling("CraftEngine/generated/resource_pack.zip");
            if (Files.isRegularFile(zip)) {
                try (FileSystem files = FileSystems.newFileSystem(zip)) {
                    pack = PackIndex.read(files.getPath("/"));
                }
            }
        } catch (IOException | RuntimeException e) {
            // 收费版可以给压缩包加保护，这时读不了；重新生成一次就会从生成过程中取得内容。
            platform.plugin().getSLF4JLogger().info("读不了上次生成的 CraftEngine 资源包，执行一次 /ce reload all 之后，对话框里才会显示自定义物品的图标：{}",
                    e.toString());
        }
    }

    @EventHandler
    void onReload(CraftEngineReloadEvent event) {
        reported.clear();
        if (rules != null) {
            rules.clear();
        }
        platform.ui().repaint();
    }
}
