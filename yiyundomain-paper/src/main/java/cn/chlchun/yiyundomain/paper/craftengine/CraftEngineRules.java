/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.craftengine;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.paper.config.Interactions;
import cn.chlchun.yiyundomain.paper.craftengine.ClickActions.Action;
import cn.chlchun.yiyundomain.paper.protection.Guard;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.momirealms.craftengine.bukkit.api.BukkitAdaptor;
import net.momirealms.craftengine.bukkit.api.CraftEngineBlocks;
import net.momirealms.craftengine.bukkit.block.behavior.ButtonBlockBehavior;
import net.momirealms.craftengine.bukkit.block.behavior.CropBlockBehavior;
import net.momirealms.craftengine.bukkit.block.behavior.DisplayItemBlockBehavior;
import net.momirealms.craftengine.bukkit.block.behavior.DoorBlockBehavior;
import net.momirealms.craftengine.bukkit.block.behavior.DoubleHighBlockBehavior;
import net.momirealms.craftengine.bukkit.block.behavior.DrawerBlockBehavior;
import net.momirealms.craftengine.bukkit.block.behavior.FenceBlockBehavior;
import net.momirealms.craftengine.bukkit.block.behavior.FenceGateBlockBehavior;
import net.momirealms.craftengine.bukkit.block.behavior.GrassBlockBehavior;
import net.momirealms.craftengine.bukkit.block.behavior.ItemFrameBlockBehavior;
import net.momirealms.craftengine.bukkit.block.behavior.MultiHighBlockBehavior;
import net.momirealms.craftengine.bukkit.block.behavior.SaplingBlockBehavior;
import net.momirealms.craftengine.bukkit.block.behavior.SeatBlockBehavior;
import net.momirealms.craftengine.bukkit.block.behavior.SimpleStorageBlockBehavior;
import net.momirealms.craftengine.bukkit.block.behavior.StemBlockBehavior;
import net.momirealms.craftengine.bukkit.block.behavior.ToggleableLampBlockBehavior;
import net.momirealms.craftengine.bukkit.block.behavior.TrapDoorBlockBehavior;
import net.momirealms.craftengine.bukkit.block.behavior.VerticalCropBlockBehavior;
import net.momirealms.craftengine.bukkit.block.behavior.VineCropBodyBlockBehavior;
import net.momirealms.craftengine.bukkit.block.behavior.VineCropHeadBlockBehavior;
import net.momirealms.craftengine.bukkit.entity.furniture.BukkitFurniture;
import net.momirealms.craftengine.bukkit.entity.furniture.behavior.DisplayItemFurnitureBehaviorTemplate;
import net.momirealms.craftengine.bukkit.entity.furniture.behavior.SimpleStorageFurnitureBehaviorTemplate;
import net.momirealms.craftengine.bukkit.plugin.user.BukkitServerPlayer;
import net.momirealms.craftengine.bukkit.util.LocationUtils;
import net.momirealms.craftengine.bukkit.world.BukkitExistingBlock;
import net.momirealms.craftengine.core.block.BlockDefinition;
import net.momirealms.craftengine.core.block.ImmutableBlockState;
import net.momirealms.craftengine.core.block.behavior.BlockBehavior;
import net.momirealms.craftengine.core.block.property.Property;
import net.momirealms.craftengine.core.block.property.type.DoubleBlockHalf;
import net.momirealms.craftengine.core.entity.furniture.FurnitureDefinition;
import net.momirealms.craftengine.core.entity.furniture.FurnitureVariant;
import net.momirealms.craftengine.core.entity.furniture.behavior.FurnitureBehaviorTemplate;
import net.momirealms.craftengine.core.entity.furniture.hitbox.FurnitureHitBox;
import net.momirealms.craftengine.core.entity.furniture.hitbox.FurnitureHitBoxConfig;
import net.momirealms.craftengine.core.entity.player.InteractionHand;
import net.momirealms.craftengine.core.item.Item;
import net.momirealms.craftengine.core.item.ItemDefinition;
import net.momirealms.craftengine.core.plugin.context.Context;
import net.momirealms.craftengine.core.plugin.context.ContextHolder;
import net.momirealms.craftengine.core.plugin.context.EventTrigger;
import net.momirealms.craftengine.core.plugin.context.PlayerOptionalContext;
import net.momirealms.craftengine.core.plugin.context.number.NumberProvider;
import net.momirealms.craftengine.core.plugin.context.parameter.DirectContextParameters;
import net.momirealms.craftengine.core.util.Cancellable;
import net.momirealms.craftengine.core.world.WorldPosition;
import net.momirealms.craftengine.libraries.antigrieflib.Flag;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;

/// 对 CraftEngine 的方块、家具、物品做一件事，需要在哪些位置有哪些权限。
///
/// 看的是这一次点击会做什么，而不是点了什么：同一把椅子，坐下看"家具"，转动看"装饰"。
/// 服主在 `advanced/interactions.yml` 里为它的 ID 指定了权限时，只看指定的那一个。
final class CraftEngineRules {

    /// @param at 检查哪里的领地
    record Need(int flag, Location at) {
    }

    private record Click(Object definition, EventTrigger trigger) {
    }

    private final Guard guard;
    private final FurnitureSeats seats = FurnitureSeats.detect();
    private final int place;
    private final int breaking;
    private final int decoration;
    private final int chest;
    private final int itemFrame;
    private final int furniture;
    private final int door;
    private final int trapdoor;
    private final int fenceGate;
    private final int button;
    private final int lever;
    private final int plate;
    private final int plant;
    private final int harvest;
    private final int bonemeal;
    private final int leash;
    private final int pvp;
    private final int monster;
    private final int animal;
    /// 读过的动作。CraftEngine 重新加载后所有定义都会换成新的，那时清空。
    private final Map<Click, ClickActions> actions = new ConcurrentHashMap<>();
    /// 有没有能被箭按下的按钮；还没看过时为空。
    private volatile @Nullable Boolean hasArrowButtons;

    CraftEngineRules(Guard guard) {
        this.guard = guard;
        place = guard.id("build.place");
        breaking = guard.id("build.break");
        decoration = guard.id("build.decoration");
        chest = guard.id("container.chest");
        itemFrame = guard.id("container.item_frame");
        furniture = guard.id("interact.furniture");
        door = guard.id("interact.door");
        trapdoor = guard.id("interact.trapdoor");
        fenceGate = guard.id("interact.fence_gate");
        button = guard.id("redstone.button");
        lever = guard.id("redstone.lever");
        plate = guard.id("redstone.pressure_plate");
        plant = guard.id("farming.plant");
        harvest = guard.id("farming.harvest");
        bonemeal = guard.id("farming.bonemeal");
        leash = guard.id("entity.leash");
        pvp = guard.id("combat.pvp");
        monster = guard.id("combat.monster");
        animal = guard.id("combat.animal");
    }

    void clear() {
        actions.clear();
        hasArrowButtons = null;
    }

    private @Nullable Integer configured(Object id) {
        return guard.interactions().custom(id.toString());
    }

    static boolean isCrop(BlockBehavior behavior) {
        return is(behavior, CropBlockBehavior.class) || is(behavior, VerticalCropBlockBehavior.class)
                || is(behavior, StemBlockBehavior.class) || is(behavior, VineCropHeadBlockBehavior.class)
                || is(behavior, VineCropBodyBlockBehavior.class);
    }

    /// 一个方块可以同时有几种行为。
    static boolean is(BlockBehavior behavior, Class<?> type) {
        return behavior.getFirst(type) != null;
    }

    // ———————————————————————— 点击方块 ————————————————————————

    /// @param isRight 右键；否则是左键
    /// @param isTrusted CraftEngine 不会为这个玩家询问我们，所以要把它会问的也一起检查
    List<Need> click(BukkitServerPlayer player, ImmutableBlockState state, Block block, InteractionHand hand, boolean isRight,
                     boolean isTrusted) {
        // 展示柜在潜行且手里有物品时也会调灯。两个半格都能操作同一件展品。
        DisplayCase display = isRight ? DisplayCase.of(state) : null;
        if (display != null) {
            Location at = block.getLocation();
            boolean editing = player.platformPlayer().isSneaking();
            List<Need> checks = new ArrayList<>(2);
            addDisplayCheck(checks, state, at, editing);
            Location other = display.other(state, at);
            if (other != null) {
                // 只有服主按 ID 改过权限才需要读取另一格。检查边界时避免加载区块。
                ImmutableBlockState neighbor = guard.interactions().hasCustomMappings() && other.isChunkLoaded()
                        ? CraftEngineBlocks.getCustomBlockState(other.getBlock()) : null;
                addDisplayCheck(checks, neighbor, other, editing);
            }
            return checks;
        }
        BlockDefinition definition = state.owner().value();
        ClickActions known = actions.computeIfAbsent(new Click(definition, isRight ? EventTrigger.RIGHT_CLICK : EventTrigger.LEFT_CLICK),
                click -> ClickActions.read(definition.eventFunctions(click.trigger()), name -> isSwitch(definition, name)));
        // 潜行并且手里有东西时是在使用物品，例如贴着方块放置；配置的动作这时仍然会执行。
        // 左键从抽屉里拿东西：只为 CraftEngine 不询问的玩家检查，否则会妨碍有建造权限的人拆掉抽屉。
        boolean hasBehavior = isRight ? !isUsingItem(player) : isTrusted && is(state.behavior(), DrawerBlockBehavior.class);
        if (!hasBehavior && known.isEmpty()) {
            return List.of();
        }
        Location at = block.getLocation();
        Integer configured = configured(definition.id());
        if (configured != null) {
            return needs(configured, at);
        }
        List<Need> needs = new ArrayList<>();
        if (!known.isEmpty()) {
            Context context = context(player, hand, player.getItemInHand(hand), LocationUtils.toWorldPosition(at),
                    builder -> builder.withParameter(DirectContextParameters.CUSTOM_BLOCK_STATE, state)
                            .withParameter(DirectContextParameters.BLOCK, new BukkitExistingBlock(block)));
            boolean isCrop = isCrop(state.behavior());
            for (Action action : main(known.running(context))) {
                Location target = target(action, context, at);
                boolean isSelf = isSameCell(target, at);
                int flag = switch (action.effect()) {
                    case USE -> furniture;
                    case SWITCH -> isSelf ? furniture : place;
                    case TURN -> !isSelf ? place : isCrop ? harvest : decoration;
                    case PLACE, ENTITY -> isSelf && isCrop ? harvest : place;
                    case BREAK -> isSelf && isCrop ? harvest : breaking;
                    case FURNITURE -> decoration;
                };
                needs.add(new Need(flag, target));
            }
        }
        if (hasBehavior) {
            needs.addAll(needs(behavior(state.behavior(), player.isSecondaryUseActive()), at));
        }
        return needs;
    }

    private int displayFlag(@Nullable ImmutableBlockState state, boolean editing) {
        Integer override = state == null ? null : configured(state.owner().value().id());
        if (override != null) {
            return override;
        }
        return editing ? decoration : itemFrame;
    }

    private void addDisplayCheck(List<Need> needs, @Nullable ImmutableBlockState state, Location at, boolean editing) {
        int flag = displayFlag(state, editing);
        if (flag != Interactions.NONE) {
            needs.add(new Need(flag, at));
        }
    }

    private static boolean isSwitch(BlockDefinition definition, String name) {
        Property<?> property = definition.getProperty(name);
        return property != null && property.valueClass() == Boolean.class;
    }

    private static boolean isUsingItem(BukkitServerPlayer player) {
        return player.isSecondaryUseActive() && !(player.getItemInHand(InteractionHand.MAIN_HAND).isEmpty()
                && player.getItemInHand(InteractionHand.OFF_HAND).isEmpty());
    }

    /// 右键时方块自己做的事需要的权限；什么也不做时为 [Interactions#NONE]。
    private int behavior(BlockBehavior behavior, boolean isSneaking) {
        if (is(behavior, SimpleStorageBlockBehavior.class) || is(behavior, DrawerBlockBehavior.class)) {
            return chest;
        }
        if (is(behavior, ItemFrameBlockBehavior.class) || is(behavior, DisplayItemBlockBehavior.class)) {
            return itemFrame;
        }
        if (is(behavior, DoorBlockBehavior.class)) {
            return door;
        }
        if (is(behavior, TrapDoorBlockBehavior.class)) {
            return trapdoor;
        }
        if (is(behavior, FenceGateBlockBehavior.class)) {
            return fenceGate;
        }
        if (is(behavior, ButtonBlockBehavior.class)) {
            return button;
        }
        if (is(behavior, ToggleableLampBlockBehavior.class)) {
            return lever;
        }
        return !isSneaking && is(behavior, SeatBlockBehavior.class) ? furniture : Interactions.NONE;
    }

    // ———————————————————————— 点击家具 ————————————————————————

    List<Need> click(BukkitServerPlayer player, BukkitFurniture clicked, InteractionHand hand, @Nullable FurnitureHitBox hitBox) {
        FurnitureDefinition definition = clicked.config;
        Location at = clicked.location();
        Integer configured = configured(definition.id());
        if (configured != null) {
            return needs(configured, at);
        }
        // 潜行时椅子不能坐，但是潜不潜行是客户端说的，所以这里不看。
        int flag = behavior(definition);
        if (flag == Interactions.NONE && seats.hasSeats(hitBox)) {
            flag = furniture;
        }
        List<Need> needs = new ArrayList<>(needs(flag, at));
        ClickActions known = actions.computeIfAbsent(new Click(definition, EventTrigger.RIGHT_CLICK),
                click -> ClickActions.read(definition.eventFunctions(click.trigger()), null));
        if (known.isEmpty()) {
            return needs;
        }
        Context context = context(player, hand, player.getItemInHand(InteractionHand.MAIN_HAND), clicked.position(),
                builder -> builder.withParameter(DirectContextParameters.FURNITURE, clicked));
        for (Action action : main(known.running(context))) {
            Location target = target(action, context, at);
            switch (action.effect()) {
                case USE -> needs.add(new Need(furniture, at));
                case BREAK -> needs.add(new Need(breaking, target));
                case SWITCH, TURN, PLACE, ENTITY -> needs.add(new Need(place, target));
                case FURNITURE -> {
                    needs.add(new Need(decoration, target));
                    if (action.turn() != null) {
                        // 转过去之后占的格子可能在别人那边。
                        Location turned = at.clone();
                        turned.setYaw(at.getYaw() + action.turn().getFloat(context));
                        needs.addAll(occupied(clicked.currentVariant(), turned));
                    }
                }
            }
        }
        return needs;
    }

    private int behavior(FurnitureDefinition definition) {
        int flag = Interactions.NONE;
        for (FurnitureBehaviorTemplate behavior : definition.behaviors()) {
            switch (behavior) {
                case SimpleStorageFurnitureBehaviorTemplate _ -> {
                    return chest;
                }
                case DisplayItemFurnitureBehaviorTemplate _ -> {
                    return itemFrame;
                }
                default -> {
                    if (seats.isSeat(behavior)) {
                        flag = furniture;
                    }
                }
            }
        }
        return flag;
    }

    /// 打开这个家具时 CraftEngine 会再问一次能不能打开容器。
    boolean holdsItems(FurnitureDefinition definition) {
        int flag = behavior(definition);
        return flag == chest || flag == itemFrame;
    }

    // ———————————————————————— 放置 ————————————————————————

    List<Need> place(FurnitureVariant variant, Location at) {
        List<Need> needs = new ArrayList<>(needs(decoration, at));
        needs.addAll(occupied(variant, at));
        return needs;
    }

    /// 家具的碰撞箱占到的每一格。
    private List<Need> occupied(FurnitureVariant variant, Location at) {
        WorldPosition position = LocationUtils.toWorldPosition(at);
        List<Need> needs = new ArrayList<>();
        for (FurnitureHitBoxConfig<?> box : variant.hitBoxConfigs()) {
            box.prepareBoundingBox(position, bounds -> {
                Cuboid cells = Occupied.cells(bounds.minX, bounds.minY, bounds.minZ, bounds.maxX, bounds.maxY, bounds.maxZ);
                for (int x = cells.minX(); x <= cells.maxX(); x++) {
                    for (int y = cells.minY(); y <= cells.maxY(); y++) {
                        for (int z = cells.minZ(); z <= cells.maxZ(); z++) {
                            needs.add(new Need(decoration, new Location(at.getWorld(), x, y, z)));
                        }
                    }
                }
            }, true);
        }
        return needs;
    }

    /// 原版放置事件检查主格。这里提前检查会一起放下的副格和上方方块。
    List<Need> place(ImmutableBlockState state, Location at) {
        if (DisplayCase.of(state) == DisplayCase.ROOT) {
            Location wing = DisplayCase.ROOT.other(state, at);
            return wing == null ? List.of() : needs(place, wing);
        }
        int flag = isCrop(state.behavior()) ? plant : place;
        List<Need> needs = new ArrayList<>();
        for (int above = 1; above <= layersAbove(state); above++) {
            needs.add(new Need(flag, at.clone().add(0, above, 0)));
        }
        return needs;
    }

    /// 原版破坏事件只检查玩家点到的一格。另一格可能在相邻领地里。
    boolean deniesOtherHalf(Player player, ImmutableBlockState state, Location at) {
        DisplayCase display = DisplayCase.of(state);
        Location other = display == null ? null : display.other(state, at);
        return other != null && guard.denies(player, other, breaking);
    }

    private static int layersAbove(ImmutableBlockState state) {
        BlockBehavior behavior = state.behavior();
        DoorBlockBehavior door = behavior.getFirst(DoorBlockBehavior.class);
        DoubleHighBlockBehavior two = behavior.getFirst(DoubleHighBlockBehavior.class);
        MultiHighBlockBehavior many = behavior.getFirst(MultiHighBlockBehavior.class);
        if (many != null) {
            return many.property.max - state.get(many.property);
        }
        return door != null && state.get(door.halfProperty) == DoubleBlockHalf.LOWER
                || two != null && state.get(two.halfProperty) == DoubleBlockHalf.LOWER ? 1 : 0;
    }

    // ———————————————————————— 使用物品 ————————————————————————

    /// 物品的放置由放置事件检查，这里只看服主给物品配置的点击动作。
    ///
    /// @param block 点到的方块；对着空气或者生物使用时为空
    /// @param entity 点到的生物
    /// @param at 点到的位置；对着空气时是玩家自己的位置
    List<Need> use(BukkitServerPlayer player, InteractionHand hand, boolean isRight, @Nullable Block block, @Nullable Entity entity,
                   Location at) {
        Item item = player.getItemInHand(hand);
        ItemDefinition definition = item.isEmpty() ? null : item.getDefinition().orElse(null);
        if (definition == null) {
            return List.of();
        }
        ClickActions known = actions.computeIfAbsent(new Click(definition, isRight ? EventTrigger.RIGHT_CLICK : EventTrigger.LEFT_CLICK),
                click -> ClickActions.read(definition.eventFunctions(click.trigger()), null));
        if (known.isEmpty()) {
            return List.of();
        }
        Integer configured = configured(definition.id());
        if (configured != null) {
            return needs(configured, at);
        }
        Context context = context(player, hand, item, LocationUtils.toWorldPosition(at), builder -> {
            if (block != null) {
                builder.withParameter(DirectContextParameters.BLOCK, new BukkitExistingBlock(block));
            }
            if (entity != null) {
                builder.withParameter(DirectContextParameters.ENTITY, BukkitAdaptor.adapt(entity));
            }
        });
        List<Need> needs = new ArrayList<>();
        for (Action action : known.running(context)) {
            Location target = target(action, context, at);
            switch (action.effect()) {
                case USE -> {
                }
                case SWITCH, TURN, PLACE -> needs.add(new Need(place, target));
                case BREAK -> needs.add(new Need(breaking, target));
                case FURNITURE -> needs.add(new Need(decoration, target));
                case ENTITY -> {
                    if (entity != null) {
                        needs.add(new Need(attack(entity), at));
                    }
                }
            }
        }
        return needs;
    }

    int attack(Entity entity) {
        return entity instanceof Player ? pvp : entity instanceof Enemy ? monster : animal;
    }

    // ———————————————————————— CraftEngine 询问时 ————————————————————————

    /// CraftEngine 要对一个自定义方块做 `asked` 这件事。
    int asked(Flag<?> asked, @Nullable ImmutableBlockState state) {
        if (state != null && DisplayCase.of(state) != null) {
            if (asked == Flag.PLACE) {
                return place;
            }
            if (asked == Flag.BREAK) {
                return breaking;
            }
            if (asked == Flag.OPEN_CONTAINER || asked == Flag.INTERACT) {
                return displayFlag(state, asked == Flag.INTERACT);
            }
        }
        if (asked == Flag.PLACE || asked == Flag.BREAK) {
            return decoration;
        }
        if (state != null) {
            BlockBehavior behavior = state.behavior();
            // 催熟和拴绳不是方块自己的点击动作，不看服主为方块指定的权限。
            if (asked == Flag.INTERACT) {
                if (isCrop(behavior) || is(behavior, SaplingBlockBehavior.class) || is(behavior, GrassBlockBehavior.class)) {
                    return bonemeal;
                }
                if (is(behavior, FenceBlockBehavior.class)) {
                    return leash;
                }
            }
            Integer configured = configured(state.owner().value().id());
            if (configured != null) {
                return configured;
            }
            int own = asked == Flag.USE_PRESSURE_PLATE ? plate : behavior(behavior, false);
            if (own != Interactions.NONE) {
                return own;
            }
        }
        return asked == Flag.OPEN_CONTAINER ? chest : asked == Flag.OPEN_DOOR ? door : asked == Flag.USE_BUTTON ? button
                : asked == Flag.USE_PRESSURE_PLATE ? plate : furniture;
    }

    int asked(Flag<?> asked, Entity entity) {
        return asked == Flag.DAMAGE_ENTITY ? attack(entity) : furniture;
    }

    // ———————————————————————— 箭 ————————————————————————

    boolean hasArrowButtons() {
        Boolean known = hasArrowButtons;
        if (known == null) {
            known = CraftEngineBlocks.loadedBlocks().values().stream().anyMatch(block -> isArrowButton(block.defaultState()));
            hasArrowButtons = known;
        }
        return known;
    }

    static boolean isArrowButton(Block block) {
        return isArrowButton(CraftEngineBlocks.getCustomBlockState(block));
    }

    private static boolean isArrowButton(@Nullable ImmutableBlockState state) {
        ButtonBlockBehavior button = state == null ? null : state.behavior().getFirst(ButtonBlockBehavior.class);
        return button != null && button.canButtonBeActivatedByArrows;
    }

    boolean deniesArrow(UUID shooter, Block button) {
        return denies(shooter, button, asked(Flag.USE_BUTTON, CraftEngineBlocks.getCustomBlockState(button)));
    }

    // ———————————————————————— 工具 ————————————————————————

    boolean denies(UUID culprit, Block block, int flag) {
        return flag != Interactions.NONE && guard.denies(culprit, block, flag);
    }

    /// 收割、转动时附带的声音和手里物品的变化不另外看"家具"。
    private static List<Action> main(List<Action> running) {
        List<Action> changes = running.stream().filter(action -> action.effect() != ClickActions.Effect.USE).toList();
        return changes.isEmpty() ? running : changes;
    }

    private static List<Need> needs(int flag, Location at) {
        return flag == Interactions.NONE ? List.of() : List.of(new Need(flag, at));
    }

    /// 和 CraftEngine 执行动作时用的内容相同，这样条件判断的结果才相同。
    private static Context context(BukkitServerPlayer player, InteractionHand hand, Item item, WorldPosition at,
                                   java.util.function.Consumer<ContextHolder.Builder> more) {
        ContextHolder.Builder builder = ContextHolder.builder().withParameter(DirectContextParameters.PLAYER, player)
                .withParameter(DirectContextParameters.HAND, hand)
                .withParameter(DirectContextParameters.EVENT, Cancellable.dummy())
                .withParameter(DirectContextParameters.POSITION, at)
                .withOptionalParameter(DirectContextParameters.ITEM_IN_HAND, item.isEmpty() ? null : item);
        more.accept(builder);
        return PlayerOptionalContext.of(player, builder);
    }

    /// 动作写了自己的位置时是那里，否则是点到的地方。
    private static Location target(Action action, Context context, Location clicked) {
        if (action.x() == null || action.y() == null || action.z() == null) {
            return clicked;
        }
        try {
            return new Location(clicked.getWorld(), cell(action.x(), context), cell(action.y(), context), cell(action.z(), context));
        } catch (RuntimeException e) {
            // 位置用到了执行时才有的内容。
            return clicked;
        }
    }

    private static int cell(NumberProvider number, Context context) {
        return (int) Math.floor(number.getDouble(context));
    }

    private static boolean isSameCell(Location a, Location b) {
        return a.getBlockX() == b.getBlockX() && a.getBlockY() == b.getBlockY() && a.getBlockZ() == b.getBlockZ();
    }
}
