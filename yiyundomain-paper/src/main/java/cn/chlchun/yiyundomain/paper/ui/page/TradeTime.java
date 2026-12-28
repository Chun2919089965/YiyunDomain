package cn.chlchun.yiyundomain.paper.ui.page;

import java.time.Duration;
import java.util.Locale;

final class TradeTime {
    private TradeTime() {}

    static Duration parse(String value) {
        String input = value.trim().toLowerCase(Locale.ROOT);
        if (input.equals("0")) {
            return Duration.ZERO;
        }
        if (!input.matches("[1-9][0-9]{0,7}[mhdw]")) {
            throw new IllegalArgumentException("时长格式");
        }
        int count = Integer.parseInt(input.substring(0, input.length() - 1));
        Duration duration = switch (input.charAt(input.length() - 1)) {
            case 'm' -> Duration.ofMinutes(count);
            case 'h' -> Duration.ofHours(count);
            case 'd' -> Duration.ofDays(count);
            case 'w' -> Duration.ofDays(count * 7L);
            default -> throw new IllegalArgumentException("时长单位");
        };
        if (duration.compareTo(Duration.ofDays(3650)) > 0) {
            throw new IllegalArgumentException("时长超限");
        }
        return duration;
    }

    static String format(Duration duration) {
        if (duration.isZero()) {
            return "0";
        }
        if (duration.toMinutes() % 1440 == 0) {
            return duration.toDays() + "d";
        }
        return duration.toMinutes() % 60 == 0 ? duration.toHours() + "h" : duration.toMinutes() + "m";
    }
}
