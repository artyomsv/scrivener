package docvault.pack.api;

import static docvault.pack.api.Samples.ID;
import static docvault.pack.api.Samples.MARK;
import static docvault.pack.api.Samples.MONEY;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** The simple rules that a record checks itself. A message never holds a value. */
class RecordRulesTest {

    @Test
    void anEmptyTextIsRefused() {
        refused("id is empty", () -> new Attachment("", MARK, List.of(), false));
        refused("nameKey is empty", () -> new Attachment(MARK, " ", List.of(), false));
        refused("id is empty", () -> new OwnEntryDef("", MARK, true));
        refused("nameKey is empty", () -> new OwnEntryDef(MARK, " ", false));
        refused("fieldId is empty", () -> entry("", Optional.empty()));
        refused("note is empty", () -> entry(MARK, Optional.of("")));
        refused("jurisdictions is empty", () -> new AgentDef(MARK, MARK, List.of(MARK, "")));
        refused("fieldMapping is empty", () -> mapping("", MARK));
        refused("fieldMapping is empty", () -> mapping(MARK, " "));
        refused("id is empty", () -> new Attachment(null, MARK, List.of(), false));
        assertDoesNotThrow(() -> entry(MARK, Optional.empty()));
    }

    @Test
    void aMissingObjectIsRefused() {
        assertThrows(NullPointerException.class, () -> new Money(null, "CHF"));
        assertThrows(NullPointerException.class, () -> entry(MARK, null));
        assertThrows(NullPointerException.class, () -> new Guide(MARK, null));
    }

    @Test
    void theCurrencyIsACode() {
        for (String currency : List.of("chf", "CH", "CHFF", MARK)) {
            refused(
                    "currency is no code of three letters",
                    () -> new Money(new BigDecimal("0.01"), currency));
            refused("currency is no code of three letters", () -> pack(currency));
        }
    }

    @Test
    void theYearHasLimits() {
        for (int year : List.of(1899, 2101)) {
            refused("year is not from 1900 to 2100", () -> year(year));
        }
        for (int year : List.of(1900, 2100)) {
            assertDoesNotThrow(() -> year(year));
        }
    }

    @Test
    void onlyKnownWordsArePermitted() {
        refused("role is not a known word", () -> new PersonFact(ID, MARK, Optional.empty()));
        refused(
                "kind is not a known word",
                () -> new Finding(MARK, MARK, MARK, List.of(), List.of()));
    }

    @Test
    void anOperandHoldsMoneyOrANumber() {
        Optional<BigDecimal> number = Optional.of(new BigDecimal("0"));
        String fault = "exactly one of money and number";

        refused(fault, () -> operand(Optional.empty(), Optional.empty()));
        refused(fault, () -> operand(Optional.of(MONEY), number));
        assertDoesNotThrow(() -> operand(Optional.empty(), number));
        assertDoesNotThrow(() -> operand(Optional.of(MONEY), Optional.empty()));
    }

    @Test
    void onlyAnAmountHasMoney() {
        refused(
                "money belongs only to type MONEY",
                () -> Samples.value(ValueType.TEXT, Optional.of(MONEY)));
        assertDoesNotThrow(() -> Samples.value(ValueType.TEXT, Optional.empty()));
    }

    @Test
    void numbersThatCannotBeAreRefused() {
        refused("uncheckedValues is below 0", () -> new Overview(List.of(), -1));
        refused("validToYear is before validFromYear", () -> source(1970, 1969));
        assertDoesNotThrow(() -> source(1970, 1970));
    }

    /** Else the giver could change a record after its check. */
    @Test
    void aRecordHoldsItsOwnCopyOfAList() {
        List<String> texts = new ArrayList<>(List.of(MARK));
        AgentDef agent = new AgentDef(MARK, MARK, texts);
        List<GuideSection> sections = new ArrayList<>();
        Guide guide = new Guide(MARK, sections);
        texts.clear();
        sections.add(Samples.GUIDE_SECTION);

        assertEquals(List.of(MARK), agent.jurisdictions());
        assertEquals(List.of(), guide.sections());
        Map<String, String> mapping =
                new StatementImportDef(MARK, List.of(), Map.of()).fieldMapping();
        assertThrows(UnsupportedOperationException.class, () -> mapping.put(MARK, MARK));
    }

    private static void refused(String message, Executable work) {
        String shown = assertThrows(IllegalArgumentException.class, work).getMessage();
        assertEquals(message, shown);
        assertFalse(shown.contains(MARK));
    }

    private static OwnEntry entry(String fieldId, Optional<String> note) {
        return new OwnEntry(fieldId, Optional.empty(), Optional.empty(), note);
    }

    private static StatementImportDef mapping(String from, String to) {
        return new StatementImportDef(MARK, List.of(), Map.of(from, to));
    }

    private static PackInfo pack(String currency) {
        return new PackInfo(MARK, MARK, MARK, currency, List.of(), List.of());
    }

    private static YearFacts year(int year) {
        return new YearFacts(year, List.of(), List.of());
    }

    private static Operand operand(Optional<Money> money, Optional<BigDecimal> number) {
        return new Operand(Optional.empty(), Optional.empty(), Optional.empty(), money, number);
    }

    private static SourceNeed source(int from, int to) {
        return new SourceNeed(MARK, MARK, MARK, MARK, from, Optional.of(to));
    }
}
