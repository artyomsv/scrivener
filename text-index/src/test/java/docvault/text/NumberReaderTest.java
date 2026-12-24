package docvault.text;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Part 05, section 9.2. The numbers are made up. */
class NumberReaderTest {

    @ParameterizedTest
    @CsvSource(
            quoteCharacter = '"',
            value = {
                "0, 0",
                "7, 7",
                "0.01, 0.01",
                "\"0,01\", 0.01",
                "0.123, 0.123",
                "1234.567, 1234.567",
                "\"1234,5\", 1234.5",
                "1'111.00, 1111.00",
                "1\u2019111.00, 1111.00",
                "1'111'111, 1111111",
                "1'111.222, 1111.222",
                "1\u2009111.00, 1111.00",
                "1\u202F111.00, 1111.00",
                "1\u00A0111.00, 1111.00",
                "1 111 111.00, 1111111.00",
                "7.--, 7.00",
                "7.-, 7.00",
                "7.\u2014, 7.00",
                "7.\u2013, 7.00",
                "1'111.--, 1111.00",
                "-0.01, -0.01",
                "\u22120.01, -0.01",
                "- 0.01, -0.01",
                "0.01-, -0.01",
                "0.01 -, -0.01",
                "-7.--, -7.00",
                "-0.00, 0.00",
                "\"  0.01 \", 0.01",
                "\u00A00.01\u00A0, 0.01",
                "1\u00B4111.00, 1111.00",
            })
    void readsOneNumber(String printed, String normalForm) {
        assertEquals(Optional.of(normalForm), NumberReader.read(printed));
    }

    @ParameterizedTest
    @ValueSource(strings = {"1.234", "1,234", "12.345", "123,456", "-1.234", "1.234-"})
    void refusesWhatCanBeReadInTwoWays(String printed) {
        assertEquals(Optional.empty(), NumberReader.read(printed));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "",
                " ",
                "-",
                ".",
                "a",
                "1a",
                "0.",
                ".5",
                "1.2.3",
                "01.01.1970",
                "007",
                "0'111",
                "1'11",
                "1111'111",
                "1'111 111",
                "1  111",
                "1_111",
                "-1-",
                "1.---",
                "--1",
                "10\u00B2",
                "1\n111",
                "\u0661",
                "1.234.567",
                "1.234,50"
            })
    void refusesWhatIsNotANumber(String printed) {
        assertEquals(Optional.empty(), NumberReader.read(printed));
    }

    @Test
    void aVeryLongTextEndsFast() {
        assertEquals(Optional.empty(), NumberReader.read("1" + "'111".repeat(10_000) + "x"));
    }
}
