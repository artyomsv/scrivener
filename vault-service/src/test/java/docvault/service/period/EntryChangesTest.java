package docvault.service.period;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.pack.api.OwnEntry;
import docvault.service.pack.ReadingPack;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/** Which own entries a return takes (docs/spec/03, section 14). */
@Covers("FR-80")
class EntryChangesTest {

    private static final String AMOUNT = ReadingPack.OWN_AMOUNT;
    private static final String TEXT = ReadingPack.OWN_TEXT;
    private static final AmountView CENT = new AmountView("0.01", "CHF");
    private static final OwnEntry STORED =
            new OwnEntry(TEXT, Optional.empty(), Optional.of("TEST-stored"), Optional.empty());

    private static final EntryChanges CHANGES =
            EntryChanges.of(Optional.of(new ReadingPack()), ReadingPack.RETURN_YEAR);

    /** A wrong request and the name and the code of its fault. */
    private record Wrong(String field, String code, FilingChange change) {}

    static Stream<Wrong> wrongRequests() {
        EntryView good = new EntryView(AMOUNT, CENT, null, null);
        return Stream.of(
                new Wrong("version", "required", new FilingChange(null, List.of(good), null)),
                new Wrong("set", "required", new FilingChange(1, null, null)),
                new Wrong("set", "required", new FilingChange(1, List.of(), List.of())),
                new Wrong("set", "too_large", set(Collections.nCopies(201, good))),
                new Wrong("remove", "too_large", remove(Collections.nCopies(201, TEXT))),
                new Wrong("set", "wrong_format", set(Collections.singletonList(null))),
                new Wrong("set", "not_allowed", set(List.of(good, good))),
                new Wrong(
                        "set",
                        "not_allowed",
                        new FilingChange(1, List.of(text("TEST-new")), List.of(TEXT))),
                new Wrong("remove", "not_allowed", remove(List.of(AMOUNT))),
                new Wrong("remove", "not_allowed", remove(List.of(TEXT, TEXT))),
                new Wrong("remove", "not_allowed", remove(Collections.singletonList(null))),
                wrong("fieldId", "required", new EntryView(null, CENT, null, null)),
                wrong("fieldId", "not_allowed", new EntryView("CANARY-id", CENT, null, null)),
                wrong("amount", "required", new EntryView(AMOUNT, null, null, null)),
                wrong("text", "not_allowed", new EntryView(AMOUNT, CENT, "TEST-text", null)),
                wrong("text", "required", text(null)),
                wrong("text", "required", text("  ")),
                wrong("text", "too_long", text("a".repeat(201))),
                wrong("text", "wrong_format", text("a\nb")),
                wrong("amount", "not_allowed", new EntryView(TEXT, CENT, "TEST-text", null)),
                wrong("note", "too_long", new EntryView(AMOUNT, CENT, null, "a".repeat(4001))),
                wrong("amount", "required", amount(null, "CHF")),
                wrong("currency", "required", amount("0.01", null)),
                wrong("currency", "not_allowed", amount("0.01", "EUR")));
    }

    private static Wrong wrong(String field, String code, EntryView entry) {
        return new Wrong(field, code, set(List.of(entry)));
    }

    private static FilingChange set(List<EntryView> entries) {
        return new FilingChange(1, entries, null);
    }

    private static FilingChange remove(List<String> ids) {
        return new FilingChange(1, null, ids);
    }

    private static EntryView amount(String amount, String currency) {
        return new EntryView(AMOUNT, new AmountView(amount, currency), null, null);
    }

    private static EntryView text(String text) {
        return new EntryView(TEXT, null, text, null);
    }

    @ParameterizedTest
    @MethodSource("wrongRequests")
    void aWrongEntryNamesItsField(Wrong wrong) {
        assertFault(wrong.field(), wrong.code(), CHANGES, wrong.change());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {"", " 0.01", "+0.01", "0.001", ".01", "0.", "0,01", "1e2", "1000000000000"})
    void anAmountInAnotherFormIsRefused(String amount) {
        assertFault("amount", "wrong_format", CHANGES, set(List.of(amount(amount, "CHF"))));
    }

    @ParameterizedTest
    @CsvSource({"0, 0", "-0.01, -0.01", "0.1, 0.1", "999999999999.99, 999999999999.99"})
    void anAmountStaysAsItWasTyped(String typed, String shown) {
        List<OwnEntry> entries = CHANGES.apply(List.of(), set(List.of(amount(typed, "CHF"))));
        assertEquals(shown, EntryView.of(entries.getFirst()).amount().amount());
    }

    @Test
    void aReplacedEntryKeepsItsPlaceAndANewOneIsTheLast() {
        List<OwnEntry> both =
                CHANGES.apply(
                        List.of(STORED),
                        set(Arrays.asList(amount("0.01", "CHF"), text(" TEST-new "))));
        assertEquals(List.of(TEXT, AMOUNT), both.stream().map(OwnEntry::fieldId).toList());
        assertEquals(Optional.of("TEST-new"), both.getFirst().text());
    }

    /** The limit of a list is 200, and the longest note has 4,000 characters. */
    @Test
    void theLimitsThemselvesArePermitted() {
        String note = "a".repeat(4_000);
        EntryView entry = new EntryView(AMOUNT, CENT, null, note);
        assertEquals(
                Optional.of(note), CHANGES.apply(List.of(), set(List.of(entry))).getFirst().note());
        set(Collections.nCopies(200, entry)).check();
    }

    /** Then nobody knows the entries, but the person can still take one away. */
    @Test
    void withoutThePackAnEntryCanOnlyGo() {
        EntryChanges none = EntryChanges.of(Optional.empty(), ReadingPack.RETURN_YEAR);
        assertFault("fieldId", "not_allowed", none, set(List.of(text("TEST-new"))));
        assertEquals(List.of(), none.apply(List.of(STORED), remove(List.of(TEXT))));
    }

    @Test
    void anotherYearKnowsNoEntry() {
        EntryChanges other = EntryChanges.of(Optional.of(new ReadingPack()), 1971);
        assertFault("fieldId", "not_allowed", other, set(List.of(text("TEST-new"))));
    }

    private static void assertFault(
            String field, String code, EntryChanges changes, FilingChange wanted) {
        Refusal refusal =
                assertThrows(
                        Refusal.class,
                        () -> {
                            wanted.check();
                            changes.apply(List.of(STORED), wanted);
                        });
        assertEquals(ErrorCode.INVALID_FIELD, refusal.code());
        assertEquals(1, refusal.fields().size());
        assertEquals(field, refusal.fields().getFirst().name());
        assertEquals(code, refusal.fields().getFirst().code().toString());
    }
}
