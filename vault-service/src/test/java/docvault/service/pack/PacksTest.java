package docvault.service.pack;

import static docvault.service.pack.SmallPack.OTHER;
import static docvault.service.pack.SmallPack.field;
import static docvault.service.pack.SmallPack.type;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.pack.api.DocumentTypeDef;
import docvault.pack.api.ExtractionDef;
import docvault.pack.api.FieldDef;
import docvault.pack.api.Pack;
import docvault.pack.api.PackInfo;
import docvault.pack.api.YearSupport;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Optional;
import java.util.ServiceConfigurationError;

/** T-OPS-01: start check 13. The two packs for tests are in META-INF/services. */
@Covers("FR-86")
class PacksTest {

    private static final String ID = "TEST-a";

    private record Config(Optional<List<String>> enabled) implements PacksConfig {}

    @Test
    void onlyAnEnabledPackOfTheClassPathIsUsed() {
        Packs packs = new Packs(new Config(Optional.of(List.of(ReadingPack.ID))));

        assertTrue(packs.open());

        assertEquals(1, packs.all().size());
        assertEquals("TEST-read", packs.pack(ReadingPack.ID).orElseThrow().info().id());
        assertEquals(
                "TEST-Brief", packs.documentType(ReadingPack.LETTER).orElseThrow().originalName());
        assertEquals("TEST-Betrag", packs.field(ReadingPack.AMOUNT).orElseThrow().originalName());
        assertEquals(Optional.empty(), packs.pack(OTHER));
        assertEquals(Optional.empty(), packs.documentType(OTHER + ".letter"));
        assertEquals(Optional.empty(), packs.field(OTHER + ".amount"));
    }

    @Test
    void twoPacksWorkTogether() {
        Packs packs = new Packs(new Config(Optional.of(List.of(OTHER, ReadingPack.ID))));

        assertTrue(packs.open());

        assertEquals(2, packs.all().size());
        assertTrue(packs.field(OTHER + ".amount").isPresent());
        assertTrue(packs.field(ReadingPack.AMOUNT).isPresent());
    }

    /** 2026 is the first year with a return. */
    @Test
    void thePackOfTheProductIsFoundByItsId() {
        String id = ProductPacks.ids();
        Packs packs = new Packs(new Config(Optional.of(List.of(id))));

        assertTrue(packs.open());

        Pack pack = packs.pack(id).orElseThrow();
        assertEquals(List.of(pack), packs.all());
        assertEquals(YearSupport.FULL, pack.yearSupport(2026));
        assertEquals(YearSupport.ARCHIVE_ONLY, pack.yearSupport(2025));
        assertEquals(YearSupport.NOT_SUPPORTED, pack.yearSupport(1990));
        // Without a schema, the check of the start would have looked at nothing.
        assertTrue(
                pack.documentTypes().stream()
                        .anyMatch(type -> pack.extraction(type.id()).isPresent()));
    }

    @Test
    void anUnknownPackStopsTheStart() {
        assertFalse(new Packs(new Config(Optional.of(List.of("TEST-unknown")))).open());
        assertFalse(
                new Packs(new Config(Optional.of(List.of(ReadingPack.ID, "TEST-unknown")))).open());
    }

    @Test
    void aMissingChoiceIsOnlyGoodWithoutAPack() {
        Config nothing = new Config(Optional.empty());

        assertFalse(new Packs(nothing).open());
        assertTrue(new Packs(nothing, List::of).open());
    }

    @Test
    void aPackThatIsThereTwiceStopsTheStart() {
        Pack pack = pack(List.of(), List.of());

        assertTrue(opens(pack));
        assertFalse(opens(pack, pack));
        assertFalse(
                new Packs(new Config(Optional.of(List.of(ID, ID))), () -> List.of(pack)).open());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "TEST_a", "TEST-a.b", "-TEST", "TEST-"})
    void aPackIdHasOnlyLettersDigitsAndSingleHyphens(String id) {
        assertFalse(PackRules.isChoiceValid(List.of(id), List.of(id)));
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "amount",
                "TEST-b.amount",
                "TEST-a",
                "TEST-a.",
                "TEST-aamount",
                "TEST-ab.amount",
                "TEST-a.Amount",
                "TEST-a.net-amount",
                "TEST-a.amount_",
                "TEST-a.amount..first",
                "TEST-a.amount "
            })
    void aWrongIdStopsTheStart(String id) {
        assertFalse(opens(pack(List.of(type(id)), List.of())));
        assertFalse(opens(pack(List.of(), List.of(field(id)))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"TEST-a.amount", "TEST-a.pillar3", "TEST-a.net_amount.first"})
    void aGoodIdIsNoFault(String id) {
        assertTrue(opens(pack(List.of(type(id, id)), List.of(field(id)))));
    }

    @Test
    void anIdThatIsThereTwiceStopsTheStart() {
        String id = ID + ".amount";

        assertFalse(opens(pack(List.of(type(id), type(id)), List.of())));
        assertFalse(opens(pack(List.of(), List.of(field(id), field(id)))));
    }

    @Test
    void aTypeNamesOnlyKnownFields() {
        String letter = ID + ".letter";
        String amount = ID + ".amount";
        String number = ID + ".number";
        List<FieldDef> fields = List.of(field(amount), field(number));

        assertTrue(opens(pack(List.of(type(letter, amount)), fields)));
        assertFalse(opens(pack(List.of(type(letter, ID + ".unknown")), fields)));
        assertFalse(opens(pack(List.of(type(letter, amount, amount)), fields)));
        assertFalse(
                opens(
                        pack(
                                List.of(
                                        new DocumentTypeDef(
                                                letter,
                                                letter,
                                                "TEST-paper",
                                                List.of(amount),
                                                List.of(number))),
                                fields)));
    }

    @Test
    void anotherShapeOfTheAnswerStopsTheStart() {
        assertTrue(opens(packWithSchema(ReadingPack.SCHEMA)));
        assertFalse(opens(packWithSchema("{\"type\": \"object\"}")));
    }

    @Test
    void aPackThatFailsStopsTheStart() {
        Pack failing =
                new SmallPack(ID, List.of(), List.of()) {
                    @Override
                    public PackInfo info() {
                        throw new IllegalArgumentException("TEST-fault");
                    }
                };

        assertFalse(opens(failing));
        assertFalse(
                new Packs(
                                new Config(Optional.of(List.of(ID))),
                                () -> {
                                    throw new ServiceConfigurationError("TEST-fault");
                                })
                        .open());
    }

    private static Pack pack(List<DocumentTypeDef> types, List<FieldDef> fields) {
        return new SmallPack(ID, types, fields);
    }

    private static Pack packWithSchema(String schema) {
        return new SmallPack(ID, List.of(type(ID + ".letter")), List.of()) {
            @Override
            public Optional<ExtractionDef> extraction(String documentTypeId) {
                return Optional.of(new ExtractionDef("TEST-1", "TEST-words", schema, false));
            }
        };
    }

    private static boolean opens(Pack... found) {
        return new Packs(new Config(Optional.of(List.of(ID))), () -> List.of(found)).open();
    }
}
