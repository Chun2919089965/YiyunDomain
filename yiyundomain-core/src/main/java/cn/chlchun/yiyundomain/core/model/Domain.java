/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.core.model;

import cn.chlchun.yiyundomain.api.DomainEditor;
import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainState;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import cn.chlchun.yiyundomain.api.domain.FreezeReason;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.TriState;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

/// 领地。不可变：每次修改生成新实例，同时 `version` 加 1。
///
/// 构造时只检查自身的一致性（例如"顶层领地深度为 0"、"冻结必须有原因"）；
/// 和其他领地相关的不变量（重叠、在父领地内……）由 `DomainRules` 统一校验。
///
/// @param displayName  富文本显示名（MiniMessage 源码），可空，不要求唯一
/// @param ownerSince   成为当前主人的时间，用于"买到后一段时间内不能转卖"
/// @param server       归属服
/// @param parentId     父领地；为空表示顶层领地
/// @param detachedFrom 父领地归档时被挂到上一级的子领地，记录原来的父领地，恢复时据此挂回
public record Domain(
        DomainId id,
        String name,
        @Nullable String displayName,
        UUID owner,
        Instant ownerSince,
        ServerId server,
        UUID world,
        DomainShape shape,
        @Nullable DomainId parentId,
        int depth,
        DomainState state,
        Set<FreezeReason> freezeReasons,
        @Nullable Instant archivedAt,
        @Nullable DomainId detachedFrom,
        Appearance appearance,
        @Nullable Position teleport,
        DomainSettings settings,
        Attachments attachments,
        RuleSet envRules,
        RuleSet guestRules,
        long version,
        Instant createdAt,
        Instant updatedAt) implements DomainView, DomainSummary {

    public Domain {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(ownerSince, "ownerSince");
        Objects.requireNonNull(server, "server");
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(shape, "shape");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(appearance, "appearance");
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(attachments, "attachments");
        Objects.requireNonNull(envRules, "envRules");
        Objects.requireNonNull(guestRules, "guestRules");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(updatedAt, "updatedAt");
        freezeReasons = Set.copyOf(freezeReasons);
        if (name.isBlank()) {
            throw new IllegalArgumentException("领地名称不能为空");
        }
        if (depth < 0 || (parentId == null) != (depth == 0)) {
            throw new IllegalArgumentException("顶层领地深度必须为 0，子领地深度必须大于 0: " + id);
        }
        if (id.equals(parentId)) {
            throw new IllegalArgumentException("领地不能以自己为父领地: " + id);
        }
        switch (state) {
            case ACTIVE -> require(freezeReasons.isEmpty(), "正常状态不能有冻结原因", id);
            case FROZEN -> require(!freezeReasons.isEmpty(), "冻结状态必须至少有一个冻结原因", id);
            case ARCHIVED -> { }
        }
        require((archivedAt != null) == (state == DomainState.ARCHIVED), "只有归档状态才有归档时间", id);
        require(version >= 0, "版本号不能为负数", id);
    }

    private static void require(boolean condition, String message, DomainId id) {
        if (!condition) {
            throw new IllegalArgumentException(message + ": " + id);
        }
    }

    /// 新建一块领地：正常状态、默认设置、没有规则，版本号为 1。
    ///
    /// @param parent 父领地，顶层领地传 `null`；深度据此计算
    public static Domain create(DomainId id, String name, UUID owner, ServerId server, UUID world,
                                Cuboid bounds, @Nullable Domain parent, Instant now) {
        return create(id, name, owner, server, world, DomainShape.of(bounds), parent, now);
    }

    public static Domain create(DomainId id, String name, UUID owner, ServerId server, UUID world,
                                DomainShape shape, @Nullable Domain parent, Instant now) {
        return new Domain(id, name, null, owner, now, server, world, shape,
                parent == null ? null : parent.id(), parent == null ? 0 : parent.depth() + 1,
                DomainState.ACTIVE, Set.of(), null, null, Appearance.EMPTY, null,
                DomainSettings.DEFAULT, Attachments.EMPTY, RuleSet.EMPTY, RuleSet.EMPTY,
                1, now, now);
    }

    @Override
    public String serverId() { return server.value(); }

    @Override
    public Optional<String> display() { return Optional.ofNullable(displayName); }

    @Override
    public Optional<DomainEditor.Spot> teleportPoint() {
        return teleport == null ? Optional.empty() : Optional.of(new DomainEditor.Spot(teleport.x(), teleport.y(), teleport.z(),
                teleport.yaw(), teleport.pitch()));
    }

    @Override
    public DomainEditor.Decoration decoration() {
        return new DomainEditor.Decoration(displayName, appearance.icon(), appearance.description(), appearance.enterMessage(), appearance.leaveMessage());
    }

    @Override
    public DomainEditor.Inheritance inheritance() {
        return new DomainEditor.Inheritance(settings.inheritMembers(), settings.inheritRules());
    }

    @Override
    public Map<FlagKey, TriState> guestPermissions() { return guestRules.values(); }

    @Override
    public Map<FlagKey, TriState> environmentPermissions() { return envRules.values(); }

    @Override
    public Map<String, String> data(String namespace) { return attachments.data().getOrDefault(namespace, Map.of()); }

    @Override
    public Optional<DomainId> parent() {
        return Optional.ofNullable(parentId);
    }

    @Override
    public boolean isTopLevel() {
        return parentId == null;
    }

    /// 生成修改后的新实例：`version` 加 1，`updatedAt` 设为 `now`。
    ///
    /// ```java
    /// Domain resized = domain.update(now, e -> e.bounds(newBounds));
    /// ```
    public Domain update(Instant now, Consumer<Editor> changes) {
        Editor editor = new Editor(this);
        changes.accept(editor);
        return editor.build(version + 1, now);
    }

    /// 在同一次修改里继续调整：不增加版本号，也不更新 `updatedAt`。只用于还没有提交的实例。
    public Domain amend(Consumer<Editor> changes) {
        Editor editor = new Editor(this);
        changes.accept(editor);
        return editor.build(version, updatedAt);
    }

    @Override
    public Cuboid bounds() { return shape.envelope(); }

    public Domain withBounds(Cuboid bounds, Instant now) {
        return update(now, e -> e.bounds(bounds));
    }

    public Domain withRules(RuleSet envRules, RuleSet guestRules, Instant now) {
        return update(now, e -> e.envRules(envRules).guestRules(guestRules));
    }

    public Domain withSettings(DomainSettings settings, Instant now) {
        return update(now, e -> e.settings(settings));
    }

    /// 转让：更换主人，同时更新 `ownerSince`。
    public Domain withOwner(UUID owner, Instant now) {
        return update(now, e -> e.owner(owner).ownerSince(now));
    }

    /// [Domain#update] 使用的可变编辑器。只在一次 `update` 调用内有效。
    public static final class Editor {
        private final DomainId id;
        private String name;
        private @Nullable String displayName;
        private UUID owner;
        private Instant ownerSince;
        private ServerId server;
        private UUID world;
        private DomainShape shape;
        private @Nullable DomainId parentId;
        private int depth;
        private DomainState state;
        private Set<FreezeReason> freezeReasons;
        private @Nullable Instant archivedAt;
        private @Nullable DomainId detachedFrom;
        private Appearance appearance;
        private @Nullable Position teleport;
        private DomainSettings settings;
        private Attachments attachments;
        private RuleSet envRules;
        private RuleSet guestRules;
        private final Instant createdAt;

        private Editor(Domain d) {
            this.id = d.id;
            this.name = d.name;
            this.displayName = d.displayName;
            this.owner = d.owner;
            this.ownerSince = d.ownerSince;
            this.server = d.server;
            this.world = d.world;
            this.shape = d.shape;
            this.parentId = d.parentId;
            this.depth = d.depth;
            this.state = d.state;
            this.freezeReasons = d.freezeReasons;
            this.archivedAt = d.archivedAt;
            this.detachedFrom = d.detachedFrom;
            this.appearance = d.appearance;
            this.teleport = d.teleport;
            this.settings = d.settings;
            this.attachments = d.attachments;
            this.envRules = d.envRules;
            this.guestRules = d.guestRules;
            this.createdAt = d.createdAt;
        }

        /// 换到另一台服务器的另一个世界（迁移归属服）。同一棵领地树必须一起换。
        public Editor place(ServerId server, UUID world) {
            this.server = server;
            this.world = world;
            return this;
        }

        public Editor name(String name) {
            this.name = name;
            return this;
        }

        public Editor displayName(@Nullable String displayName) {
            this.displayName = displayName;
            return this;
        }

        public Editor owner(UUID owner) {
            var look = appearance.map();
            if (!this.owner.equals(owner) && look.publishedBy() != null) {
                appearance = appearance.withMap(new Appearance.MapLook(look.label(), look.fill(), look.stroke(), look.opacity(),
                        look.hidden(), look.hideOwner(), look.hideDescription(), look.hideMembers()));
            }
            this.owner = owner;
            return this;
        }

        public Editor ownerSince(Instant ownerSince) {
            this.ownerSince = ownerSince;
            return this;
        }

        public Editor bounds(Cuboid bounds) {
            if (shape.regions().size() != 1) { throw new IllegalStateException("Specify region id"); }
            return shape(shape.resize(shape.regions().getFirst().id(), bounds));
        }

        public Editor shape(DomainShape shape) {
            this.shape = shape;
            return this;
        }

        /// 设置父领地和深度（两者必须一致：父领地为空时深度为 0）。
        public Editor parent(@Nullable DomainId parentId, int depth) {
            this.parentId = parentId;
            this.depth = depth;
            return this;
        }

        public Editor state(DomainState state, Set<FreezeReason> freezeReasons, @Nullable Instant archivedAt) {
            this.state = state;
            this.freezeReasons = freezeReasons;
            this.archivedAt = archivedAt;
            return this;
        }

        public Editor detachedFrom(@Nullable DomainId detachedFrom) {
            this.detachedFrom = detachedFrom;
            return this;
        }

        public Editor appearance(Appearance appearance) {
            this.appearance = appearance;
            return this;
        }

        public Editor teleport(@Nullable Position teleport) {
            this.teleport = teleport;
            return this;
        }

        public Editor settings(DomainSettings settings) {
            this.settings = settings;
            return this;
        }

        public Editor attachments(Attachments attachments) {
            this.attachments = attachments;
            return this;
        }

        public Editor envRules(RuleSet envRules) {
            this.envRules = envRules;
            return this;
        }

        public Editor guestRules(RuleSet guestRules) {
            this.guestRules = guestRules;
            return this;
        }

        private Domain build(long version, Instant now) {
            return new Domain(id, name, displayName, owner, ownerSince, server, world, shape, parentId, depth,
                    state, freezeReasons, archivedAt, detachedFrom, appearance, teleport, settings, attachments,
                    envRules, guestRules, version, createdAt, now);
        }
    }
}
