package docvault.pack.contract;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.params.provider.Arguments.arguments;

import docvault.arch.Covers;
import docvault.pack.api.AgentDef;
import docvault.pack.api.DocumentTypeDef;
import docvault.pack.api.FieldDef;
import docvault.pack.api.OwnEntryDef;
import docvault.pack.api.Pack;
import docvault.pack.api.YearSupport;
import java.util.List;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/** T-PAC-01 on a pack without a fault, and the proof that each check finds its planted fault. */
@Covers("FR-86")
class PackContractTest {

    private static final String IDS = "each ID starts with the pack ID";
    private static final String KEYS = "each text key starts with the pack ID";
    private static final String FIELDS = "all fields are known";
    private static final String UNIQUE = "no type and no field is there twice";
    private static final String ENTRIES = "an own entry has its own ID";
    private static final String NO_RETURN = "a year without a return has no own entry";
    private static final String CONSTANTS = "no constant is there twice";
    private static final String STEPS = "a step names only constants of its year";
    private static final String SOURCES = "each constant has a source of its year";
    private static final String LABELS = "each label of a frozen copy has a German text";
    private static final String SAME = "the same input gives the same output";

    @TestFactory
    Stream<DynamicTest> theTestPackKeepsTheContract() {
        return PackContract.testsFor(TestPack::new);
    }

    @ParameterizedTest
    @MethodSource("brokenPacks")
    void aBrokenPackIsFound(String check, Supplier<Pack> pack) {
        assertEquals(List.of(check), redChecks(pack));
    }

    /** A check without a broken pack could be empty. */
    @Test
    void eachCheckHasABrokenPack() {
        List<String> checks =
                PackContract.testsFor(TestPack::new)
                        .map(DynamicTest::getDisplayName)
                        .sorted()
                        .toList();

        assertEquals(
                checks,
                brokenPacks().map(row -> (String) row.get()[0]).distinct().sorted().toList());
    }

    @Test
    void aPackWithoutAYearIsFound() {
        Supplier<Pack> pack =
                () ->
                        new TestPack() {
                            @Override
                            public YearSupport yearSupport(int year) {
                                return YearSupport.NOT_SUPPORTED;
                            }
                        };

        assertEquals(
                List.of(IDS, KEYS, FIELDS, ENTRIES, CONSTANTS, STEPS, SOURCES, LABELS, SAME),
                redChecks(pack));
    }

    static Stream<Arguments> brokenPacks() {
        return Stream.of(
                        TestPack.IDS.stream().map(place -> foreign(IDS, place)),
                        TestPack.KEYS.stream().map(place -> foreign(KEYS, place)),
                        TestPack.LABELS.stream().map(PackContractTest::withoutText),
                        Stream.of(
                                broken(FIELDS, () -> withType(List.of("unknown"), List.of())),
                                broken(FIELDS, () -> withType(List.of(), List.of("field"))),
                                broken(FIELDS, PackContractTest::withoutFields),
                                broken(UNIQUE, PackContractTest::withTwoEqualTypes),
                                broken(UNIQUE, PackContractTest::withTwoEqualFields),
                                broken(ENTRIES, () -> withEntries("entry", "entry")),
                                broken(ENTRIES, () -> withEntries("field")),
                                broken(NO_RETURN, PackContractTest::withAnEntryInEachYear),
                                broken(CONSTANTS, BrokenReturns::withTwoEqualConstants),
                                broken(STEPS, BrokenReturns::withAnUnknownConstantInTheGuide),
                                broken(STEPS, BrokenReturns::withAnUnknownConstantInAValue),
                                broken(STEPS, BrokenReturns::withTheConstantInAnotherYear),
                                broken(SOURCES, BrokenReturns::withAConstantWithoutSource),
                                broken(LABELS, BrokenReturns::withABlankText),
                                broken(SAME, PackContractTest::withAMemory),
                                broken(SAME, BrokenReturns::withAMemoryInAConstant),
                                broken(SAME, BrokenReturns::withAMemoryInAText)))
                .flatMap(rows -> rows);
    }

    private static Arguments foreign(String check, String place) {
        return broken(check, () -> new TestPack(place));
    }

    private static Arguments withoutText(String place) {
        return broken(LABELS, () -> BrokenReturns.withoutText(place));
    }

    private static Arguments broken(String check, Supplier<Pack> pack) {
        return arguments(check, pack);
    }

    private static Pack withType(List<String> fields, List<String> duplicateFields) {
        return new TestPack() {
            @Override
            public List<DocumentTypeDef> documentTypes() {
                return List.of(
                        new DocumentTypeDef(
                                ID + ".type",
                                ID + ".type_name",
                                "TEST-paper",
                                fields.stream().map(PackContractTest::id).toList(),
                                duplicateFields.stream().map(PackContractTest::id).toList()));
            }
        };
    }

    /** Only the calculated value still names the field. */
    private static Pack withoutFields() {
        return new TestPack() {
            @Override
            public List<DocumentTypeDef> documentTypes() {
                return withType(List.of(), List.of()).documentTypes();
            }

            @Override
            public List<FieldDef> fields() {
                return List.of();
            }
        };
    }

    private static Pack withTwoEqualTypes() {
        return new TestPack() {
            @Override
            public List<DocumentTypeDef> documentTypes() {
                DocumentTypeDef type = super.documentTypes().getFirst();
                return List.of(type, type);
            }
        };
    }

    private static Pack withTwoEqualFields() {
        return new TestPack() {
            @Override
            public List<FieldDef> fields() {
                FieldDef field = super.fields().getFirst();
                return List.of(field, field);
            }
        };
    }

    private static Pack withEntries(String... names) {
        return new TestPack() {
            @Override
            public List<OwnEntryDef> ownEntries(int year) {
                return yearSupport(year) == YearSupport.FULL
                        ? Stream.of(names).map(PackContractTest::entry).toList()
                        : List.of();
            }
        };
    }

    private static Pack withAnEntryInEachYear() {
        return new TestPack() {
            @Override
            public List<OwnEntryDef> ownEntries(int year) {
                return List.of(entry("entry"));
            }
        };
    }

    private static Pack withAMemory() {
        return new TestPack() {
            private int calls;

            @Override
            public AgentDef agent(int year) {
                calls++;
                return new AgentDef("TEST-" + calls, "TEST-instructions", List.of("TEST-place"));
            }
        };
    }

    private static OwnEntryDef entry(String name) {
        return new OwnEntryDef(id(name), id("entry_name"), true);
    }

    private static String id(String name) {
        return TestPack.ID + "." + name;
    }

    private static List<String> redChecks(Supplier<Pack> pack) {
        return PackContract.testsFor(pack)
                .filter(PackContractTest::isRed)
                .map(DynamicTest::getDisplayName)
                .toList();
    }

    private static boolean isRed(DynamicTest check) {
        try {
            check.getExecutable().execute();
            return false;
        } catch (AssertionError e) {
            return true;
        } catch (Throwable e) {
            throw new IllegalStateException(e);
        }
    }
}
