package docvault.service.document;

import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import java.util.Optional;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The row DATE of the table in part 05, section 9.2. */
@Covers("FR-24")
class DateReaderTest {

    @ParameterizedTest
    @ValueSource(
            strings = {
                "01.01.1970",
                "1.1.70",
                "1. 1. 1970",
                "1970-01-01",
                "1. Januar 1970",
                "1.Januar 1970",
                "1 Jan. 70",
                "1 January 1970",
                "1st January 1970",
                "January 1, 1970",
                "Jan. 1st, 1970",
                "JANUAR 1 1970",
            })
    void readsTheFirstDay(String printed) {
        assertEquals(Optional.of("1970-01-01"), DateReader.read(printed, 1970));
    }

    @ParameterizedTest
    @CsvSource({
        "Januar, January, 01",
        "Februar, February, 02",
        "März, March, 03",
        "April, April, 04",
        "Mai, May, 05",
        "Juni, June, 06",
        "Juli, July, 07",
        "August, August, 08",
        "September, September, 09",
        "Oktober, October, 10",
        "November, November, 11",
        "Dezember, December, 12",
        "Jan, Jan, 01",
        "Feb, Feb, 02",
        "Mär, Mar, 03",
        "Apr, Apr, 04",
        "Jun, Jun, 06",
        "Jul, Jul, 07",
        "Aug, Aug, 08",
        "Sept, Sep, 09",
        "Okt, Oct, 10",
        "Nov, Nov, 11",
        "Dez, Dec, 12",
    })
    void readsEachMonth(String german, String english, String month) {
        Optional<String> date = Optional.of("1970-" + month + "-01");

        assertEquals(date, DateReader.read("1. " + german + " 1970", 1970));
        assertEquals(date, DateReader.read("1 " + english + " 1970", 1970));
    }

    @ParameterizedTest
    @CsvSource({
        "1970, 70, 1970",
        "1970, 71, 1971",
        "1970, 72, 1872",
        "1970, 00, 1900",
        "1999, 00, 2000",
        "1999, 01, 1901",
        "2000, 01, 2001",
        "2000, 02, 1902",
    })
    void twoDigitsAreNotLaterThanNextYear(int currentYear, String printed, String year) {
        assertEquals(
                Optional.of(year + "-01-01"), DateReader.read("01.01." + printed, currentYear));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "30.02.1970",
                "01.13.1970",
                "00.01.1970",
                "01/01/1970",
                "01.01.197",
                "01.01.19700",
                "01.01.",
                "Januar 1970",
                "January 19 70",
                "1. Test 1970",
                "01.01.1970 01.01.1970",
                "1\u00B2.1.1970",
            })
    void refusesWhatIsNotOneDay(String printed) {
        assertEquals(Optional.empty(), DateReader.read(printed, 1970));
    }
}
