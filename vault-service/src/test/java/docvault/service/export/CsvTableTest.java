package docvault.service.export;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.service.export.CsvTable.Column;
import docvault.service.export.CsvTable.Kind;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** T-DOC-15: the tables in an export. */
@Covers("FR-09")
class CsvTableTest {

    private static final CsvTable TABLE =
            new CsvTable(
                    List.of(
                            new Column("TEST-Name", Kind.TEXT),
                            new Column("TEST-Betrag", Kind.NUMBER),
                            new Column("TEST-Währung", Kind.TEXT)));

    private static final CsvTable TEXT = new CsvTable(List.of(new Column("TEST", Kind.TEXT)));
    private static final CsvTable NUMBER = new CsvTable(List.of(new Column("TEST", Kind.NUMBER)));

    @Test
    void theFileStartsWithTheByteOrderMark() {
        byte[] head = TABLE.head();

        assertArrayEquals(
                new byte[] {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF}, Arrays.copyOf(head, 3));
        assertEquals(
                "\"TEST-Name\";\"TEST-Betrag\";\"TEST-Währung\"\r\n",
                new String(head, 3, head.length - 3, StandardCharsets.UTF_8));
    }

    @Test
    void textIsInQuotesAndANumberIsNot() {
        assertEquals(
                "\"TEST-Müller\";0.01;\"CHF\"\r\n",
                row(TABLE, text("TEST-Müller"), number("0.01"), text("CHF")));
    }

    @Test
    void anEmptyCellFitsInEachColumn() {
        CsvCell empty = new CsvCell.EmptyCell();

        assertEquals(";;\"\"\r\n", row(TABLE, empty, empty, text("")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"=", "+", "-", "@", "\t", "\r", "\n"})
    void aTextThatASpreadsheetCouldRunGetsASign(String first) {
        assertEquals("\"'" + first + "0.01\"\r\n", row(TEXT, text(first + "0.01")));
        assertEquals("\"'" + first + "\"\r\n", row(TEXT, text(first)));
    }

    /** U+202E turns the text after it around, so a person reads another name. */
    @ParameterizedTest
    @ValueSource(
            strings = {"\u202E", "\u200B", "\u00AD", "\uFEFF", "\u2028", "\u2029", "\0", "\u001B"})
    void aSignThatNobodySeesIsReplaced(String hidden) {
        assertEquals("\"TEST_fdp\"\r\n", row(TEXT, text("TEST" + hidden + "fdp")));
        assertEquals("\"_=0.01\"\r\n", row(TEXT, text(hidden + "=0.01")));
    }

    @Test
    void halfOfACharacterIsReplacedAndAWholeOneStays() {
        assertEquals("\"TEST_\"\r\n", row(TEXT, text("TEST\uD83D")));
        assertEquals("\"TEST\uD83D\uDCC4\"\r\n", row(TEXT, text("TEST\uD83D\uDCC4")));
    }

    @Test
    void theSignInsideOfATextIsHarmless() {
        assertEquals("\"TEST=0.01\"\r\n", row(TEXT, text("TEST=0.01")));
    }

    /** The name of a column gets the same care, because a pack brings it. */
    @Test
    void theHeadFollowsTheSameRule() {
        CsvTable table = new CsvTable(List.of(new Column("=TEST", Kind.TEXT)));

        assertEquals("\uFEFF\"'=TEST\"\r\n", new String(table.head(), StandardCharsets.UTF_8));
    }

    @Test
    void aTextCannotLeaveItsCell() {
        assertEquals("\"TEST\"\";\"\"=0.01\r\n;\"\r\n", row(TEXT, text("TEST\";\"=0.01\r\n;")));
    }

    @ParameterizedTest
    @CsvSource({"0.01, 0.01", "-0.01, -0.01", "0.00, 0.00", "1E+3, 1000", "1E-7, 0.0000001"})
    void aNumberHasADotAndNoOtherSign(String value, String expected) {
        assertEquals(expected + "\r\n", row(NUMBER, number(value)));
    }

    @Test
    void aCellOfTheWrongKindIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> row(NUMBER, text("0.01")));
        assertThrows(IllegalArgumentException.class, () -> row(TEXT, number("0.01")));
    }

    @Test
    void aRowWithAMissingCellIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> row(TABLE, text("TEST-Name")));
    }

    @Test
    void aCellNeverShowsItsContent() {
        assertFalse(text("CANARY-text").toString().contains("CANARY"));
        assertFalse(number("0.01").toString().contains("0.01"));
    }

    private static CsvCell text(String value) {
        return CsvCell.of(value);
    }

    private static CsvCell number(String value) {
        return CsvCell.of(new BigDecimal(value));
    }

    private static String row(CsvTable table, CsvCell... cells) {
        return new String(table.row(List.of(cells)), StandardCharsets.UTF_8);
    }
}
