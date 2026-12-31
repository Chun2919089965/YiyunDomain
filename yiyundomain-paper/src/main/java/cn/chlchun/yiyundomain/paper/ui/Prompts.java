/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.ui;

import static cn.chlchun.yiyundomain.paper.text.Messages.arg;
import static cn.chlchun.yiyundomain.paper.text.Messages.text;

import cn.chlchun.yiyundomain.paper.YiyunDomainPlatform;
import cn.chlchun.yiyundomain.paper.config.AdvancedConfig;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.kyori.adventure.nbt.api.BinaryTagHolder;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.PrepareAnvilEvent;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MenuType;
import org.bukkit.inventory.view.AnvilView;
import org.jspecify.annotations.Nullable;

/// 箱子菜单里输入文字：原生输入框、铁砧或聊天栏（见 `config.yml` 的 `ui.text-input`）。
///
/// 每名玩家同时只有一个输入。回调在玩家线程上执行；取消时传入 `null`。
final class Prompts {

    private static final String CANCEL = "cancel";
    /// 聊天栏里多久没有输入就作废，之后的聊天照常发出去。
    private static final int CHAT_TICKS = 60 * 20;
    static final String VALUE = "value";

    /// @param expired 一直没有输入，已经作废
    record Prompt(Component label, String initial, int maxLength, Consumer<@Nullable String> answer, Runnable expired) {
    }

    private final YiyunDomainPlatform platform;
    private record Pending(Prompt prompt, AdvancedConfig.TextInput style, String token) {}

    private final Map<UUID, Pending> open = new ConcurrentHashMap<>();

    Prompts(YiyunDomainPlatform platform) {
        this.platform = platform;
    }

    boolean isOpen(UUID player) {
        return open.containsKey(player);
    }

    void forget(UUID player) {
        open.remove(player);
    }

    void ask(Player player, Paint paint, Prompt prompt) {
        ask(player, paint, prompt, false);
    }

    void ask(Player player, Paint paint, Prompt prompt, boolean nativeDialog) {
        AdvancedConfig.TextInput style = nativeDialog ? AdvancedConfig.TextInput.DIALOG : platform.settings().main().ui().textInput();
        player.closeInventory();
        Pending pending = new Pending(prompt, style, "prompt:" + UUID.randomUUID());
        open.put(player.getUniqueId(), pending);
        switch (style) {
            case DIALOG -> dialog(player, paint, prompt, pending.token());
            case ANVIL -> anvil(player, paint, prompt);
            case CHAT -> {
                platform.messages().send(player, "ui.prompt.chat", arg("field", paint.translate(prompt.label())), arg("cancel", CANCEL));
                platform.schedulers().entityLater(player, CHAT_TICKS, () -> {
                    if (open.remove(player.getUniqueId(), pending)) {
                        prompt.expired().run();
                        platform.messages().send(player, "ui.prompt.expired");
                    }
                });
            }
        }
    }

    private void dialog(Player player, Paint paint, Prompt prompt, String token) {
        DialogBase base = DialogBase.builder(paint.line(prompt.label(), "title")).canCloseWithEscape(true).pause(false)
                .afterAction(DialogBase.DialogAfterAction.CLOSE).inputs(List.of(DialogInput.text(VALUE, paint.line(prompt.label(), "label"))
                        .labelVisible(false).width(260).initial(prompt.initial()).maxLength(prompt.maxLength()).build())).build();
        ActionButton confirm = ActionButton.create(paint.line(text("ui.confirm"), "primary"), null, 100, answer(token, "ok"));
        ActionButton cancel = ActionButton.create(paint.line(text("ui.cancel"), "label"), null, 100, answer(token, CANCEL));
        player.showDialog(Dialog.create(factory -> factory.empty().base(base).type(DialogType.confirmation(confirm, cancel))));
    }

    private static DialogAction answer(String token, String button) {
        return DialogAction.customClick(DialogRenderer.CALLBACK, BinaryTagHolder.binaryTagHolder(
                "{" + DialogRenderer.TOKEN + ":\"" + token + "\"," + DialogRenderer.BUTTON + ":\"" + button + "\"}"));
    }

    void dialogAnswer(Player player, String token, DialogResponseView response) {
        Pending pending = open.get(player.getUniqueId());
        if (pending != null && pending.style() == AdvancedConfig.TextInput.DIALOG && pending.token().equals(token)) {
            finish(player, pending, "ok".equals(response.getText(DialogRenderer.BUTTON)) ? response.getText(VALUE) : null);
        }
    }

    private void anvil(Player player, Paint paint, Prompt prompt) {
        AnvilView view = MenuType.ANVIL.builder().title(paint.translate(prompt.label())).checkReachable(false).build(player);
        view.getTopInventory().setItem(0, named(prompt.initial()));
        player.openInventory(view);
    }

    private static ItemStack named(String text) {
        ItemStack paper = ItemStack.of(Material.PAPER);
        paper.setData(DataComponentTypes.CUSTOM_NAME, Component.text(text.isEmpty() ? " " : text));
        return paper;
    }

    /// 铁砧的结果格：始终可以点，不需要经验。
    void prepare(PrepareAnvilEvent event) {
        Pending pending = open.get(event.getView().getPlayer().getUniqueId());
        if (pending != null && pending.style() == AdvancedConfig.TextInput.ANVIL) {
            event.getView().setRepairCost(0);
            event.setResult(named(Objects.requireNonNullElse(event.getView().getRenameText(), "")));
        }
    }

    /// @return 是否是输入用的铁砧
    boolean anvilClick(InventoryClickEvent event) {
        if (!(event.getView() instanceof AnvilView view) || !(event.getWhoClicked() instanceof Player player)) {
            return false;
        }
        Pending pending = open.get(player.getUniqueId());
        if (pending == null || pending.style() != AdvancedConfig.TextInput.ANVIL) { return false; }
        event.setCancelled(true);
        if (event.getRawSlot() == 2) {
            String text = view.getRenameText();
            view.getTopInventory().clear();
            finish(player, pending, text == null ? "" : text.strip());
        }
        return true;
    }

    void anvilClosed(Player player, InventoryView view) {
        Pending pending = open.get(player.getUniqueId());
        if (view instanceof AnvilView anvil && pending != null && pending.style() == AdvancedConfig.TextInput.ANVIL) {
            anvil.getTopInventory().clear();
            // 关闭事件里不能马上打开别的界面。
            platform.schedulers().entityLater(player, 1, () -> finish(player, pending, null));
        }
    }

    /// @return 这条聊天消息是不是输入内容
    boolean chat(Player player, String message) {
        Pending pending = open.get(player.getUniqueId());
        if (pending == null || pending.style() != AdvancedConfig.TextInput.CHAT) {
            return false;
        }
        platform.schedulers().entity(player, () -> finish(player, pending, message.equalsIgnoreCase(CANCEL) ? null : message));
        return true;
    }

    private void finish(Player player, Pending pending, @Nullable String value) {
        if (open.remove(player.getUniqueId(), pending)) {
            pending.prompt().answer().accept(value);
        }
    }
}
