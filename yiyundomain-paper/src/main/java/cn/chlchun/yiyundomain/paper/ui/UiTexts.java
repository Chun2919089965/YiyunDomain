package cn.chlchun.yiyundomain.paper.ui;

import java.util.Locale;
import java.util.Map;
import java.text.MessageFormat;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TranslatableComponent;
import net.kyori.adventure.text.minimessage.translation.MiniMessageTranslator;
import net.kyori.adventure.text.renderer.TranslatableComponentRenderer;
import net.kyori.adventure.translation.GlobalTranslator;
import net.kyori.adventure.translation.Translator;
import org.jspecify.annotations.Nullable;

final class UiTexts implements Translator {
    private static final String PREFIX = "yiyundomain.";
    private final Map<String, String> page;
    private final TranslatableComponentRenderer<Locale> renderer = TranslatableComponentRenderer.usingTranslationSource(this);

    UiTexts(Map<String, String> page) {
        this.page = page;
    }

    @Override public Key name() { return Key.key("yiyundomain", "interface"); }

    private final MiniMessageTranslator local = new MiniMessageTranslator() {
        @Override public Key name() { return UiTexts.this.name(); }

        @Override protected @Nullable String getMiniMessageString(String key, Locale locale) {
            String name = key.startsWith(PREFIX) ? key.substring(PREFIX.length()) : key;
            String value = page.get(name);
            return value == null && (name.startsWith("failure.") || name.startsWith("name.")) ? page.get("failure.internal") : value;
        }
    };

    @Override public @Nullable MessageFormat translate(String key, Locale locale) {
        return key.startsWith(PREFIX) ? null : GlobalTranslator.translator().translate(key, locale);
    }

    @Override public @Nullable Component translate(TranslatableComponent input, Locale locale) {
        Component result = local.translate(input, locale);
        return result != null || input.key().startsWith(PREFIX) ? result : GlobalTranslator.translator().translate(input, locale);
    }

    boolean contains(String key) { return page.containsKey(key); }

    TranslatableComponentRenderer<Locale> renderer() { return renderer; }
}
