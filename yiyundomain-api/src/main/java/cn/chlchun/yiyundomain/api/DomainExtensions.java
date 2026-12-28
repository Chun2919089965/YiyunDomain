/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api;

import cn.chlchun.yiyundomain.api.domain.Cuboid;
import cn.chlchun.yiyundomain.api.domain.DomainShape;
import cn.chlchun.yiyundomain.api.domain.DomainView;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

/// 约束和命令。
public interface DomainExtensions {

    /// 增加一条创建和扩缩时必须满足的条件，例如"核心必须留在领地内"。
    Registration addConstraint(Constraint constraint);
    Registration addShapeConstraint(ShapeConstraint constraint);

    @FunctionalInterface
    interface ShapeConstraint {
        Optional<String> check(@Nullable DomainView before, DomainShape proposed);
    }

    /// 增加一个子命令，玩家用 `/yd addon <名称>` 执行。名称已被占用，或者和本体的子命令同名时抛出 [IllegalArgumentException]。
    Registration addCommand(SubCommand command);

    /// 在写线程和玩家线程上调用，必须快速，不能访问世界。
    @FunctionalInterface
    interface Constraint {

        /// @param before   修改前的领地；创建时为 `null`
        /// @param proposed 提议的新范围
        /// @return 不满足时返回说明原因的翻译键
        Optional<String> check(@Nullable DomainView before, Cuboid proposed);
    }

    /// @param name       子命令名，小写字母、数字、下划线和短横线
    /// @param permission 需要的权限；为空表示不需要
    /// @param help       帮助里的说明，翻译键
    record SubCommand(String name, @Nullable String permission, String help, Executor executor, Completer completer) {
        public SubCommand {
            if (!name.matches("[a-z0-9_-]+")) {
                throw new IllegalArgumentException("不合法的子命令名: " + name);
            }
        }
    }

    @FunctionalInterface
    interface Executor {

        /// @param player 执行命令的玩家；控制台为 `null`
        /// @param reply  向执行者发送消息，参数是翻译键
        void run(@Nullable UUID player, List<String> arguments, Consumer<String> reply);
    }

    @FunctionalInterface
    interface Completer {

        /// @param arguments 已经输入的参数，最后一个是正在输入的
        List<String> complete(@Nullable UUID player, List<String> arguments);
    }
}
