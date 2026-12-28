/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.nms.v26_1;

import cn.chlchun.yiyundomain.nms.Overlay;
import cn.chlchun.yiyundomain.nms.Reuse;
import com.mojang.math.Transformation;
import io.papermc.paper.adventure.PaperAdventure;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.ints.IntList;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Brightness;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Material;
import org.bukkit.craftbukkit.block.data.CraftBlockData;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.entity.Player;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

/// 用展示实体的数据包画图形。实体对象只用来生成数据包，从不加入世界。
///
/// 图形变化时修改原来的实体（见 [Reuse]），走远后先画好新的再删旧的，所以不会闪。
final class PacketOverlay implements Overlay {

    private static final int MAX_BUNDLE = 4096;
    /// 换一批时旧的多留一会儿，等客户端把新的画出来。
    private static final long OVERLAP_NANOS = 75_000_000L;
    /// 移动用几 tick 完成。比两次刷新的间隔长一点，连续推拉时看上去是连着动的。
    private static final int SMOOTH_TICKS = 3;

    // 按名称查找，不用 EntityType 里的常量：26.2 起常量搬到了另一个类，名称不会变。
    private static final EntityType<Display.BlockDisplay> BLOCK_DISPLAY = type("block_display");
    private static final EntityType<Display.ItemDisplay> ITEM_DISPLAY = type("item_display");
    private static final EntityType<Display.TextDisplay> TEXT_DISPLAY = type("text_display");
    private static final EntityType<Interaction> INTERACTION = type("interaction");

    /// 可见距离倍率，8 约等于 512 格。
    private static final float VIEW_RANGE = 8;

    private final Player player;
    private final Map<Element, Entity> shown = new HashMap<>();
    /// 已经被新的一批代替、等着删除的实体。
    private final IntList retired = new IntArrayList();
    private long retiredAt;
    private @Nullable ServerLevel level;
    private Vec3 anchor = Vec3.ZERO;
    private @Nullable Collection<Element> last;
    private @Nullable Monitor monitor;
    private int created;
    private int updated;
    private volatile Diagnostics diagnostics = new Diagnostics(0, 0, 0, 0, 0, 0, "idle");

    @Override
    public Diagnostics diagnostics() { return diagnostics; }

    @Override
    public void monitor(Monitor monitor) {
        this.monitor = monitor;
    }

    @SuppressWarnings("unchecked")
    private static <T extends Entity> EntityType<T> type(String name) {
        return (EntityType<T>) BuiltInRegistries.ENTITY_TYPE.getOptional(Identifier.withDefaultNamespace(name))
                .orElseThrow(() -> new IllegalStateException("没有实体类型 " + name));
    }

    PacketOverlay(Player player) {
        this.player = player;
    }

    @Override
    public void show(Collection<Element> elements) {
        show(elements, false);
    }

    @Override
    public void show(Collection<Element> elements, boolean editing) {
        if (elements.isEmpty() && shown.isEmpty() && retired.isEmpty()) {
            return;
        }
        ServerPlayer handle = ((CraftPlayer) player).getHandle();
        Vec3 position = handle.position();
        Reuse.Anchor action = Reuse.anchor(handle.level() == level, position.distanceToSqr(anchor));
        boolean moved = action != Reuse.Anchor.KEEP;
        boolean due = !retired.isEmpty() && System.nanoTime() - retiredAt > OVERLAP_NANOS;
        // 同一份内容：没有变化时每次给的都是它，不用逐个比较。
        if (elements == last && !moved && !due) {
            return;
        }
        boolean same = last == elements;
        last = elements;
        created = updated = 0;
        List<Packet<? super ClientGamePacketListener>> packets = new ArrayList<>();
        IntList removed = new IntArrayList();
        if (handle.level() != level) {
            // 换世界时客户端已经丢弃了所有实体。
            shown.clear();
            retired.clear();
            level = handle.level();
        }
        if (due || elements.isEmpty() || moved || !same) {
            removed.addAll(retired);
            retired.clear();
        }
        boolean swap = moved && !shown.isEmpty() && !elements.isEmpty();
        if (moved || shown.isEmpty()) {
            anchor = new Vec3(Math.floor(position.x), Math.floor(position.y), Math.floor(position.z));
        }
        if (!same || moved || shown.isEmpty()) {
            Set<Element> wanted = new LinkedHashSet<>(elements);
            if (swap) {
                shown.entrySet().removeIf(entry -> {
                    if (!(entry.getValue() instanceof Display.BlockDisplay)) { return false; }
                    (wanted.contains(entry.getKey()) ? retired : removed).add(entry.getValue().getId());
                    return true;
                });
                retiredAt = System.nanoTime();
            }
            update(wanted, handle.level(), packets, removed, editing && !swap);
        }
        if (!removed.isEmpty()) {
            packets.add(new ClientboundRemoveEntitiesPacket(removed));
        }
        if (!packets.isEmpty()) {
            int batches = 0;
            for (int start = 0; start < packets.size(); ) {
                int end = Math.min(start + MAX_BUNDLE, packets.size());
                if (end < packets.size() && (packets.get(end - 1) instanceof ClientboundAddEntityPacket
                        || packets.get(end - 1) instanceof ClientboundEntityPositionSyncPacket)) {
                    end--;
                }
                handle.connection.send(new ClientboundBundlePacket(packets.subList(start, end)));
                batches++;
                start = end;
            }
            if (monitor != null) {
                monitor.sent(created, updated, removed.size(), packets.size(), batches);
            }
            Diagnostics before = diagnostics;
            diagnostics = new Diagnostics(before.swaps() + (swap ? 1 : 0), before.created() + created,
                    before.updated() + updated, before.removed() + removed.size(), shown.size(), retired.size(),
                    elements.isEmpty() ? "clear" : swap ? action.name() : same ? before.reason() : editing ? "edit" : "scene");
        }
    }

    private void update(Set<Element> wanted, ServerLevel level, List<Packet<? super ClientGamePacketListener>> packets, IntList removed, boolean editing) {
        List<Element> stale = shown.keySet().stream().filter(element -> !wanted.contains(element)).toList();
        List<Element> fresh = wanted.stream().filter(element -> !shown.containsKey(element)).toList();
        for (Reuse.Change change : Reuse.match(of(Box.class, stale), of(Box.class, fresh))) {
            Display.BlockDisplay block = (Display.BlockDisplay) shown.remove(change.from());
            shown.put(change.to(), block);
            smooth(block, editing && change.smooth() && change.to().material() == Material.WHITE_CONCRETE);
            if (change.from().material() == change.to().material() && change.from().color() == change.to().color()) {
                transform(block, change.to());
            } else {
                place(block, change.to());
            }
            changed(block, packets);
            updated++;
        }
        if (stale.stream().anyMatch(Segment.class::isInstance)) {
            var reusable = of(Segment.class, stale).iterator();
            for (Segment segment : of(Segment.class, fresh)) {
                if (!reusable.hasNext()) { break; }
                Display.BlockDisplay block = (Display.BlockDisplay) shown.remove(reusable.next());
                shown.put(segment, block);
                transform(block, segment);
                changed(block, packets);
                updated++;
            }
        }
        List<Label> oldLabels = new ArrayList<>(of(Label.class, stale));
        for (Label label : of(Label.class, fresh)) {
            Label nearest = oldLabels.stream().min(Comparator.comparingDouble(old -> Math.abs(old.x() - label.x())
                    + Math.abs(old.y() - label.y()) + Math.abs(old.z() - label.z()))).orElse(null);
            if (nearest != null) {
                oldLabels.remove(nearest);
                Display.TextDisplay text = (Display.TextDisplay) shown.remove(nearest);
                shown.put(label, text);
                if (nearest.x() != label.x() || nearest.y() != label.y() || nearest.z() != label.z()) {
                    text.setPos(label.x(), label.y(), label.z());
                    packets.add(ClientboundEntityPositionSyncPacket.of(text));
                }
                if (!nearest.text().equals(label.text())) {
                    text.setText(PaperAdventure.asVanilla(label.text()));
                }
                if (nearest.scale() != label.scale()) {
                    scale(text, label);
                }
                changed(text, packets);
                updated++;
            }
        }
        for (Element element : stale) {
            Entity gone = shown.remove(element);
            if (gone != null) {
                removed.add(gone.getId());
            }
        }
        for (Element element : fresh) {
            if (!shown.containsKey(element)) {
                Entity display = create(element, level);
                shown.put(element, display);
                spawn(display, packets);
                created++;
            }
        }
    }

    private static <T extends Element> List<T> of(Class<T> type, List<Element> elements) {
        return elements.stream().filter(type::isInstance).map(type::cast).toList();
    }

    private static void spawn(Entity display, List<Packet<? super ClientGamePacketListener>> packets) {
        packets.add(new ClientboundAddEntityPacket(display.getId(), display.getUUID(), display.getX(),
                display.getY(), display.getZ(), 0, 0, display.getType(), 0, Vec3.ZERO, 0));
        packets.add(new ClientboundSetEntityDataPacket(display.getId(),
                display.getEntityData().getNonDefaultValues()));
        // 全部发出去了，以后只发改过的。
        display.getEntityData().packDirty();
    }

    /// 发送上次以来改过的属性。
    private static void changed(Entity display, List<Packet<? super ClientGamePacketListener>> packets) {
        List<SynchedEntityData.DataValue<?>> values = display.getEntityData().packDirty();
        if (values != null) {
            packets.add(new ClientboundSetEntityDataPacket(display.getId(), values));
        }
    }

    /// 接下来的变化是平滑过渡还是立即生效。
    private static void smooth(Display display, boolean smooth) {
        display.setTransformationInterpolationDuration(smooth ? SMOOTH_TICKS : 0);
        // 客户端收到这一项才重新开始计时，值没有变化时不会发送，所以在两个值之间来回换。
        display.setTransformationInterpolationDelay(display.getTransformationInterpolationDelay() == 0 ? -1 : 0);
    }

    /// 每种图形都真的生成一遍数据包，但不发送。方法被改名或删除时在这里就会出错，而不是等玩家用到时。
    void rehearse(ServerLevel level) {
        List<Packet<? super ClientGamePacketListener>> packets = new ArrayList<>();
        for (Element element : List.of(
                new Box(0, 0, 0, 1, 1, 1, Material.STONE, 0xFFFFFF),
                new Segment(0, 0, 0, 3, 4, 0, 5, 0xFFFFFF),
                new Label(0, 0, 0, net.kyori.adventure.text.Component.text("test")),
                new Model(0, 0, 0, new org.bukkit.inventory.ItemStack(Material.STONE), 1),
                new Target(0, 0, 0, 1, 1, "test"))) {
            Entity entity = create(element, level);
            spawn(entity, packets);
            if (entity instanceof Display.BlockDisplay block) {
                smooth(block, true);
                place(block, new Box(1, 0, 0, 1, 1, 1, Material.STONE, 0xFF0000));
            } else if (entity instanceof Display.TextDisplay text) {
                place(text, new Label(1, 0, 0, net.kyori.adventure.text.Component.text("moved"), 2));
                packets.add(ClientboundEntityPositionSyncPacket.of(text));
            }
            changed(entity, packets);
        }
        packets.add(new ClientboundRemoveEntitiesPacket(new IntArrayList(new int[] {0})));
        new ClientboundBundlePacket(packets);
    }

    @Override
    public @Nullable String tag(int entityId) {
        for (Map.Entry<Element, Entity> entry : shown.entrySet()) {
            if (entry.getValue().getId() == entityId && entry.getKey() instanceof Target target) {
                return target.tag();
            }
        }
        return null;
    }

    private static void transform(Display.BlockDisplay block, Segment segment) {
        float width = 0.055f;
        var direction = new Vector3f((float) segment.deltaX(), (float) segment.deltaY(), (float) segment.deltaZ());
        var rotation = new Quaternionf().rotationTo(new Vector3f(1, 0, 0), direction);
        var offset = rotation.transform(new Vector3f(0, -width / 2, -width / 2)).add((float) (segment.east() - block.getX()),
                (float) (segment.height() - block.getY()), (float) (segment.south() - block.getZ()));
        block.setGlowColorOverride(0xFF000000 | segment.color());
        block.setTransformation(new Transformation(offset, rotation, new Vector3f((float) segment.length(), width, width), new Quaternionf()));
    }

    private static void transform(Display.BlockDisplay block, Box box) {
        block.setTransformation(new Transformation(
                new Vector3f((float) (box.x() - block.getX()), (float) (box.y() - block.getY()), (float) (box.z() - block.getZ())),
                new Quaternionf(),
                new Vector3f((float) box.sizeX(), (float) box.sizeY(), (float) box.sizeZ()),
                new Quaternionf()));
    }

    private static void place(Display.BlockDisplay block, Box box) {
        block.setBlockState(((CraftBlockData) box.material().createBlockData()).getState());
        transform(block, box);
        block.setGlowingTag(box.color() >= 0);
        if (box.color() >= 0) {
            block.setGlowColorOverride(0xFF000000 | box.color());
        }
    }

    private static void place(Display.TextDisplay text, Label label) {
        text.setPos(label.x(), label.y(), label.z());
        text.setText(PaperAdventure.asVanilla(label.text()));
        scale(text, label);
    }

    private static void scale(Display.TextDisplay text, Label label) {
        text.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(label.scale()), new Quaternionf()));
    }

    private Entity create(Element element, ServerLevel level) {
        Display display;
        switch (element) {
            case Target target -> {
                Interaction area = new Interaction(INTERACTION, level);
                area.setPos(target.x(), target.y(), target.z());
                area.setWidth(target.width());
                area.setHeight(target.height());
                area.setResponse(true);
                return area;
            }
            case Box box -> {
                Display.BlockDisplay block = new Display.BlockDisplay(BLOCK_DISPLAY, level);
                // 实体都放在玩家所在的位置，用平移画到边界上：客户端只画所在区段已经渲染过的实体，
                // 放在边界上时，地下、背后或没有加载的部分会整条消失。
                block.setPos(anchor.x, anchor.y + 1, anchor.z);
                place(block, box);
                display = block;
            }
            case Segment segment -> {
                Display.BlockDisplay block = new Display.BlockDisplay(BLOCK_DISPLAY, level);
                block.setPos(anchor.x, anchor.y + 1, anchor.z);
                block.setBlockState(((CraftBlockData) Material.WHITE_CONCRETE.createBlockData()).getState());
                block.setGlowingTag(true);
                transform(block, segment);
                display = block;
            }
            case Model model -> {
                Display.ItemDisplay item = new Display.ItemDisplay(ITEM_DISPLAY, level);
                item.setPos(model.x(), model.y(), model.z());
                item.setItemStack(CraftItemStack.asNMSCopy(model.item()));
                item.setBillboardConstraints(Display.BillboardConstraints.VERTICAL);
                item.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(model.scale()), new Quaternionf()));
                display = item;
            }
            case Label label -> {
                Display.TextDisplay text = new Display.TextDisplay(TEXT_DISPLAY, level);
                place(text, label);
                text.getEntityData().set(Display.DATA_POS_ROT_INTERPOLATION_DURATION_ID, SMOOTH_TICKS);
                text.setBillboardConstraints(Display.BillboardConstraints.CENTER);
                text.setFlags(Display.TextDisplay.FLAG_SEE_THROUGH);
                display = text;
            }
        }
        display.setBrightnessOverride(Brightness.FULL_BRIGHT);
        display.setViewRange(VIEW_RANGE);
        return display;
    }
}
