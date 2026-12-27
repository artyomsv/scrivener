package docvault.service.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import java.math.BigDecimal;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** L55 as the operator writes it, and as the service counts. */
@Covers("FR-92")
class AiMonthLimitTest {

    @ParameterizedTest
    @CsvSource({"20.00, 20000000", "0.01, 10000", "0, 0", "9999999.99, 9999999990000"})
    void anAmountInFrancsIsCountedInMicros(BigDecimal francs, long micros) {
        assertEquals(micros, new AiMonthLimit(francs).micros());
    }

    @ParameterizedTest
    @ValueSource(strings = {"-0.01", "0.001", "10000000"})
    void anotherAmountStopsTheStart(String francs) {
        IllegalStateException fault =
                assertThrows(
                        IllegalStateException.class,
                        () -> new AiMonthLimit(new BigDecimal(francs)));
        assertFalse(fault.getMessage().contains(francs), fault::getMessage);
    }
}
