package docvault.pack.contract;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import docvault.pack.api.CalculatedValue;
import docvault.pack.api.ConstantDef;
import docvault.pack.api.DocumentTypeDef;
import docvault.pack.api.FieldDef;
import docvault.pack.api.OwnEntryDef;
import docvault.pack.api.Pack;
import docvault.pack.api.SourceNeed;
import docvault.pack.api.YearSupport;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/** The checks for one pack, over each year that the core can ask for. */
final class PackCase {

    /** The years of README, section 16, rule 15. */
    static final int FIRST_YEAR = 1900;

    private static final int LAST_YEAR = 2100;

    private final Supplier<? extends Pack> packs;
    private final Pack pack;

    PackCase(Supplier<? extends Pack> packs) {
        this.packs = packs;
        this.pack = packs.get();
    }

    void idsStartWithThePackId() {
        Pattern id =
                Pattern.compile(
                        Pattern.quote(pack.info().id()) + "(?:\\.[a-z0-9]+(?:_[a-z0-9]+)*)+");
        Stream<String> definitions = Stream.concat(typeIds().stream(), fieldIds().stream());
        Stream<String> answers = answers().stream().flatMap(YearAnswers::ids);

        assertNone(Stream.concat(definitions, answers).filter(name -> !id.matcher(name).matches()));
    }

    void keysAreOfThePack() {
        Pattern key = Pattern.compile(Pattern.quote(pack.info().id()) + "\\.\\S+");

        assertNone(textKeys().filter(name -> !key.matcher(name).matches()));
    }

    /** The keys of the definitions and of the answers for each year. */
    Stream<String> textKeys() {
        Stream<String> definitions =
                Stream.of(
                                Stream.of(pack.info().nameKey()),
                                pack.documentTypes().stream().map(DocumentTypeDef::nameKey),
                                pack.fields().stream().map(FieldDef::nameKey))
                        .flatMap(keys -> keys);
        return Stream.concat(definitions, answers().stream().flatMap(YearAnswers::keys));
    }

    void fieldsAreKnown() {
        Set<String> known = new HashSet<>(fieldIds());
        for (DocumentTypeDef type : pack.documentTypes()) {
            assertNone(type.fieldIds().stream().filter(id -> !known.contains(id)));
            assertNone(
                    type.duplicateFieldIds().stream().filter(id -> !type.fieldIds().contains(id)));
        }
        assertNone(
                answers().stream()
                        .flatMap(answers -> answers.calculated().stream())
                        .map(CalculatedValue::fieldId)
                        .filter(id -> !known.contains(id)));
    }

    void definitionsAreUnique() {
        assertNone(repeated(typeIds()));
        assertNone(repeated(fieldIds()));
    }

    void ownEntriesAreUnique() {
        for (int year : years()) {
            List<String> ids = new ArrayList<>(Set.copyOf(fieldIds()));
            pack.ownEntries(year).stream().map(OwnEntryDef::id).forEach(ids::add);
            assertNone(repeated(ids));
        }
    }

    void onlyAReturnHasOwnEntries() {
        assertNone(
                allYears()
                        .filter(year -> pack.yearSupport(year) != YearSupport.FULL)
                        .boxed()
                        .flatMap(year -> pack.ownEntries(year).stream())
                        .map(OwnEntryDef::id));
    }

    /** Two constants with one ID would give a frozen copy two values for it. */
    void constantsAreUnique() {
        for (YearAnswers answers : answers()) {
            assertNone(repeated(answers.constants().stream().map(ConstantDef::id).toList()));
        }
    }

    void constantsAreKnown() {
        for (YearAnswers answers : answers()) {
            List<String> known = answers.constants().stream().map(ConstantDef::id).toList();
            assertNone(answers.usedConstants().filter(id -> !known.contains(id)));
        }
    }

    void sourcesAreKnown() {
        for (YearAnswers answers : answers()) {
            List<String> known = answers.sources().stream().map(SourceNeed::id).toList();
            assertNone(
                    answers.constants().stream()
                            .map(ConstantDef::sourceNeedId)
                            .filter(id -> !known.contains(id)));
        }
    }

    /** T-PAC-08 in the module of the pack compares the texts with the messages of the UI. */
    void labelsExist() {
        Stream<String> keys = answers().stream().flatMap(YearAnswers::labelKeys);
        assertNone(keys.filter(key -> !hasGermanText(key)));
    }

    private boolean hasGermanText(String key) {
        return pack.germanText(key).filter(text -> !text.isBlank()).isPresent();
    }

    void theSameInputGivesTheSameOutput() {
        Pack other = packs.get();
        List<Object> definitions = definitions(pack);

        assertEquals(definitions, definitions(pack));
        assertEquals(definitions, definitions(other));
        for (int year : years()) {
            YearAnswers answers = YearAnswers.of(pack, year);
            assertEquals(answers, YearAnswers.of(pack, year));
            assertEquals(answers, YearAnswers.of(other, year));
            List<Optional<String>> labels = labels(pack, answers);
            assertEquals(labels, labels(pack, answers));
            assertEquals(labels, labels(other, answers));
        }
    }

    private static List<Object> definitions(Pack pack) {
        List<Object> all = new ArrayList<>();
        all.add(pack.info());
        all.add(pack.documentTypes());
        all.add(pack.fields());
        all.add(pack.split());
        all.add(pack.statementImport());
        pack.documentTypes().forEach(type -> all.add(pack.extraction(type.id())));
        allYears().forEach(year -> all.add(pack.yearSupport(year)));
        return all;
    }

    private static List<Optional<String>> labels(Pack pack, YearAnswers answers) {
        return answers.labelKeys().map(pack::germanText).toList();
    }

    private List<YearAnswers> answers() {
        return years().stream().map(year -> YearAnswers.of(pack, year)).toList();
    }

    /** Without a year, the checks above would look at nothing. */
    private List<Integer> years() {
        List<Integer> years =
                allYears()
                        .filter(year -> pack.yearSupport(year) != YearSupport.NOT_SUPPORTED)
                        .boxed()
                        .toList();
        assertFalse(years.isEmpty(), "the pack supports no year");
        return years;
    }

    private static IntStream allYears() {
        return IntStream.rangeClosed(FIRST_YEAR, LAST_YEAR);
    }

    private List<String> typeIds() {
        return pack.documentTypes().stream().map(DocumentTypeDef::id).toList();
    }

    private List<String> fieldIds() {
        return pack.fields().stream().map(FieldDef::id).toList();
    }

    private static Stream<String> repeated(List<String> ids) {
        Set<String> seen = new HashSet<>();
        return ids.stream().filter(id -> !seen.add(id));
    }

    private static void assertNone(Stream<String> wrong) {
        assertEquals(List.of(), wrong.distinct().sorted().toList());
    }
}
