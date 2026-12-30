/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainId;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import cn.chlchun.yiyundomain.api.flag.FlagKey;
import cn.chlchun.yiyundomain.api.flag.TriState;
import cn.chlchun.yiyundomain.api.result.Failure;
import cn.chlchun.yiyundomain.api.result.Result;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletionStage;
import org.jspecify.annotations.Nullable;

/// 修改领地。和命令、界面使用同一套服务：同样的校验、事件、历史记录和跨服转发。
///
/// 结果不保证在玩家线程上通知，不要在回调里直接访问世界，也不要阻塞等待。
public interface DomainEditor extends DomainRegions, DomainStructure {

    DomainEdit edit(DomainActor actor, DomainId domain);

    CompletionStage<Result<DomainView, List<Failure>>> resize(DomainActor actor, DomainId domain, Cuboid bounds, long expectedVersion);

    CompletionStage<Result<DomainView, List<Failure>>> restore(DomainActor actor, DomainId domain);

    /// @param owner  主人；数量、面积等限额按他计算
    /// @param shape 范围。完全落在某块领地里时自动成为它的子领地
    record CreateRequest(String name, UUID owner, UUID world, DomainShape shape, Options options) {

        public CreateRequest {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(owner, "owner");
            Objects.requireNonNull(world, "world");
            Objects.requireNonNull(shape, "shape");
            Objects.requireNonNull(options, "options");
        }

        public CreateRequest(String name, UUID owner, UUID world, Cuboid bounds, Options options) {
            this(name, owner, world, DomainShape.of(bounds), options);
        }

        public CreateRequest(String name, UUID owner, UUID world, DomainShape shape) {
            this(name, owner, world, shape, Options.DEFAULT);
        }

        public CreateRequest(String name, UUID owner, UUID world, Cuboid bounds) {
            this(name, owner, world, bounds, Options.DEFAULT);
        }
    }

    /// 创建时放宽的条件。
    ///
    /// 须由 `advanced/addons.yml` 中 `plugins.<插件名>.abilities: [TRUSTED_CREATION]` 授权的附属上下文提交，否则得到 [Failure.NoPermission]。
    ///
    /// @param plugin          使用这些选项的插件名；没有放宽任何条件时可以为空字符串
    /// @param chargePrice     是否收费
    /// @param ignoreSizeLimit 不检查尺寸和面积限额；仍然检查重叠、数量和世界高度
    record Options(String plugin, boolean chargePrice, boolean ignoreSizeLimit) {

        public static final Options DEFAULT = new Options("", true, false);

        public Options chargePrice(boolean charge) {
            return new Options(plugin, charge, ignoreSizeLimit);
        }

        public Options ignoreSizeLimit(boolean ignore) {
            return new Options(plugin, chargePrice, ignore);
        }

        public static Options of(String plugin) {
            return new Options(plugin, true, false);
        }

        public boolean isDefault() {
            return chargePrice && !ignoreSizeLimit;
        }
    }

    /// 传送点。
    record Spot(double x, double y, double z, float yaw, float pitch) {
        public Spot {
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z) || !Float.isFinite(yaw) || !Float.isFinite(pitch)) {
                throw new IllegalArgumentException("传送位置和朝向必须为有限数值");
            }
        }
    }

    record Decoration(@Nullable String displayName, @Nullable String icon, @Nullable String description,
                      @Nullable String enterMessage, @Nullable String leaveMessage) {}

    record Inheritance(boolean members, boolean rules) {}

    /// 规则作用在谁身上。
    sealed interface Subject {

        /// 不是成员的人。
        record Guest() implements Subject {
        }

        /// 与玩家无关的环境行为。
        record Environment() implements Subject {
        }

        record Member(UUID player) implements Subject {
        }
    }

    CompletionStage<Result<DomainView, List<Failure>>> create(DomainActor actor, CreateRequest request);

    CompletionStage<Result<DomainView, List<Failure>>> create(DomainActor actor, CreateRequest request, @Nullable BigDecimal expectedPrice);

    CompletionStage<Result<DomainView, List<Failure>>> resize(DomainActor actor, DomainId domain, Cuboid bounds);

    CompletionStage<Result<DomainView, List<Failure>>> rename(DomainActor actor, DomainId domain, String name);

    CompletionStage<Result<DomainView, List<Failure>>> decorate(DomainActor actor, DomainId domain, Decoration decoration);

    CompletionStage<Result<DomainView, List<Failure>>> setInheritance(DomainActor actor, DomainId domain, Inheritance inheritance);

    /// 删除领地和其中同一主人的子领地。结果是删除之前的样子。
    CompletionStage<Result<DomainView, List<Failure>>> delete(DomainActor actor, DomainId domain);

    /// 直接过户，不需要对方同意，所以只有跳过检查的发起者可以使用。
    CompletionStage<Result<DomainView, List<Failure>>> transfer(DomainActor actor, DomainId domain, UUID owner, boolean keepMembers);

    /// @param spot 为空时清除传送点
    CompletionStage<Result<DomainView, List<Failure>>> setTeleport(DomainActor actor, DomainId domain, @Nullable Spot spot);

    /// @param flag 传分类（例如 `container`）时，设置它包含的每一项权限
    CompletionStage<Result<DomainView, List<Failure>>> setRule(DomainActor actor, DomainId domain, Subject subject, FlagKey flag,
                                                               TriState value);

    CompletionStage<Result<DomainView, List<Failure>>> setRules(DomainActor actor, DomainId domain, Subject subject,
                                                                List<FlagKey> flags, TriState value);

    CompletionStage<Result<DomainView, List<Failure>>> replaceRules(DomainActor actor, DomainId domain, Subject subject,
                                                                    Map<FlagKey, TriState> rules);

    /// @param expiresAt 到期后自动移除；为空表示长期
    CompletionStage<Result<DomainView, List<Failure>>> addMember(DomainActor actor, DomainId domain, UUID player,
                                                                 @Nullable Instant expiresAt);

    CompletionStage<Result<DomainView, List<Failure>>> removeMember(DomainActor actor, DomainId domain, UUID player);

    /// 冻结使用管理员原因。解冻与本体的管理员解冻一致，会清除欠费并重新计算不活跃时间。
    CompletionStage<Result<DomainView, List<Failure>>> setFrozen(DomainActor actor, DomainId domain, boolean frozen);

    CompletionStage<Result<DomainView, List<Failure>>> archive(DomainActor actor, DomainId domain);
}
