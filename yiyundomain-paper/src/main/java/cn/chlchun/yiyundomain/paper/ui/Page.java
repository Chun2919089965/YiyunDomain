/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui;

import java.util.Locale;
import java.util.function.UnaryOperator;
import net.kyori.adventure.text.Component;

/// 一个页面。对象里只保存浏览状态（翻到第几页、筛选、填写中的内容），数据每次从 [View] 读取。
///
/// 在玩家所在的线程上使用。
public abstract class Page {

    public abstract static class Prompt extends Page {
        private UnaryOperator<Component> source = UnaryOperator.identity();

        final void prepare(Page origin, UiTexts texts, Locale locale) {
            source = origin instanceof Prompt prompt ? prompt.source : component -> texts.renderer().render(component, locale);
        }

        protected final Component supplied(Component value) {
            return source.apply(value);
        }
    }

    public interface Editing {
        boolean interceptBack(View view, boolean closing);

        default boolean resume(View view) { return true; }
    }

    private final Form form = new Form();
    private int index;
    private int pageSize = 1;

    /// 页面名，也是布局文件名和翻译键的一部分。
    public abstract String id();

    public String eventId() { return id(); }

    public abstract Screen render(View view);

    protected boolean refreshOnTick(View view) { return false; }

    public final Form form() {
        return form;
    }

    /// 列表翻到第几页，从 0 开始。
    final int index() {
        return index;
    }

    final void index(int index) {
        this.index = Math.max(0, index);
    }

    final void pageSize(int size) {
        pageSize = Math.max(1, size);
    }

    protected final <T> java.util.List<T> visibleRows(java.util.List<T> rows) {
        int start = Math.min(index * pageSize, rows.size());
        return rows.subList(start, Math.min(start + pageSize, rows.size()));
    }

    protected final String searchList(View view, Screen.Builder screen) {
        Icon icon = Icon.named("search");
        screen.search(view, icon, 64);
        if (view.dialog()) { screen.button("search", icon).on((next, _) -> changed(next, "query")); }
        String query = form.text("query").strip().toLowerCase(Locale.ROOT);
        if (!query.isEmpty()) { screen.list(cn.chlchun.yiyundomain.paper.text.Messages.text("ui.search.empty")); }
        return query;
    }

    /// 筛选条件变化后回到第一页。
    protected final void firstPage() {
        index = 0;
    }

    final void clearSearch(View view) {
        form.set("query", "");
        firstPage();
        view.refresh();
    }

    /// 玩家改动了表单项。默认只重新显示。
    protected void changed(View view, String field) {
        if (field.equals("query")) { firstPage(); }
        view.refresh();
    }
}
