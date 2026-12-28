package cn.chlchun.yiyundomain.paper.ui.page;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

class TradeTimeTest {
    @Test
    void shortAndLongDurationsRoundTrip() {
        for (String value : List.of("0", "30m", "6h", "1d", "2w", "3650d")) {
            Duration duration = TradeTime.parse(value);
            assertEquals(duration, TradeTime.parse(TradeTime.format(duration)));
        }
        assertEquals(Duration.ofDays(14), TradeTime.parse("2W"));
    }

    @Test
    void invalidUnitsAndUnboundedInputsAreRejected() {
        for (String value : List.of("", "-3d", "1y", "10", "0h", "1.5d", "3651d", "9999999999999999999h")) {
            assertThrows(IllegalArgumentException.class, () -> TradeTime.parse(value));
        }
    }
}
