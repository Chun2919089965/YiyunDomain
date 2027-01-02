/*
 * YiyunDomain
 * Copyright (C) 2026 CHL_chun
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package cn.chlchun.yiyundomain.paper.text;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.chlchun.yiyundomain.core.flag.BuiltinFlags;
import cn.chlchun.yiyundomain.paper.border.Paint;
import java.io.IOException;
import cn.chlchun.yiyundomain.paper.config.ConfigFiles;
import cn.chlchun.yiyundomain.paper.config.ConfigException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class LanguageTest {

    private static final Pattern ARGUMENT = Pattern.compile("(?<!\\\\)<([a-z_]+)>");
    private static final Set<String> STYLES = Set.of("gray", "gold", "white", "red", "green", "yellow", "aqua");

    private static Properties load(String locale) throws IOException {
        Properties properties = new Properties();
        var files = new ConfigFiles(Path.of("."), LanguageTest.class.getClassLoader());
        try {
            for (String module : files.bundled("lang/index.txt")) {
                String file = "lang/" + locale + "/" + module + ".yml";
                properties.putAll(TextCatalog.read(file, files.loadBundled(file).node("messages")));
            }
            String prefix = locale.equals("zh_CN") ? "ui/" : "ui/locales/" + locale + "/";
            for (String kind : List.of("chest", "dialog")) {
                for (String page : files.bundled("ui/" + kind + "/index.txt")) {
                    String file = prefix + kind + "/" + page + ".yml";
                    if (files.isBundled(file)) { properties.putAll(TextCatalog.page(file, page, files.loadBundled(file))); }
                }
            }
        } catch (ConfigException invalid) {
            throw new IOException(invalid);
        }
        return properties;
    }

    private static Set<String> arguments(String text) {
        Set<String> names = new TreeSet<>();
        Matcher matcher = ARGUMENT.matcher(text);
        while (matcher.find()) {
            if (!STYLES.contains(matcher.group(1))) {
                names.add(matcher.group(1));
            }
        }
        return names;
    }

    @Test
    void eachMenuHasItsOwnCompleteEnglishTranslation() throws Exception {
        var files = new ConfigFiles(Path.of("."), LanguageTest.class.getClassLoader());
        for (String kind : List.of("chest", "dialog")) {
            for (String page : files.bundled("ui/" + kind + "/index.txt")) {
                String name = kind + "/" + page + ".yml";
                String base = "ui/" + name;
                String english = "ui/locales/en_US/" + name;
                var original = TextCatalog.page(base, page, files.loadBundled(base));
                var translated = TextCatalog.page(english, page, files.loadBundled(english));
                assertEquals(new TreeSet<>(original.keySet()), new TreeSet<>(translated.keySet()), name);
                original.forEach((key, text) -> assertEquals(arguments(text), arguments(translated.get(key)), name + " : " + key));
            }
        }
    }

    @Test
    void everyGreetingColourHasANameTemplateInBothNotificationPacks() throws Exception {
        var files = new ConfigFiles(Path.of("."), LanguageTest.class.getClassLoader());
        Set<String> colours = new TreeSet<>();
        colours.add("wilderness");
        for (Paint paint : Paint.values()) {
            if (paint != Paint.DRAFT && paint != Paint.BLOCKED && paint != Paint.LIMIT) {
                colours.add(paint.name().toLowerCase(Locale.ROOT));
            }
        }
        for (String locale : List.of("zh_CN", "en_US")) {
            String file = "lang/" + locale + "/notifications.yml";
            var entries = TextCatalog.read(file, files.loadBundled(file).node("messages"));
            for (String colour : colours) {
                String key = "greeting.paint." + colour;
                assertEquals(Set.of("name"), arguments(entries.getOrDefault(key, "")), file + " : " + key);
            }
        }
    }

    @Test
    void bothLanguagesHaveTheSameKeysAndArguments() throws IOException {
        Properties chinese = load("zh_CN");
        Properties english = load("en_US");
        assertEquals(new TreeSet<>(chinese.stringPropertyNames()), new TreeSet<>(english.stringPropertyNames()));
        for (String key : chinese.stringPropertyNames()) {
            assertEquals(arguments(chinese.getProperty(key)), arguments(english.getProperty(key)), key);
        }
    }

    /// 成功是绿色的 ✔，失败是红色的 ✘，提醒是 ⚠；两种语言用同一个标记，句尾不加句号。
    @Test
    void messagesLookTheSame() throws IOException {
        Pattern mark = Pattern.compile("<(green)>✔</green>|<(red)>✘</red>|<(yellow|red)>⚠</\\3>|[✔✘⚠]");
        Properties chinese = load("zh_CN");
        Properties english = load("en_US");
        Set<String> wrong = new TreeSet<>();
        for (String key : chinese.stringPropertyNames()) {
            List<String> marks = new ArrayList<>();
            for (Properties language : List.of(chinese, english)) {
                String text = language.getProperty(key);
                Matcher matcher = mark.matcher(text);
                marks.add(matcher.find() ? matcher.group() : "");
                // 界面里的标记颜色由主题决定。
                if (marks.getLast().length() == 1 && !key.startsWith("ui.") || text.endsWith("。") || text.matches(".*[^.]\\.")) {
                    wrong.add(key + "=" + text);
                }
            }
            if (!marks.getFirst().equals(marks.getLast())) {
                wrong.add(key + ": " + marks);
            }
        }
        assertEquals(Set.of(), wrong);
    }

    @Test
    void everyBuiltinFlagIsNamed() throws IOException {
        Properties chinese = load("zh_CN");
        BuiltinFlags.all().forEach(flag ->
                assertTrue(chinese.containsKey("flag." + flag.key().path()), flag.key().asString()));
    }

    /// 代码里以字面量出现的翻译键都要有文本，防止打错字。
    @Test
    void everyLiteralKeyInTheCodeExists() throws IOException {
        Properties chinese = load("zh_CN");
        Pattern call = Pattern.compile("(?:(?<![.\\w])(?:text|button|suggest)|\\bsend|\\brun\\.say)\\((?:call\\.sender\\(\\), |player, |receiver, )?\"([a-z_.]+[a-z_])\"");
        Pattern failure = Pattern.compile("\"yiyundomain\\.((?:failure|name)\\.[a-z_]+)\"");
        Set<String> missing = new TreeSet<>();
        for (String source : new String[] {"src/main/java", "../yiyundomain-core/src/main/java"}) {
            try (Stream<Path> files = Files.walk(Path.of(source))) {
                for (Path file : files.filter(path -> path.toString().endsWith(".java")).toList()) {
                    String text = Files.readString(file);
                    for (Pattern pattern : new Pattern[] {call, failure}) {
                        pattern.matcher(text).results().map(result -> result.group(1))
                                .filter(key -> !chinese.containsKey(key)).forEach(missing::add);
                    }
                }
            }
        }
        assertEquals(Set.of(), missing);
    }
}
