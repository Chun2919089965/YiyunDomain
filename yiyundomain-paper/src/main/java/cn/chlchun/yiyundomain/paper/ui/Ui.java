/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.core.model.Preferences;
import cn.chlchun.yiyundomain.core.snapshot.DomainSnapshot;
import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.paper.ui.page.Pages;
import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.event.player.AsyncChatEvent;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;

/// 打开页面、处理点击和导航。每名玩家同时只有一个窗口。
public final class Ui implements Listener {

    private static final int CLICK_COOLDOWN_MILLIS = 60;
    private static final Duration BUTTON_LIFETIME = Duration.ofMinutes(10);

    /// 一名玩家打开的窗口。只在玩家线程上访问。
    private final class Window implements InventoryHolder {
        private final Player player;
        private final LiveView view;
        private final Deque<Page> stack = new ArrayDeque<>();
        private final boolean chest;
        private String token = "";
        private @Nullable DialogArrangement dialog;
        private @Nullable DialogLayout layout;
        private @Nullable UiConfig snapshot;
        private @Nullable Page displayed;
        private @Nullable Screen screen;
        private @Nullable ChestArrangement arrangement;
        private @Nullable Inventory inventory;
        private @Nullable Component title;
        private @Nullable DomainSnapshot rendered;
        private @Nullable Component notice;
        private boolean failed;
        private boolean closing;
        private boolean awaitingInput;

        private Window(Player player, boolean chest, boolean preview) {
            this.player = player;
            this.chest = chest;
            this.view = preview ? new PreviewView(platform, player, this::navigate, !chest) : new LiveView(platform, player, this::navigate, !chest);
        }

        @Override
        public Inventory getInventory() {
            return Objects.requireNonNull(inventory);
        }

        private void prepare(Page.Prompt prompt) {
            var origin = stack.getFirst();
            var locale = platform.messages().locale(player);
            prompt.prepare(origin, config.texts(chest, origin.id(), locale), locale);
        }

        private void navigate(LiveView.Move move) {
            if (windows.get(player.getUniqueId()) != this) {
                return;
            }
            switch (move) {
                case LiveView.Move.Open(Page page) -> {
                    if (page instanceof Page.Prompt prompt) { prepare(prompt); }
                    stack.push(page);
                    show(this);
                }
                case LiveView.Move.Replace(Page page) -> {
                    if (page instanceof Page.Prompt prompt) { prepare(prompt); }
                    stack.pop();
                    stack.push(page);
                    show(this);
                }
                case LiveView.Move.Back(Page through) -> {
                    if (through != null) {
                        if (!stack.contains(through)) { return; }
                        while (stack.peek() != through) { stack.pop(); }
                    }
                    stack.pop();
                    if (stack.isEmpty()) {
                        dismiss(this);
                    } else {
                        if (chest) {
                            sound("back");
                        }
                        show(this);
                    }
                }
                case LiveView.Move.Refresh _ -> show(this);
                case LiveView.Move.Input input -> {
                    Page page = stack.getFirst();
                    token = "";
                    awaitingInput = true;
                    prompts.ask(player, paint(this), new Prompts.Prompt(input.label(), input.initial(), input.maxLength(), value -> {
                        if (windows.get(player.getUniqueId()) != this || stack.peek() != page) { return; }
                        if (value == null || snapshot != config) { show(this); return; }
                        try {
                            String answer = value.strip();
                            if (answer.length() > input.maxLength()) {
                                view.fail(text("ui.input.too_long", arg("field", input.label()), arg("max", input.maxLength())));
                            } else {
                                input.answer().accept(answer);
                            }
                        } catch (RuntimeException error) {
                            broken(this, page, error);
                        }
                    }, () -> windows.remove(player.getUniqueId(), this)), !chest);
                }
                case LiveView.Move.Close _ -> dismiss(this);
                case LiveView.Move.Leave(boolean keep) -> {
                    if (keep) { stack.pop(); }
                    dismiss(this);
                    Runnable reopen = () -> {
                        if (stack.peek() instanceof Page.Editing editing && !editing.resume(view)) { stack.pop(); }
                        if (!stack.isEmpty()) { open(player, stack); }
                    };
                    if (keep) { platform.sessions().of(player).editor().keep(reopen); }
                    else { platform.editor().focus(player, reopen); }
                }
                case LiveView.Move.Notice(Component message, String sound, boolean error) -> {
                    notice = message;
                    failed = error;
                    if (sound != null) {
                        sound(sound);
                    }
                    show(this);
                }
            }
        }

        /// 对话框的按钮由客户端自己播放点击音，再播一次就成了两声；箱子没有点击音，由我们播放。
        private void click() {
            if (chest) {
                sound("click");
            }
        }

        private void sound(String name) {
            Theme theme = config.theme(chest);
            Key sound = theme.sounds().get(name);
            if (sound != null) {
                player.playSound(Sound.sound(sound, Sound.Source.MASTER, theme.volume(), 1), Sound.Emitter.self());
            }
        }
    }

    private final YiyunDomainPlatform platform;
    private final Prompts prompts;
    private final Map<UUID, Window> windows = new ConcurrentHashMap<>();
    private volatile UiConfig config;

    public Ui(YiyunDomainPlatform platform, UiConfig config) {
        this.platform = platform;
        this.config = config;
        this.prompts = new Prompts(platform);
    }

    public boolean showing(Player player, Page page) {
        Window window = windows.get(player.getUniqueId());
        return window != null && !window.closing && window.stack.peek() == page;
    }

    public UiConfig config() {
        return config;
    }

    public void config(UiConfig changed) {
        config = changed;
        repaint();
    }

    /// 打开一个页面，取代玩家正在看的窗口。可以在任何线程上调用。
    public void open(Player player, Page page) {
        open(player, List.of(page));
    }

    /// @param pages 最前面的是要显示的，后面依次是它的上一级
    private void open(Player player, Collection<Page> pages) {
        platform.schedulers().entity(player, () -> {
            Window window = new Window(player, usesChest(player), false);
            window.stack.addAll(pages);
            start(window);
        });
    }

    /// 聊天栏里的按钮，点击后打开一个页面。十分钟后失效。
    public Component button(String key, Supplier<Page> page) {
        return text(key).clickEvent(ClickEvent.callback(audience -> {
            if (audience instanceof Player player) {
                open(player, page.get());
            }
        }, options -> options.uses(ClickCallback.UNLIMITED_USES).lifetime(BUTTON_LIFETIME)));
    }

    /// 用示例数据打开页面，所有操作都不会生效。
    ///
    /// @param chest 用哪套界面；为空时按玩家的设置
    public boolean previewCustom(Player player, String id, @Nullable Boolean chest) {
        boolean boxes = chest != null ? chest : usesChest(player);
        var locale = platform.messages().locale(player);
        if (Pages.find(id) != null || id.startsWith("_") || !(boxes ? config.chest(locale) : config.dialog(locale)).layouts().containsKey(id)) { return false; }
        platform.schedulers().entity(player, () -> {
            Window window = new Window(player, boxes, true);
            window.stack.push(new MenuPage(id));
            start(window);
        });
        return true;
    }

    public void preview(Player player, Pages.Entry page, @Nullable Boolean chest, String variant) {
        platform.schedulers().entity(player, () -> {
            Window window = new Window(player, chest != null ? chest : usesChest(player), true);
            window.stack.push(((PreviewView) window.view).page(page, variant));
            start(window);
        });
    }

    /// 玩家换了界面类型后，用新的界面显示同一页。
    public void reopen(Player player) {
        Window old = windows.get(player.getUniqueId());
        if (old == null) {
            return;
        }
        Window window = new Window(player, usesChest(player), false);
        window.stack.addAll(old.stack);
        if (old.chest != window.chest) {
            dismiss(old);
        }
        start(window);
    }

    private void start(Window window) {
        Player player = window.player;
        prompts.forget(player.getUniqueId());
        windows.put(player.getUniqueId(), window);
        platform.sessions().of(player).editor().returned();
        window.sound("open");
        show(window);
    }

    private boolean usesChest(Player player) {
        Preferences.Ui chosen = platform.sessions().of(player).preferences().ui();
        return (!platform.settings().main().ui().allowPlayerSwitch() || chosen == Preferences.Ui.AUTO ? platform.settings().main().ui().standard() : chosen) == Preferences.Ui.CHEST;
    }

    private Paint paint(Window window) {
        return paint(window, config, Objects.requireNonNull(window.stack.peek()).id());
    }

    private Paint paint(Window window, UiConfig snapshot, String page) {
        var locale = platform.messages().locale(window.player);
        return new Paint(snapshot.theme(window.chest), locale, platform.craftEngine().items(window.player),
                snapshot.texts(window.chest, page, locale), Map.of("player", Component.text(window.player.getName())),
                UiPlaceholders.forPlayer(platform, window.player));
    }

    private void show(Window window) {
        window.awaitingInput = false;
        Player player = window.player;
        Page page = Objects.requireNonNull(window.stack.peek());
        try {
            UiConfig snapshot = config;
            Paint paint = paint(window, snapshot, page.id());
            window.view.paint(paint, page);
            Screen screen = page.render(window.view);
            if (!window.chest && snapshot.dialog(paint.locale()).layout(screen.id()).variant(screen.variant()).initialize(screen, page.form())) {
                screen = page.render(window.view);
            }
            window.snapshot = snapshot;
            window.screen = screen;
            window.rendered = window.view.snapshot();
            if (window.chest) {
                showChest(window, page, screen, paint, snapshot);
            } else {
                DialogLayout layout = snapshot.dialog(paint.locale()).layout(screen.id()).variant(screen.variant());
                int pages = DialogArrangement.pages(layout, screen);
                page.pageSize(layout.list() == null ? 1 : layout.list().pageSize());
                page.index(Math.min(page.index(), pages - 1));
                paint = paint.page(screen, page.index(), pages);
                window.token = UUID.randomUUID().toString();
                window.layout = layout;
                window.dialog = DialogArrangement.arrange(layout, screen, page.index(), paint.variables(), window.view::has);
                player.showDialog(new DialogRenderer(paint, snapshot.dialogTheme(), layout, screen, page.form(), window.token)
                        .render(window.dialog, window.stack.size() == 1, window.notice, window.failed));
            }
            window.notice = null;
            if (window.displayed != page && !(window.view instanceof PreviewView) && windows.get(player.getUniqueId()) == window) {
                window.displayed = page;
                platform.extensions().events().pageOpened(player.getUniqueId(), page.eventId());
            }
        } catch (RuntimeException e) {
            broken(window, page, e);
        }
    }

    private void broken(Window window, Page page, RuntimeException e) {
        platform.plugin().getSLF4JLogger().error("页面 {} 出错", page.id(), e);
        platform.messages().send(window.player, "failure.internal");
        dismiss(window);
    }

    private void showChest(Window window, Page page, Screen screen, Paint paint, UiConfig snapshot) {
        ChestLayout layout = snapshot.chest(paint.locale()).layout(screen.id()).variant(screen.variant());
        ChestArrangement arrangement = ChestArrangement.arrange(layout, screen, page.index(), window.view::has);
        page.pageSize(layout.listSlots().size());
        page.index(arrangement.page());
        paint = paint.page(screen, arrangement.page(), arrangement.pages());
        ChestRenderer renderer = new ChestRenderer(paint, snapshot.chestTheme(), layout, screen, page.form(), window.notice, window.failed,
                window.stack.size() == 1, canGoHome(window));
        Component title = renderer.title(arrangement);
        Inventory inventory = window.inventory;
        int size = arrangement.slots().size();
        boolean reuse = inventory != null && inventory.getSize() == size && title.equals(window.title)
                && window.player.getOpenInventory().getTopInventory().getHolder(false) == window;
        if (!reuse) {
            inventory = Bukkit.createInventory(window, size, title);
        }
        ItemStack[] items = new ItemStack[size];
        arrangement.slots().forEach((slot, content) -> items[slot] = renderer.item(slot, content, arrangement));
        inventory.setContents(items);
        window.arrangement = arrangement;
        window.inventory = inventory;
        window.title = title;
        if (!reuse) {
            window.player.openInventory(inventory);
        }
        if (window.notice != null) {
            // 箱子里只有把鼠标移到页首才看得到结果，所以动作栏也显示一份。
            platform.messages().actionBar(window.player, paint.translate(window.notice).colorIfAbsent(
                    paint.theme().color(window.failed ? "bad" : "good")));
        }
    }

    /// 每秒检查一次：别人修改了领地时，更新箱子里的内容。对话框不刷新，避免打断正在输入的内容。
    public void tick(Player player) {
        Window window = windows.get(player.getUniqueId());
        if (window == null || !window.chest || window.closing || window.awaitingInput || prompts.isOpen(player.getUniqueId())) {
            return;
        }
        if (!isVisible(window)) {
            // 传送、受伤或别的插件关掉了菜单：不能因为别人改了领地又弹出来。
            windows.remove(player.getUniqueId(), window);
        } else if (window.view.snapshot() != window.rendered || window.stack.getFirst().refreshOnTick(window.view)) {
            show(window);
        }
    }

    private static boolean isVisible(Window window) {
        return window.player.getOpenInventory().getTopInventory().getHolder(false) == window;
    }

    /// CraftEngine 重新加载后，物品的外观可能变了，重画所有打开的箱子菜单。
    public void repaint() {
        windows.values().forEach(window -> platform.schedulers().entity(window.player, () -> {
            if (window.chest && windows.get(window.player.getUniqueId()) == window && isVisible(window)) {
                show(window);
            }
        }));
    }

    private void dismiss(Window window) {
        windows.remove(window.player.getUniqueId(), window);
        prompts.forget(window.player.getUniqueId());
        if (window.chest) {
            window.player.closeInventory();
        } else {
            window.player.closeDialog();
        }
    }

    /// 关服时关掉所有箱子菜单，避免玩家拿走里面的物品。
    public void closeAll() {
        windows.values().forEach(window -> {
            if (window.chest) {
                window.player.closeInventory();
            }
        });
        windows.clear();
    }

    // ———————————————————————— 点击 ————————————————————————

    private void press(Window window, Element element, Click click) {
        Page page = Objects.requireNonNull(window.stack.peek());
        try {
            switch (element) {
                case Element.Button button -> {
                    if (button.blocked() != null) {
                        window.view.fail(button.blocked());
                    } else if (button.action() != null) {
                        Look look = window.chest ? ChestRenderer.look(config.chest(platform.messages().locale(window.player)).layout(page.id())
                                .variant(Objects.requireNonNull(window.screen).variant()),
                                config.chestTheme(), button, button.state()) : null;
                        if (look != null && look.sound() != null) {
                            window.player.playSound(Sound.sound(look.sound(), Sound.Source.MASTER, config.theme(true).volume(), 1),
                                    Sound.Emitter.self());
                        } else {
                            window.click();
                        }
                        button.action().run(window.view, click);
                    }
                }
                case Element.Field field when field.input() instanceof Input.Text input && input.search() && click.isRight() -> {
                    if (!page.form().text(field.id()).isEmpty()) {
                        window.click();
                        page.clearSearch(window.view);
                    }
                }
                case Element.Field field when click == Click.SHIFT_LEFT && field.input() instanceof Input.Number number && !number.durations().isEmpty() ->
                        prompts.ask(window.player, paint(window), new Prompts.Prompt(field.label(), page.form().text(field.id()), 24,
                                answer -> answered(window, page, field, answer), () -> windows.remove(window.player.getUniqueId(), window)));
                case Element.Field field when field.input() instanceof Input.Text(int maxLength, _, _) ->
                        prompts.ask(window.player, paint(window), new Prompts.Prompt(field.label(),
                                page.form().text(field.id()), maxLength, answer -> answered(window, page, field, answer),
                                () -> windows.remove(window.player.getUniqueId(), window)));
                case Element.Field field when field.input() instanceof Input.Choice choice && choice.options().size() <= 1 -> { }
                case Element.Field field when click == Click.SHIFT_LEFT && field.input() instanceof Input.Choice choice
                        && choice.options().size() > config.chestTheme().lore().maxVisible() -> {
                    window.click();
                    String selected = page.form().text(field.id());
                    Page picker = new OptionPicker(field.label(), field.icon(), choice, selected, (currentView, value) -> {
                        window.stack.pop();
                        Element current = page.render(currentView).find(field.id());
                        if (current instanceof Element.Field fresh && fresh.input() instanceof Input.Choice latest && latest.index(value) >= 0) {
                            page.form().set(field.id(), value);
                            page.changed(currentView, field.id());
                        } else {
                            currentView.refresh();
                        }
                    });
                    picker.index(choice.index(selected) / Math.max(1, config.chest(platform.messages().locale(window.player)).layout(picker.id()).listSlots().size()));
                    window.view.open(picker);
                }
                case Element.Field field -> {
                    window.click();
                    page.form().adjust(field, click);
                    page.changed(window.view, field.id());
                }
            }
        } catch (RuntimeException e) {
            broken(window, page, e);
        }
    }

    private void answered(Window window, Page page, Element.Field field, @Nullable String answer) {
        if (windows.get(window.player.getUniqueId()) != window || window.stack.peek() != page) {
            return;
        }
        Component error = answer == null ? null : page.form().accept(field, answer);
        if (error != null) {
            window.view.fail(error);
        } else if (answer == null) {
            show(window);
        } else {
            page.changed(window.view, field.id());
        }
    }

    private void turn(Window window, int delta) {
        Page page = Objects.requireNonNull(window.stack.peek());
        page.index(page.index() + delta);
        if (window.chest) {
            window.sound("page");
        }
        show(window);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    void onClick(InventoryClickEvent event) {
        if (prompts.anvilClick(event)) {
            return;
        }
        if (!(event.getView().getTopInventory().getHolder(false) instanceof Window window)) {
            return;
        }
        event.setCancelled(true);
        Click click = switch (event.getClick()) {
            case LEFT -> Click.LEFT;
            case RIGHT -> Click.RIGHT;
            case SHIFT_LEFT -> Click.SHIFT_LEFT;
            case SHIFT_RIGHT -> Click.SHIFT_RIGHT;
            default -> null;
        };
        ChestArrangement arrangement = window.arrangement;
        ChestArrangement.Slot slot = arrangement == null || event.getClickedInventory() != event.getView().getTopInventory() ? null
                : arrangement.slots().get(event.getSlot());
        if (click == null || slot == null || windows.get(window.player.getUniqueId()) != window
                || !platform.sessions().of(window.player).tryUse("ui-click", CLICK_COOLDOWN_MILLIS)) {
            return;
        }
        if (window.snapshot != config) { show(window); return; }
        var control = arrangement.controls().get(event.getSlot());
        if (control == null || slot instanceof ChestArrangement.Slot.NoEntries) { return; }
        if (slot instanceof ChestArrangement.Slot.Of(Element.Button button) && button.blocked() != null) {
            window.view.fail(button.blocked());
            return;
        }
        if (!control.actions().isEmpty()) {
            for (String action : control.actions(click)) {
                configured(window, slot instanceof ChestArrangement.Slot.Of shown ? shown.element() : null, click, action);
            }
            return;
        }
        switch (slot) {
            case ChestArrangement.Slot.Of(Element element) -> press(window, element, click);
            case ChestArrangement.Slot.Back _ -> back(window, false);
            case ChestArrangement.Slot.Turn(int delta) -> turn(window, delta);
            case ChestArrangement.Slot.Info _, ChestArrangement.Slot.NoEntries _, ChestArrangement.Slot.Inner _, ChestArrangement.Slot.Decoration _ -> { }
        }
    }

    private void configured(Window window, @Nullable Element self, Click click, String action) {
        var screen = Objects.requireNonNull(window.screen);
        String[] parts = action.split(":", 2);
        String value = parts.length == 2 ? parts[1] : "";
        switch (parts[0]) {
            case "back" -> back(window, false);
            case "home" -> {
                if (!canGoHome(window)) { back(window, false); return; }
                window.stack.clear();
                window.stack.push(Pages.of("main"));
                window.sound("back");
                show(window);
            }
            case "first" -> turn(window, -window.arrangement.page());
            case "last" -> turn(window, window.arrangement.pages() - 1 - window.arrangement.page());
            case "close" -> window.view.close();
            case "refresh" -> show(window);
            case "previous" -> turn(window, -1);
            case "next" -> turn(window, 1);
            case "action" -> {
                Element element = value.equals("self") ? self : screen.find(value);
                if (element == null) { return; }
                if (!value.equals("self") && !(window.chest ? window.arrangement.slots().values().contains(new ChestArrangement.Slot.Of(element))
                        : window.dialog.contains(element))) { return; }
                press(window, element, click);
            }
            case "sound" -> window.player.playSound(Sound.sound(net.kyori.adventure.key.Key.key(value), Sound.Source.MASTER,
                    config.theme(window.chest).volume(), 1), Sound.Emitter.self());
            case "message" -> {
                var page = window.stack.getFirst();
                var context = paint(window).page(screen, page.index(), window.chest ? window.arrangement.pages() : window.dialog.pages());
                if (self != null) { context = context.element(self, self.state(), page.form()); }
                window.player.sendMessage(context.template(value, screen, self == null ? Component.empty() : self.label()));
            }
            case "player" -> {
                if (!(window.view instanceof PreviewView)) { platform.schedulers().entity(window.player, () -> window.player.performCommand(value)); }
            }
            case "open" -> {
                if (window.stack.size() >= 32) { return; }
                var builtin = Pages.find(value);
                if (Pages.menuTarget(value)) { window.view.open(Pages.of(value)); }
                else if (builtin == null) {
                    var locale = platform.messages().locale(window.player);
                    if ((window.chest ? config.chest(locale) : config.dialog(locale)).layouts().containsKey(value)) {
                        window.view.open(new MenuPage(value));
                    }
                }
            }
        }
    }

    private static final class MenuPage extends Page {
        private final String id;
        MenuPage(String id) { this.id = id; }
        @Override public String id() { return id; }
        @Override public Screen render(View view) { return Screen.of(this, Component.text(id), Icon.named("help")).build(); }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder(false) instanceof Window) {
            event.setCancelled(true);
        }
    }

    private static boolean canGoHome(Window window) {
        return window.stack.size() > 1 && !(window.view instanceof PreviewView)
                && window.stack.stream().noneMatch(page -> page instanceof Page.Editing || page instanceof Page.Prompt);
    }

    private void back(Window window, boolean closing) {
        Page page = Objects.requireNonNull(window.stack.peek());
        try {
            if (!(window.view instanceof PreviewView) && page instanceof Page.Editing editing
                    && editing.interceptBack(window.view, closing)) { return; }
            if (closing) { windows.remove(window.player.getUniqueId(), window); }
            else { window.view.back(); }
        } catch (RuntimeException error) {
            broken(window, page, error);
        }
    }

    @EventHandler
    void onClose(InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player player)) {
            return;
        }
        prompts.anvilClosed(player, event.getView());
        // 打开新的一页也会触发关闭；只有玩家自己按 Esc 才算离开。
        if (event.getView().getTopInventory().getHolder(false) instanceof Window window
                && event.getReason() == InventoryCloseEvent.Reason.PLAYER) {
            if (!(window.stack.peek() instanceof Page.Editing) || window.view instanceof PreviewView) {
                window.sound("close");
                windows.remove(player.getUniqueId(), window);
                return;
            }
            window.closing = true;
            platform.schedulers().entity(player, () -> {
                if (windows.get(player.getUniqueId()) != window) { return; }
                window.closing = false;
                if (isVisible(window)) { return; }
                switch (player.getOpenInventory().getType()) {
                    case CRAFTING, CREATIVE -> back(window, true);
                    default -> windows.remove(player.getUniqueId(), window);
                }
            });
        }
    }

    @EventHandler
    void onPrepareAnvil(PrepareAnvilEvent event) {
        prompts.prepare(event);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    void onChat(AsyncChatEvent event) {
        if (prompts.chat(event.getPlayer(), PlainTextComponentSerializer.plainText().serialize(event.message()))) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    void onDialog(PlayerCustomClickEvent event) {
        DialogResponseView response = event.getDialogResponseView();
        if (!event.getIdentifier().equals(DialogRenderer.CALLBACK) || response == null
                || !(event.getCommonConnection() instanceof PlayerGameConnection connection)) {
            return;
        }
        Player player = connection.getPlayer();
        platform.schedulers().entity(player, () -> dialogClick(player, response));
    }

    private void dialogClick(Player player, DialogResponseView response) {
        String token = response.getText(DialogRenderer.TOKEN);
        if (token != null && token.startsWith("prompt:")) {
            prompts.dialogAnswer(player, token, response);
            return;
        }
        Window window = windows.get(player.getUniqueId());
        if (window == null || window.chest || window.screen == null) {
            // 重载或重启之前打开的对话框，已经没有对应的页面。
            player.closeDialog();
            return;
        }
        // 编号不对说明是连点的第二下，新的一页已经发出去了。
        var dialog = window.dialog;
        var layout = window.layout;
        if (window.awaitingInput || dialog == null || layout == null || !window.token.equals(token)) { return; }
        if (window.snapshot != config) { show(window); return; }
        String key = Objects.requireNonNullElse(response.getText(DialogRenderer.BUTTON), "");
        boolean exit = key.equals(DialogRenderer.BACK);
        var shown = dialog.resolve(key);
        if (!exit && shown == null) { return; }
        Page page = window.stack.getFirst();
        if (exit && !(page instanceof Page.Editing)) { back(window, false); return; }
        if (!platform.sessions().of(player).tryUse("ui-click", CLICK_COOLDOWN_MILLIS)) { return; }
        if (shown != null && shown.button() != null && shown.button().blocked() != null) {
            window.view.fail(shown.button().blocked());
            return;
        }
        Component error = null;
        for (var field : dialog.fields()) {
            if (!DialogArrangement.editable(layout.inputs().get(field.id()), field)) { continue; }
            String value = DialogRenderer.read(response, field);
            if (value == null) { if (!exit) { show(window); return; } continue; }
            Component problem = page.form().accept(field, value);
            if (error == null) { error = problem; }
        }
        boolean cancel = shown != null && shown.button() != null && shown.id().equals("cancel") && shown.actions().contains("action:self");
        if (error != null && !cancel) { window.view.fail(error); return; }
        if (exit) { back(window, false); return; }
        if (page.id().equals("confirm") && shown.actions().stream().anyMatch(action -> action.equals("action:confirm")
                || action.equals("action:self") && shown.id().equals("confirm"))) { window.token = UUID.randomUUID().toString(); }
        for (String action : shown.actions()) { configured(window, shown.button(), Click.LEFT, action); }
    }

    @EventHandler
    void onQuit(PlayerQuitEvent event) {
        platform.messages().forget(event.getPlayer().getUniqueId());
        windows.remove(event.getPlayer().getUniqueId());
        prompts.forget(event.getPlayer().getUniqueId());
    }
}
