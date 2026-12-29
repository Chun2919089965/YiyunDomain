package cn.chlchun.yiyundomain.core.console;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.jspecify.annotations.NullMarked;

@NullMarked
public final class StartupBanner {
    public enum Mode { STANDARD, MINIMAL, DETAILED }

    public enum Status { READY, CONNECTING, WARNING }

    public record Part(String text, int rgb) { }

    private static final int TITLE = 0x67E8F9;
    private static final int LABEL = 0x93B5D5;
    private static final int DATA = 0xE6F1FF;
    private static final int MUTED = 0x91A4BD;
    private static final int LINE = 0x608BC0;
    private static final int OK = 0x5CE0AD;
    private static final int AMBER = 0xFFC56D;
    private static final String SEPARATOR = "  ·  ";
    private static final List<Part> LOGO = List.of(
            new Part("██╗   ██╗██████╗", TITLE),
            new Part("╚██╗ ██╔╝██╔══██╗", 0x38BDF8),
            new Part(" ╚████╔╝ ██║  ██║", 0x60A5FA),
            new Part("  ╚██╔╝  ██║  ██║", 0x818CF8),
            new Part("   ██║   ██████╔╝", 0x9885FB),
            new Part("   ╚═╝   ╚═════╝", 0xA78BFA));

    private final List<Part> parts = new ArrayList<>();
    private final boolean english;
    private final boolean minimal;
    private final boolean decorated;
    private final boolean colors;

    public StartupBanner(Mode mode, boolean ascii, boolean colors, Locale locale, String version, String platform) {
        this.english = locale.getLanguage().equals("en");
        this.minimal = mode == Mode.MINIMAL;
        this.decorated = ascii && !minimal;
        this.colors = colors && System.getenv("NO_COLOR") == null;
        String runtime = clean(platform) + SEPARATOR + "Java " + Runtime.version().feature();
        if (decorated) {
            for (int index = 0; index < LOGO.size(); index++) {
                Part line = LOGO.get(index);
                add("\n  " + line.text(), line.rgb());
                switch (index) {
                    case 1 -> add("    逸云领地  YiyunDomain", TITLE);
                    case 2 -> add("    v" + clean(version), 0xAE9DFF);
                    case 3 -> add("    " + runtime, MUTED);
                }
            }
        } else {
            add(local("逸云领地", "YiyunDomain") + " v" + clean(version), TITLE);
            if (!minimal) { add(SEPARATOR + runtime, MUTED); }
        }
    }

    public String local(String chinese, String englishText) {
        return english ? englishText : chinese;
    }

    public void row(String label, String value) {
        if (minimal || value.isBlank()) { return; }
        add(decorated ? "\n  ├─ " : "\n  ", LINE);
        add(label + "  ", LABEL);
        add(clean(value), DATA);
    }

    public void data(int domains, int profiles, String storage) {
        String total = String.format(Locale.ROOT, "%,d", domains) + local(" 块领地", " claims");
        if (minimal) {
            add(SEPARATOR + total + SEPARATOR + clean(storage), DATA);
        } else {
            row(local("数据", "Data"), total + SEPARATOR + profiles + local(" 份限制档案", " profiles"));
            row(local("存储", "Storage"), storage);
        }
    }

    public void integrations(List<String> plugins) {
        if (minimal) { return; }
        String line = "";
        for (String plugin : plugins) {
            String name = clean(plugin);
            if (name.isBlank()) { continue; }
            if (!line.isEmpty() && line.length() + SEPARATOR.length() + name.length() > 60) {
                row(local("接入", "Hooks"), line);
                line = "";
            }
            line = line.isEmpty() ? name : line + SEPARATOR + name;
        }
        row(local("接入", "Hooks"), line);
    }

    public void finish(String message, Status status, long millis) {
        add(minimal ? SEPARATOR : decorated ? "\n  ╰─ " : "\n  ", LINE);
        String text = clean(message);
        switch (status) {
            case READY -> add(decorated ? "✔ " + text : text, OK);
            case CONNECTING -> add(decorated ? "… " + text : text, TITLE);
            case WARNING -> add(decorated ? "⚠ " + text : text, AMBER);
        }
        add(SEPARATOR + (millis < 1000 ? millis + " ms" : String.format(Locale.ROOT, "%.2f s", millis / 1000.0)), MUTED);
    }

    public void write(Consumer<String> plainLogger, Consumer<List<Part>> colorLogger) {
        if (colors) {
            try {
                colorLogger.accept(List.copyOf(parts));
                return;
            } catch (RuntimeException | LinkageError unavailable) {
                System.getLogger(StartupBanner.class.getName()).log(System.Logger.Level.DEBUG, "彩色日志不可用", unavailable);
            }
        }
        plainLogger.accept(plain());
    }

    public String plain() {
        return parts.stream().map(Part::text).collect(Collectors.joining());
    }

    private void add(String text, int color) {
        parts.add(new Part(text, color));
    }

    private static String clean(String value) {
        return value.replaceAll("[\\p{Cc}\\p{Zl}\\p{Zp}§]", " ").strip();
    }
}
