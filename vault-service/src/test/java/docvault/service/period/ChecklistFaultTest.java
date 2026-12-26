package docvault.service.period;

import static docvault.pack.api.ItemState.MISSING;
import static docvault.pack.api.ItemState.NOT_NEEDED;
import static docvault.pack.api.ItemState.PRESENT;
import static docvault.service.period.ChecklistEngineTest.CHECKED;
import static docvault.service.period.ChecklistEngineTest.FACTS;
import static docvault.service.period.ChecklistEngineTest.ITEM;
import static docvault.service.period.ChecklistEngineTest.UNKNOWN;
import static docvault.service.period.ChecklistEngineTest.YEAR;
import static docvault.service.period.ChecklistEngineTest.build;
import static docvault.service.period.ChecklistEngineTest.facts;
import static docvault.service.period.ChecklistEngineTest.item;
import static docvault.service.period.ChecklistEngineTest.paper;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import docvault.arch.Covers;
import docvault.pack.api.ChecklistItem;
import docvault.pack.api.YearFacts;
import docvault.service.log.LogLines;
import docvault.service.web.ErrorCode;
import docvault.service.web.Refusal;
import io.vertx.core.json.JsonObject;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Wrong answers of a pack to the checklist engine (docs/spec/05, section 12.2, step 3). */
@Covers("FR-30")
class ChecklistFaultTest {

    @Test
    void aWrongAnswerIsAFaultOfThePackAndTheLogSaysTheRule() {
        ChecklistItem good = item(ITEM, MISSING, List.of(), false);

        assertRefused(5, item(ITEM, PRESENT, List.of(CHECKED, UNKNOWN), false));
        assertRefused(5, good, good);
        // An item without a paper names one. A mark would hide this paper.
        assertRefused(5, item(ITEM, MISSING, List.of(CHECKED), false));
        assertRefused(5, item(ITEM, NOT_NEEDED, List.of(CHECKED), false));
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

    @Test
    void aPaperOfTheYearBeforeIsNoPaperOfThisYear() {
        AnsweringPack pack = new AnsweringPack(item(ITEM, PRESENT, List.of(UNKNOWN), true));
        Optional<YearFacts> before = Optional.of(facts(YEAR - 1, paper(UNKNOWN)));

        assertEquals(5, refusedLine(pack, before).getInteger("rule"));
    }

    @Test
    void aPackThatFailsIsNamedInTheLogWithoutItsMessage() {
        List<ChecklistItem> hole = new ArrayList<>();
        hole.add(null);
        List<AnsweringPack> packs =
                List.of(
                        new AnsweringPack(() -> hole),
                        new AnsweringPack(() -> null),
                        new AnsweringPack(() -> {
                            throw new IllegalStateException("CANARY-message");
                        }));

        for (AnsweringPack pack : packs) {
            JsonObject line = refusedLine(pack, Optional.empty());

            assertEquals(AnsweringPack.ID, line.getString("packId"));
            assertEquals(
                    Set.of(
                            "ts",
                            "level",
                            "service",
                            "version",
                            "event",
                            "packId",
                            "errorClass",
                            "errorAt"),
                    line.fieldNames());
            assertFalse(line.encode().contains("CANARY-"), line::encode);
        }
    }

    private static void assertRefused(int rule, ChecklistItem... answer) {
        JsonObject line = refusedLine(new AnsweringPack(answer), Optional.empty());

        assertEquals(
                Set.of("ts", "level", "service", "version", "event", "packId", "rule"),
                line.fieldNames());
        assertEquals(AnsweringPack.ID, line.getString("packId"));
        assertEquals(rule, line.getInteger("rule"));
    }

    private static JsonObject refusedLine(AnsweringPack pack, Optional<YearFacts> previous) {
        List<JsonObject> lines =
                LogLines.of(() -> {
                    Refusal refusal =
                            assertThrows(Refusal.class, () -> build(pack, FACTS, previous));
                    assertEquals(ErrorCode.INTERNAL_ERROR, refusal.code());
                });

        assertEquals(1, lines.size(), lines::toString);
        assertEquals("pack_answer_refused", lines.getFirst().getString("event"));
        return lines.getFirst();
    }
}
