/*
 * YiyunDomain API
 * Copyright (c) 2026 CHL_chun
 * SPDX-License-Identifier: MIT
 */
package cn.chlchun.yiyundomain.api;

import cn.chlchun.yiyundomain.api.domain.DomainId;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;

/// 打开页面、增加页面和按钮。箱子和对话框两套界面同时生效。
///
/// 文字一律用翻译键，附属把自己的翻译注册到 Adventure 的 `GlobalTranslator`；没有翻译时直接显示键本身，
/// 所以也可以传入普通文字。
public interface DomainUi {

    /// 给在线玩家打开页面，按玩家的偏好选择界面。
    ///
    /// @param page   本体的页面名（例如 `domain`），或附属注册的 `命名空间:页面名`
    /// @param domain 页面需要的领地
    /// @return 页面不存在、玩家不在线，或者缺少领地时为 `false`
    boolean open(UUID player, String page, @Nullable DomainId domain);

    /// 注册一个新页面。
    ///
    /// @param id `命名空间:页面名`
    Registration registerPage(String id, PageContent content);

    /// 往本体的页面里加一个按钮。
    ///
    /// @param page    本体的页面名，例如 `main`、`domain`
    /// @param visible 决定对谁显示
    Registration addButton(String page, Button button, Predicate<Context> visible);

    /// 页面的内容。每次显示都会调用，在玩家线程上执行。
    @FunctionalInterface
    interface PageContent {
        Page render(Context context);
    }

    record Page(String title, String icon, List<String> info, List<Button> buttons) {
        public Page {
            info = List.copyOf(info);
            buttons = List.copyOf(buttons);
        }
    }

    /// @param id     页面内唯一，布局文件里用 `<命名空间>_<ID>` 指定位置；只能是小写字母、数字和下划线
    /// @param icon   原版物品，例如 `minecraft:beacon`
    /// @param action 在玩家线程上执行
    record Button(String namespace, String id, String icon, String label, List<String> lines, Consumer<Context> action) {
        public Button {
            if (!namespace.matches("[a-z0-9_]+") || !id.matches("[a-z0-9_]+")) {
                throw new IllegalArgumentException("命名空间和 ID 只能是小写字母、数字和下划线: " + namespace + ":" + id);
            }
            lines = List.copyOf(lines);
        }
    }

    /// 正在看页面的玩家，以及导航操作。
    interface Context {
        UUID player();

        @Nullable DomainId domain();

        void open(String page, @Nullable DomainId domain);

        void back();

        void refresh();

        void close();

        /// 在页面上显示一条结果。
        void message(String text, boolean error);
    }
}
