package docvault.service.document;

import static docvault.service.document.YearFactsBuilderTest.FIRST;
import static docvault.service.document.YearFactsBuilderTest.SECOND;
import static docvault.service.document.YearFactsBuilderTest.build;
import static docvault.service.document.YearFactsBuilderTest.valuesOf;
import static org.junit.jupiter.api.Assertions.assertEquals;

import docvault.arch.Covers;
import docvault.pack.api.ValueFact;
import docvault.pack.api.ValueState;
import docvault.pack.api.ValueType;
import docvault.service.document.TestPapers.Paper;
import docvault.service.search.CatalogueEntry;
import docvault.service.search.CatalogueEntry.Value;
import docvault.service.vault.VaultContentV1.Person;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

/** With which state a value comes into the facts (docs/spec/05, section 12.1). */
@Covers({"FR-26", "FR-27", "FR-87"})
class YearValueStateTest {

    private static final int YEAR = 1970;
    private static final List<Person> ONE = List.of(FIRST);
    private static final List<Person> TWO = List.of(FIRST, SECOND);

    /** Only CHECKED goes down, so no state looks better than it is. */
    @ParameterizedTest
    @EnumSource(ValueState.class)
    void onlyACheckedValueGoesDownInAnUncheckedYear(ValueState state) {
        Value value = TestPapers.value(20, state, false);
        CatalogueEntry checked = new Paper(10).with(value).entry();
        CatalogueEntry guessed = new Paper(10).with(value).year(YEAR, ValueState.MACHINE).entry();

        assertEquals(state, stateIn(ONE, checked));
        assertEquals(
                state == ValueState.CHECKED ? ValueState.MACHINE : state, stateIn(ONE, guessed));
    }

    @ParameterizedTest
    @EnumSource(
            value = ValueState.class,
            names = {"MACHINE", "UNCLEAR"})
    void aCheckedValueNeedsACheckedTypeAndPerson(ValueState state) {
        Value value = TestPapers.value(20, ValueState.CHECKED, false);

        assertEquals(
                ValueState.MACHINE, stateIn(ONE, new Paper(10).with(value).type(state).entry()));
        assertEquals(
                ValueState.MACHINE, stateIn(TWO, new Paper(10).with(value).person(state).entry()));
    }

    /** A person can say that the paper belongs to nobody, for example to both. */
    @Test
    void aConfirmedPaperOfNobodyIsChecked() {
        Value value = TestPapers.value(20, ValueState.CHECKED, false);
        Paper paper = new Paper(10).with(value);

        assertEquals(
                ValueState.CHECKED,
                stateIn(TWO, paper.withoutPerson(Optional.of(ValueState.CHECKED)).entry()));
        assertEquals(
                ValueState.MACHINE, stateIn(TWO, paper.withoutPerson(Optional.empty()).entry()));
    }

    /**
     * Nobody asks for the person in a vault with one person. The same paper with the same check is
     * a question again when a second person comes, and the check of its person answers it.
     */
    @Test
    void aSecondPersonMakesThePersonOfEachPaperAQuestion() {
        Value value = TestPapers.value(20, ValueState.CHECKED, false);
        CatalogueEntry paper = new Paper(10).with(value).person(ValueState.MACHINE).entry();

        assertEquals(ValueState.CHECKED, stateIn(ONE, paper));
        assertEquals(ValueState.MACHINE, stateIn(TWO, paper));
        assertEquals(ValueState.CHECKED, stateIn(TWO, new Paper(10).with(value).entry()));
    }

    /** The paper or the value names somebody that this vault does not know. */
    @Test
    void aValueOfAnUnknownPersonIsNotChecked() {
        Value value = TestPapers.value(20, ValueState.CHECKED, false);

        for (List<Person> persons : List.of(ONE, TWO)) {
            assertEquals(
                    ValueState.MACHINE,
                    stateIn(persons, new Paper(10).with(value).ofPerson(3).entry()));
            assertEquals(
                    ValueState.MACHINE,
                    stateIn(persons, new Paper(10).with(TestPapers.ofPerson(20, 3)).entry()));
        }
        assertEquals(
                ValueState.CHECKED,
                stateIn(TWO, new Paper(10).with(TestPapers.ofPerson(20, 2)).entry()));
    }

    /** A newer reading is not equal, and the user must decide. */
    @Test
    void anOpenDifferenceOfTheValueIsNotChecked() {
        assertEquals(
                ValueState.MACHINE,
                stateIn(ONE, new Paper(10).with(TestPapers.differing(20)).entry()));
    }

    static List<Paper> papersWithADifference() {
        Paper paper = new Paper(10).with(TestPapers.value(20, ValueState.CHECKED, false));
        return List.of(paper.differingType(), paper.differingYear(), paper.differingPerson());
    }

    @ParameterizedTest
    @MethodSource("papersWithADifference")
    void anOpenDifferenceOfThePaperIsNotChecked(Paper paper) {
        assertEquals(ValueState.MACHINE, stateIn(TWO, paper.entry()));
    }

    /** Nobody could read it. The pack sees that there is a value, and the year does not fail. */
    @Test
    void anUnclearValueCanHaveNoText() {
        Value value =
                new Value(
                        TestPapers.id(20),
                        "TEST-field",
                        ValueType.MONEY,
                        "",
                        Optional.empty(),
                        ValueState.UNCLEAR,
                        false,
                        false,
                        Optional.empty(),
                        Optional.empty());

        YearPapers papers = build(ONE, new Paper(10).with(value).entry());

        assertEquals(List.of(""), valuesOf(papers).map(ValueFact::text).toList());
    }

    private static ValueState stateIn(List<Person> persons, CatalogueEntry paper) {
        return valuesOf(build(persons, paper)).findFirst().orElseThrow().state();
    }
}
