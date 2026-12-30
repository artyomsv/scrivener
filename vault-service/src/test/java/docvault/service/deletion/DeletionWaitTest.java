package docvault.service.deletion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import io.smallrye.config.PropertiesConfigSource;
import io.smallrye.config.SmallRyeConfigBuilder;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** L07 as the operator writes it. */
@Covers("FR-16")
class DeletionWaitTest {

    @Test
    void onlyAMissingValueIsTheDefault() {
        DeletionWait wait = of(Map.of());

        assertTrue(wait.isValid());
        assertEquals(Duration.ofDays(7), wait.time());
    }

    @ParameterizedTest
    @CsvSource({"1d, P1D", "24h, P1D", "P1D, P1D", "30d, P30D", "86400, P1D"})
    void oneDayAndMoreIsPermitted(String text, Duration time) {
        DeletionWait wait = of(Map.of(DeletionWait.KEY, text));

        assertTrue(wait.isValid());
        assertEquals(time, wait.time());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "23h", "86399", "0", "-7d", "P-7D", "TEST", "7 days", "d"})
    void aShortWaitAndATextThatIsNoTimeAreRefused(String text) {
        DeletionWait wait = of(Map.of(DeletionWait.KEY, text));

        assertFalse(wait.isValid());
        assertThrows(IllegalStateException.class, wait::time);
    }

    private static DeletionWait of(Map<String, String> values) {
        return new DeletionWait(
                new SmallRyeConfigBuilder()
                        .withSources(new PropertiesConfigSource(values, "TEST-file", 100))
                        .build());
    }
}
