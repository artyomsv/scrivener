package docvault.service.document;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.arch.Covers;
import docvault.pack.api.Money;
import docvault.pack.api.ValueType;
import java.math.BigDecimal;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Each row of the table in part 05, section 9.2. All values are made up. */
@Covers({"FR-23", "FR-24"})
class ValueParserTest {

    private static final PaperContext PAPER = new PaperContext("TEST-Seite", "CHF", 1970);

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '"',
            value = {
                "0.00 | 0.00 | CHF",
                "CHF 0.01 | 0.01 | CHF",
                "CHF0,01 | 0.01 | CHF",
                "0.01 CHF | 0.01 | CHF",
                "\"CHF\n0.01\" | 0.01 | CHF",
                "CHF\u00A00.01 | 0.01 | CHF",
                "Fr. 0.01 | 0.01 | CHF",
                "SFr. 0.01 | 0.01 | CHF",
                "0.01 Franken | 0.01 | CHF",
                "EUR 0.01 | 0.01 | EUR",
                "€ 0.01 | 0.01 | EUR",
                "0.01€ | 0.01 | EUR",
                "0.01 Euro | 0.01 | EUR",
                "USD -0.01 | -0.01 | USD",
                "0.01- CHF | -0.01 | CHF",
                "0.-- | 0.00 | CHF",
                "CHF 0.- | 0.00 | CHF",
                "CHF -0.00 | 0.00 | CHF",
                "CHF 1'111.00 | 1111.00 | CHF",
                "CHF 1\u2019111.00 | 1111.00 | CHF",
                "CHF 1\u2009111.00 | 1111.00 | CHF",
                "CHF 1 111.-- | 1111.00 | CHF",
            })
    void money(String printed, String text, String currency) {
        ParsedValue value = ValueParser.parse(ValueType.MONEY, printed, PAPER);

        Money money = new Money(new BigDecimal(text), currency);
        assertEquals(new ParsedValue(Optional.of(text), Optional.of(money), true), value);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "1.111",
                "1,111",
                "CHF 1.111",
                "CHF 1.111,50",
                "$ 0.01",
                "XXX 0.01",
                "CHE 0.01",
                "TEST 0.01",
                "CHF 0.01 EUR",
                "CHF",
                "CHF 0.01 0.01",
                ""
            })
    void moneyIsUnclear(String printed) {
        assertUnclear(ValueType.MONEY, printed);
    }

    @ParameterizedTest
    @CsvSource({
        "TEST-Seite CHF 0.00, true",
        "TEST-Seite Fr. 0.00 Franken, true",
        "TEST-Seite ABC, true",
        "TEST-Seite CHE-000.000.000 MWST, true",
        "TEST-Seite AUS DEM JAHR 1970, true",
        "TEST-Seite EUR 0.00, false",
        "TEST-Seite 0.00€, false",
        "TEST-Seite US$ 0.00, false",
    })
    void aMissingCurrencyIsADoubtOnlyBesideAnotherOne(String pageText, boolean clear) {
        PaperContext paper = new PaperContext(pageText, "CHF", 1970);

        ParsedValue missing = ValueParser.parse(ValueType.MONEY, "0.01", paper);
        ParsedValue printed = ValueParser.parse(ValueType.MONEY, "CHF 0.01", paper);

        Optional<Money> money = Optional.of(new Money(new BigDecimal("0.01"), "CHF"));
        assertEquals(new ParsedValue(Optional.of("0.01"), money, clear), missing);
        assertEquals(new ParsedValue(Optional.of("0.01"), money, true), printed);
    }

    @Test
    void aMissingCurrencyIsTheOneOfThePack() {
        PaperContext paper = new PaperContext("TEST-Seite", "EUR", 1970);

        ParsedValue value = ValueParser.parse(ValueType.MONEY, "0.01", paper);

        assertEquals(Optional.of(new Money(new BigDecimal("0.01"), "EUR")), value.money());
    }

    @ParameterizedTest
    @CsvSource(
            delimiter = '|',
            quoteCharacter = '"',
            value = {
                "NUMBER | 1'111,5 | 1111.5",
                "NUMBER | 0.01- | -0.01",
                "PERCENT | 0.01% | 0.01",
                "PERCENT | 0,01 % | 0.01",
                "PERCENT | 1 | 1",
                "YEAR | 1970 | 1970",
                "YEAR | \" 1970 \" | 1970",
                "TEXT | \" TEST-a \n\u00A0 b\" | TEST-a b",
                "TEXT | TEST-u\u0308 | TEST-\u00FC",
                "IDENTIFIER | test-1.1 a | TEST-11A",
                "YES_NO | true | true",
                "YES_NO | false | false",
            })
    void otherTypes(ValueType type, String printed, String text) {
        assertText(text, ValueParser.parse(type, printed, PAPER));
    }

    @ParameterizedTest
    @CsvSource({
        "NUMBER, 1.111",
        "NUMBER, 007",
        "NUMBER, 0.01%",
        "PERCENT, 1.111%",
        "PERCENT, %",
        "PERCENT, 1%%",
        "YEAR, 70",
        "YEAR, 19700",
        "YEAR, 1970/71",
        "IDENTIFIER, . .",
        "YES_NO, TEST",
        "YES_NO, X",
    })
    void otherTypesAreUnclear(ValueType type, String printed) {
        assertUnclear(type, printed);
    }

    @ParameterizedTest
    @EnumSource(ValueType.class)
    void anEmptyTextIsUnclear(ValueType type) {
        assertUnclear(type, " \n\u00A0");
    }

    @ParameterizedTest
    @EnumSource(ValueType.class)
    void theNormalFormStaysTheSame(ValueType type) {
        String text =
                switch (type) {
                    case MONEY, NUMBER, PERCENT -> "-0.01";
                    case DATE -> "1970-01-01";
                    case YEAR -> "1970";
                    case TEXT, IDENTIFIER -> "TEST-1";
                    case YES_NO -> "true";
                };

        assertEquals(Optional.of(text), ValueParser.parse(type, text, PAPER).text());
    }

    @Test
    void noContentIsInTheShortText() {
        PaperContext paper = new PaperContext("CANARY-page", "CHF", 1970);
        ParsedValue value = ValueParser.parse(ValueType.TEXT, "CANARY-value", paper);

        assertFalse((paper + " " + value).contains("CANARY-"));
    }

    private static void assertText(String text, ParsedValue value) {
        assertEquals(new ParsedValue(Optional.of(text), Optional.empty(), true), value);
    }

    private static void assertUnclear(ValueType type, String printed) {
        assertEquals(ParsedValue.UNCLEAR, ValueParser.parse(type, printed, PAPER));
    }
}
