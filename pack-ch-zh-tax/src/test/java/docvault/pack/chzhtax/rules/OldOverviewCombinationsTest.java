package docvault.pack.chzhtax.rules;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import docvault.arch.Covers;
import docvault.pack.api.Overview;
import docvault.pack.api.PersonFact;
import docvault.pack.api.YearFacts;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * T-PAC-02: many made-up papers, counted a second time in a simple way (docs/spec/07, section 9.1).
 * A person cannot think of each combination, and each one that nobody thought of was a wrong sum.
 */
@Covers("FR-87")
class OldOverviewCombinationsTest {

    /** The children are under age in this year. */
    private static final int YEAR = 1970;

    private static final List<PersonFact> PERSONS =
            Stream.concat(
                            TestYear.couple().facts().persons().stream(),
                            Stream.of(OverviewRecipe.FIRST_CHILD, OverviewRecipe.SECOND_CHILD)
                                    .map(child ->
                                            new PersonFact(child, "CHILD", Optional.of(YEAR))))
                    .toList();

    static List<OverviewKind> kinds() {
        return OverviewKind.ALL;
    }

    @ParameterizedTest
    @MethodSource("kinds")
    void noSumIsWrongInSilence(OverviewKind kind) {
        List<OverviewRecipe> wrong = new ArrayList<>();
        List<OverviewRecipe> open = new ArrayList<>();
        AtomicInteger counted = new AtomicInteger();
        OverviewRecipe.forEach(
                kind,
                recipe -> {
                    List<List<OverviewLine>> papers = recipe.papers();
                    OverviewByHand expected = OverviewByHand.of(kind, papers);
                    Overview found =
                            OldOverviewRules.of(new YearFacts(YEAR, PERSONS, recipe.facts(papers)));
                    Map<String, BigDecimal> totals = OverviewPapers.totals(found);
                    boolean isSilent = found.uncheckedValues() == 0;
                    boolean isRight = totals.equals(expected.totals());
                    if (isSilent && !(isRight && expected.isAllProven())) {
                        wrong.add(recipe);
                    } else if (!isRight || isSilent != expected.isAllProven()) {
                        open.add(recipe);
                    }
                    counted.addAndGet(expected.isAllProven() ? 1 : 0);
                });

        assertTrue(counted.get() > 0, "no combination is proven");
        assertAll(
                () -> assertEquals("0", shown(wrong), "wrong sums with uncheckedValues 0"),
                () -> assertEquals("0", shown(open), "other sums than those counted by hand"));
    }

    private static String shown(List<OverviewRecipe> recipes) {
        List<String> first =
                Stream.of(OverviewRecipe.Persons.values())
                        .flatMap(persons ->
                                recipes.stream()
                                        .filter(one -> one.persons() == persons)
                                        .filter(one -> !one.hasRows() && one.marked().isEmpty())
                                        .sorted(Comparator.comparingInt(OverviewRecipe::size))
                                        .limit(4))
                        .map(OverviewRecipe::toString)
                        .toList();
        return recipes.size() + String.join("", first.stream().map(one -> "\n  " + one).toList());
    }
}
