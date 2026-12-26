package docvault.service.period;

import static docvault.pack.api.ItemState.MISSING;
import static docvault.pack.api.ItemState.NOT_NEEDED;
import static docvault.pack.api.ItemState.PRESENT;
import static docvault.pack.api.ItemState.TO_CHECK;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.pack.api.ChecklistItem;
import docvault.pack.api.DocumentFact;
import docvault.pack.api.ItemState;
import docvault.pack.api.PersonFact;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueState;
import docvault.pack.api.ValueType;
import docvault.pack.api.YearFacts;
import docvault.service.log.LogLines;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import io.vertx.core.json.JsonObject;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/** The checklist engine with a pack that knows no real paper (docs/spec/05, section 12.2). */
@Covers("FR-30")
class ChecklistEngineTest {

    private static final int YEAR = 1970;

    private static final String ITEM = AnsweringPack.ID + ".check.one";

    private static final UUID CHECKED = new UUID(0, 1);
    private static final UUID UNCHECKED = new UUID(0, 2);
    private static final UUID UNKNOWN = new UUID(0, 3);
    private static final UUID PERSON = new UUID(0, 4);

    private static final YearFacts FACTS =
            facts(
                    YEAR,
                    paper(CHECKED, value(AnsweringPack.OTHER_VALUE, ValueState.CHECKED)),
                    paper(UNCHECKED, value(AnsweringPack.OTHER_VALUE, ValueState.MACHINE)));

    /** The table of step 5, and what step 4 does before it. */
    @ParameterizedTest
    @CsvSource({
        "MISSING,    none,      true,  NOT_NEEDED",
        "MISSING,    none,      false, MISSING",
        "PRESENT,    checked,   true,  PRESENT",
        "PRESENT,    checked,   false, PRESENT",
        "TO_CHECK,   checked,   true,  TO_CHECK",
        "TO_CHECK,   checked,   false, TO_CHECK",
        "NOT_NEEDED, none,      true,  NOT_NEEDED",
        "NOT_NEEDED, none,      false, NOT_NEEDED",
        "PRESENT,    unchecked, false, TO_CHECK",
        "PRESENT,    unchecked, true,  TO_CHECK",
        "PRESENT,    both,      false, TO_CHECK",
        "PRESENT,    none,      false, MISSING",
        "PRESENT,    none,      true,  NOT_NEEDED"
    })
    void theStateIsTheOneOfTheTable(
            ItemState given, String papers, boolean marked, ItemState shown) {
        List<UUID> documents =
                switch (papers) {
                    case "checked" -> List.of(CHECKED);
                    case "unchecked" -> List.of(UNCHECKED);
                    case "both" -> List.of(CHECKED, UNCHECKED);
                    default -> List.of();
                };
        AnsweringPack pack = new AnsweringPack(item(ITEM, given, documents, false));

        Checklist list =
                ChecklistEngine.build(
                        pack, FACTS, Optional.empty(), marked ? Set.of(ITEM) : Set.of(), 0);

        assertEquals(List.of(shown), list.items().stream().map(ChecklistItem::state).toList());
    }

    /** A value that is no key value does not hold the paper back, as for the pack itself. */
    @Test
    void onlyKeyValuesDecideWhenTheTypeHasSome() {
        assertEquals(PRESENT, stateOfBill(ValueState.CHECKED, ValueState.MACHINE));
        assertEquals(TO_CHECK, stateOfBill(ValueState.MACHINE, ValueState.CHECKED));
    }

    private static ItemState stateOfBill(ValueState key, ValueState other) {
        DocumentFact bill =
                new DocumentFact(
                        CHECKED,
                        AnsweringPack.BILL,
                        Optional.empty(),
                        Optional.empty(),
                        List.of(
                                value(AnsweringPack.KEY_VALUE, key),
                                value(AnsweringPack.OTHER_VALUE, other)));
        return onlyState(facts(YEAR, bill));
    }

    @Test
    void aPaperWithoutAValueIsNotChecked() {
        assertEquals(TO_CHECK, onlyState(facts(YEAR, paper(CHECKED))));
    }

    private static ItemState onlyState(YearFacts facts) {
        AnsweringPack pack = new AnsweringPack(item(ITEM, PRESENT, List.of(CHECKED), false));
        return build(pack, facts, Optional.empty()).items().getFirst().state();
    }

    @Test
    void whatTheUserMustDoComesFirstAndTheOrderOfThePackStays() {
        AnsweringPack pack =
                new AnsweringPack(
                        item(id("g"), NOT_NEEDED, List.of(), false),
                        item(id("f"), PRESENT, List.of(CHECKED), true),
                        item(id("e"), TO_CHECK, List.of(UNCHECKED), true),
                        item(id("d"), MISSING, List.of(), false),
                        item(id("b"), MISSING, List.of(), true),
                        item(id("c"), MISSING, List.of(), false),
                        item(id("a"), MISSING, List.of(), true));

        assertEquals(
                List.of(id("b"), id("a"), id("d"), id("c"), id("e"), id("f"), id("g")),
                build(pack, FACTS, Optional.empty()).items().stream()
                        .map(ChecklistItem::id)
                        .toList());
    }

    @Test
    void anItemKeepsAllButItsState() {
        ChecklistItem given =
                new ChecklistItem(
                        ITEM,
                        id("name"),
                        PRESENT,
                        List.of(UNCHECKED),
                        true,
                        Optional.of(PERSON),
                        Optional.of("TEST-issuer"));

        assertEquals(
                new ChecklistItem(
                        ITEM,
                        id("name"),
                        TO_CHECK,
                        List.of(UNCHECKED),
                        true,
                        Optional.of(PERSON),
                        Optional.of("TEST-issuer")),
                build(new AnsweringPack(given), FACTS, Optional.empty()).items().getFirst());
    }

    @Test
    void aYearBeforeWithoutAPaperIsNoYearBefore() {
        AnsweringPack pack = new AnsweringPack();
        YearFacts full = facts(YEAR - 1, paper(UNKNOWN));

        assertFalse(build(pack, FACTS, Optional.empty()).hasPreviousYear());
        assertFalse(build(pack, FACTS, Optional.of(facts(YEAR - 1))).hasPreviousYear());
        assertTrue(build(pack, FACTS, Optional.of(full)).hasPreviousYear());
        assertEquals(List.of(Optional.empty(), Optional.empty(), Optional.of(full)), pack.previous);
    }

    @Test
    void anotherYearIsNotTheYearBefore() {
        for (int year : List.of(YEAR - 2, YEAR, YEAR + 1)) {
            Optional<YearFacts> wrong = Optional.of(facts(year, paper(UNKNOWN)));
            assertThrows(
                    IllegalArgumentException.class, () -> build(new AnsweringPack(), FACTS, wrong));
        }
    }

    @Test
    void aMarkWithoutAnItemHasNoEffectAndTheOpenQuestionsAreCounted() {
        Checklist list =
                ChecklistEngine.build(
                        new AnsweringPack(), FACTS, Optional.empty(), Set.of(id("old")), 2);

        assertEquals(List.of(), list.items());
        assertEquals(2, list.openDuplicates());
    }

    @Test
    void aWrongAnswerIsAFaultOfThePackAndTheLogSaysTheRule() {
        ChecklistItem good = item(ITEM, MISSING, List.of(), false);

        assertRefused(5, item(ITEM, PRESENT, List.of(CHECKED, UNKNOWN), false));
        assertRefused(5, good, good);
        assertRefused(
                5,
                new ChecklistItem(
                        ITEM,
                        ITEM,
                        MISSING,
                        List.of(),
                        false,
                        Optional.of(UNKNOWN),
                        Optional.empty()));
        assertRefused(1, item("CANARY-pack.check.one", MISSING, List.of(), false));
        assertRefused(1, item(AnsweringPack.ID + "s.check.one", MISSING, List.of(), false));
    }

    private static void assertRefused(int rule, ChecklistItem... answer) {
        AnsweringPack pack = new AnsweringPack(answer);
        List<JsonObject> lines =
                LogLines.of(() -> {
                    Refusal refusal =
                            assertThrows(Refusal.class, () -> build(pack, FACTS, Optional.empty()));
                    assertEquals(ErrorCode.INTERNAL_ERROR, refusal.code());
                });

        assertEquals(1, lines.size(), lines::toString);
        JsonObject line = lines.getFirst();
        assertEquals(
                Set.of("ts", "level", "service", "version", "event", "packId", "rule"),
                line.fieldNames());
        assertEquals("pack_answer_refused", line.getString("event"));
        assertEquals(AnsweringPack.ID, line.getString("packId"));
        assertEquals(rule, line.getInteger("rule"));
    }

    private static Checklist build(
            AnsweringPack pack, YearFacts facts, Optional<YearFacts> previous) {
        return ChecklistEngine.build(pack, facts, previous, Set.of(), 0);
    }

    private static String id(String name) {
        return AnsweringPack.ID + ".check." + name;
    }

    private static ChecklistItem item(
            String id, ItemState state, List<UUID> documents, boolean seen) {
        return new ChecklistItem(
                id, id, state, documents, seen, Optional.empty(), Optional.empty());
    }

    private static YearFacts facts(int year, DocumentFact... papers) {
        return new YearFacts(
                year,
                List.of(new PersonFact(PERSON, "PRIMARY", Optional.empty())),
                List.of(papers));
    }

    private static DocumentFact paper(UUID id, ValueFact... values) {
        return new DocumentFact(
                id, AnsweringPack.LETTER, Optional.empty(), Optional.empty(), List.of(values));
    }

    private static ValueFact value(String fieldId, ValueState state) {
        return new ValueFact(
                new UUID(1, state.ordinal()),
                fieldId,
                ValueType.TEXT,
                "TEST-value",
                Optional.empty(),
                state,
                Optional.empty(),
                Optional.empty());
    }
}
