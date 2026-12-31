package cn.chlchun.yiyundomain.paper.ui;

import cn.chlchun.yiyundomain.paper.config.ConfigException;
import cn.chlchun.yiyundomain.paper.config.ConfigFiles;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.spongepowered.configurate.ConfigurationNode;

record DialogContract(String page, boolean custom, Set<String> buttons, Map<String, String> fields, Set<String> variants, boolean list) {
    static DialogContract of(ConfigFiles files, String page) throws ConfigException {
        String file = "ui/dialog/" + page + ".yml";
        if (!files.isBundled(file)) { return new DialogContract(page, true, Set.of(), Map.of(), Set.of(), false); }
        var bundled = files.loadBundled(file);
        Set<String> buttons = new HashSet<>();
        bundled.node("buttons").childrenMap().forEach((key, node) -> {
            if (node.node("type").getString("BUTTON").equals("BUTTON")) { buttons.add(key.toString()); }
        });
        if (page.equals("edit")) {
            for (String face : List.of("north", "south", "east", "west", "up", "down")) { buttons.add("push_" + face); }
        }
        var fields = bundled.node("inputs").childrenMap().entrySet().stream().collect(Collectors.toUnmodifiableMap(
                pair -> pair.getKey().toString(), pair -> pair.getValue().node("type").getString("AUTO")));
        return new DialogContract(page, false, Set.copyOf(buttons), fields, bundled.node("variants").childrenMap().keySet().stream()
                .map(Object::toString).collect(Collectors.toUnmodifiableSet()), !bundled.node("list").virtual());
    }

    void validate(String file, ConfigurationNode root, DialogLayout layout, Set<String> pages, DialogTheme theme) throws ConfigException {
        if (!root.node("type").getString("BUILTIN").equals(custom ? "CUSTOM" : "BUILTIN")) {
            throw new ConfigException(file, "type", custom ? "自定义页面必须声明 type: CUSTOM" : "内置页面不能替换为自定义页面");
        }
        check(file, "", layout, pages, theme);
        for (var pair : layout.variants().entrySet()) {
            String prefix = "variants." + pair.getKey();
            if (!variants.contains(pair.getKey())) { throw new ConfigException(file, prefix, "未知页面形态"); }
            check(file, pair.getKey(), pair.getValue(), pages, theme);
        }
    }

    private void check(String file, String variant, DialogLayout layout, Set<String> pages, DialogTheme theme) throws ConfigException {
        String path = variant.isEmpty() ? "" : "variants." + variant + ".";
        if (Screen.requiresSummary(page) && layout.body().stream().noneMatch(part -> part instanceof DialogLayout.Body.Info info
                && info.condition().equals(UiCondition.ALWAYS) && info.lines().contains(new UiTemplates.Line("", "<info>")))) {
            throw new ConfigException(file, path + "body", "费用与确认页必须保留无条件显示的 INFO 和独立的 <info> 摘要行");
        }
        if (page.equals("confirm")) {
            var confirm = layout.buttons().get("confirm");
            if (confirm == null || confirm.type() != DialogLayout.Type.BUTTON || !confirm.condition().equals(UiCondition.ALWAYS)
                    || !confirm.actions().contains("action:self")) {
                throw new ConfigException(file, path + "buttons.confirm", "确认按钮必须无条件显示并执行 action:self");
            }
        }
        Set<String> visible = layout.buttons().entrySet().stream().filter(pair -> pair.getValue().type() == DialogLayout.Type.BUTTON)
                .map(Map.Entry::getKey).collect(Collectors.toSet());
        boolean extensions = false;
        for (var pair : layout.buttons().entrySet()) {
            var control = pair.getValue();
            String key = path + "buttons." + pair.getKey();
            if (control.type() == DialogLayout.Type.BUTTON && !buttons.contains(pair.getKey())) {
                throw new ConfigException(file, key, "未知业务按钮，自定义按钮请使用 type: CUSTOM");
            }
            if (control.type() == DialogLayout.Type.EXTENSIONS) {
                if (extensions) { throw new ConfigException(file, key, "只能有一个附属按钮区域"); }
                extensions = true;
            }
            icon(file, key, control.look(), theme);
            MenuActions.validate(file, key + ".actions", control.actions(), pages, visible, control.type() != DialogLayout.Type.CUSTOM);
        }
        for (var pair : layout.inputs().entrySet()) {
            String key = path + "inputs." + pair.getKey();
            String expected = fields.get(pair.getKey());
            String actual = pair.getValue().type().name();
            if (expected == null) { throw new ConfigException(file, key, "未知表单项"); }
            if (!actual.equals("AUTO") && !actual.equals(expected) && !(page.equals("teams") && pair.getKey().equals("minutes")
                    && Set.of("NUMBER", "SLIDER").contains(actual)) && !(Set.of("NUMBER", "SLIDER").contains(expected)
                    && Set.of("NUMBER", "SLIDER").contains(actual)) && !(expected.equals("MULTILINE") && actual.equals("TEXT"))) {
                throw new ConfigException(file, key + ".type", "控件与业务类型不符，需要 " + expected + " 或 AUTO");
            }
            if (pair.getValue().initial() != null && !idAllowsInitial(page, pair.getKey())) {
                throw new ConfigException(file, key + ".initial", "不能覆盖已有数据、金额、授权对象或业务选项的初始值");
            }
            if (!expected.equals("CHOICE") && !pair.getValue().options().isEmpty()) { throw new ConfigException(file, key, "只有 CHOICE 支持选项别名"); }
        }
        for (String id : fields.keySet()) {
            if (!layout.inputs().containsKey(id) && required(variant, id)) {
                throw new ConfigException(file, path + "inputs." + id, "缺少必要的业务输入项");
            }
        }
        for (var pair : layout.navigation().entrySet()) {
            String key = path + "navigation." + pair.getKey();
            if (!Set.of("back", "close", "previous", "next").contains(pair.getKey())) { throw new ConfigException(file, key, "未知导航按钮"); }
            icon(file, key, pair.getValue(), theme);
        }
        if (list != (layout.list() != null)) { throw new ConfigException(file, path + "list", list ? "缺少动态列表" : "本页没有列表数据源"); }
        if (layout.list() != null) {
            if (!layout.navigation().keySet().containsAll(List.of("next", "previous"))) {
                throw new ConfigException(file, path + "navigation", "动态列表必须保留 previous 和 next 翻页按钮");
            }
            MenuActions.validate(file, path + "list.entry.actions", layout.list().entry().actions(), pages, visible, true);
            icon(file, path + "list.entry", layout.list().entry().look(), theme);
            for (var pair : layout.list().templates().entrySet()) { icon(file, path + "list.templates." + pair.getKey(), pair.getValue(), theme); }
        }
    }

    private boolean required(String variant, String id) {
        if (id.equals("query") || Set.of("market", "domains", "nearby").contains(page)) { return false; }
        if (page.equals("teams") && id.equals("selection")) { return false; }
        if (variant.isEmpty()) { return true; }
        return switch (page) {
            case "grant" -> variant.equals("when");
            case "create" -> id.equals("radius") ? variant.equals("start") : variant.equals("review");
            case "teams" -> switch (id) {
                case "role" -> variant.equals("bindings");
                case "operation" -> variant.equals("members");
                case "name" -> Set.of("create", "rename").contains(variant);
                default -> Set.of("create", "members").contains(variant);
            };
            case "groups" -> variant.equals("edit") || id.equals("name") && variant.equals("create")
                    || id.equals("selection") && variant.equals("picker");
            default -> true;
        };
    }

    private static boolean idAllowsInitial(String page, String id) {
        return id.equals("query") || page.equals("grant") && id.equals("minutes") || page.equals("create") && id.equals("radius")
                || page.equals("nearby") && id.equals("range") || page.equals("join") && id.equals("message");
    }

    static void icon(String file, String path, DialogLayout.ButtonLook look, DialogTheme theme) throws ConfigException {
        String icon = look.icon();
        if (icon != null && icon.startsWith("@") && !icon.equals("@icon") && !theme.base().icons().containsKey(icon.substring(1))) {
            throw new ConfigException(file, path + ".icon", "未知主题图标：" + icon);
        }
        for (var pair : look.states().entrySet()) { icon(file, path + ".states." + pair.getKey(), pair.getValue(), theme); }
    }
}
