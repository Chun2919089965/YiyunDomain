package cn.chlchun.yiyundomain.paper.config;

import java.math.BigDecimal;
import java.util.OptionalInt;
import java.util.regex.Pattern;
import org.spongepowered.configurate.ConfigurationNode;

public final class Durations {
    private static final Pattern TIME = Pattern.compile("([0-9]{1,15}(?:[.][0-9]{1,6})?)(ms|s|m|h|d|w|t)?");
    private Durations() { }

    public static int read(String file, ConfigurationNode node, int unit, int minimum, int maximum) throws ConfigException {
        var result = parse(node.getString(""), unit, minimum, maximum);
        if (result.isPresent()) { return result.getAsInt(); }
        throw new ConfigException(file, ConfigFiles.path(node), "时长须为 " + minimum + "～" + maximum + " 个单位（每单位 " + unit
                + " 毫秒），支持 ms、t、s、m、h、d、w，不可截断或溢出");
    }

    public static OptionalInt parse(String input, int unit, int minimum, int maximum) {
        var match = TIME.matcher(input.strip());
        if (match.matches()) {
            long factor = switch (match.group(2)) {
                case null -> unit;
                case "ms" -> 1;
                case "t" -> 50;
                case "s" -> 1000;
                case "m" -> 60_000;
                case "h" -> 3_600_000;
                case "d" -> 86_400_000;
                case "w" -> 604_800_000;
                default -> throw new IllegalStateException();
            };
            try {
                int value = new BigDecimal(match.group(1)).multiply(BigDecimal.valueOf(factor))
                        .divide(BigDecimal.valueOf(unit)).intValueExact();
                if (value >= minimum && value <= maximum) { return OptionalInt.of(value); }
            } catch (ArithmeticException invalid) { }
        }
        return OptionalInt.empty();
    }
}
