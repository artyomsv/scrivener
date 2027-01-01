package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.Money;
import docvault.pack.api.ValueFact;
import docvault.pack.chzhtax.rules.OverviewRow.Less;
import docvault.pack.chzhtax.rules.OverviewRow.Part;
import docvault.pack.chzhtax.rules.Paper.Choice;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * What one paper gives to one section of the overview.
 *
 * @param less what comes off
 * @param words the words that decide and that nobody checked
 * @param isProven false if the paper does not have what this section needs of it
 */
// holds content
record OverviewShare(
        String section,
        List<ValueFact> amounts,
        List<ValueFact> less,
        List<ValueFact> words,
        boolean isProven) {

    OverviewShare {
        amounts = List.copyOf(amounts);
        less = List.copyOf(less);
        words = List.copyOf(words);
    }

    /** Empty if the paper does not belong to the section. */
    static Optional<OverviewShare> of(String section, Part part, OverviewEntries entries) {
        DocumentFact paper = entries.paper();
        Match match = match(part.choices(), entries);
        Match isLess = part.less().map(rule -> match(rule, entries)).orElse(Match.NO);
        List<String> off =
                part.less().filter(rule -> isLess != Match.NO).map(Less::field).stream().toList();
        List<ValueFact> amounts = OverviewNeed.values(paper.values(), part.fields());
        List<ValueFact> less = OverviewNeed.values(paper.values(), off);
        boolean isMissing =
                entries.each().stream().anyMatch(thing -> OverviewNeed.isMissing(part, thing));
        if (match == Match.NO || (!isMissing && amounts.isEmpty() && less.isEmpty())) {
            return Optional.empty();
        }
        boolean isProven =
                !isMissing
                        && match == Match.YES
                        && isLess != Match.OPEN
                        && Stream.concat(amounts.stream(), less.stream())
                                .allMatch(OverviewShare::isSure)
                        && entries.each().stream()
                                .allMatch(thing -> isRestRight(part, off, thing, paper.values()));
        return Optional.of(
                new OverviewShare(section, amounts, less, openWords(part, paper), isProven));
    }

    /** What comes off for one person must not make the amount of another one smaller. */
    private static boolean isRestRight(
            Part part, List<String> off, List<ValueFact> thing, List<ValueFact> all) {
        List<ValueFact> less = OverviewNeed.values(thing, off);
        return less.size() == off.size()
                && sum(OverviewNeed.values(all, part.fields()))
                                .compareTo(sum(OverviewNeed.values(all, off)))
                        >= 0;
    }

    Stream<ValueFact> values() {
        return Stream.concat(amounts.stream(), less.stream());
    }

    /** What the page shows of a paper that is in no sum. */
    Stream<ValueFact> open() {
        return Stream.concat(values(), words.stream());
    }

    /** A paper in no sum counts at least as one, so nothing is left out in silence. */
    int unchecked() {
        return Math.max(1, (int) open().filter(value -> !isChecked(value)).count());
    }

    BigDecimal sum() {
        return sum(amounts).subtract(sum(less));
    }

    /** An amount of 0 makes no sum too high. */
    boolean hasMoney() {
        return amounts.stream().anyMatch(ReturnFacts::isMoreThanZero);
    }

    private static List<ValueFact> openWords(Part part, DocumentFact paper) {
        return Stream.concat(
                        part.choices().stream(),
                        part.less().stream().flatMap(rule -> rule.choices().stream()))
                .flatMap(choice -> choice.values(paper).stream())
                .filter(word -> !isChecked(word))
                .toList();
    }

    /** A paper that says nothing about a reduction has none. */
    private static Match match(Less rule, OverviewEntries entries) {
        DocumentFact paper = entries.paper();
        boolean isSilent =
                !rule.choices().isEmpty()
                        && Paper.values(paper, rule.field()).isEmpty()
                        && rule.choices().stream()
                                .allMatch(choice -> choice.values(paper).isEmpty());
        return isSilent ? Match.NO : match(rule.choices(), entries);
    }

    /**
     * Other than for a line of the form, a word that nobody checked decides nothing. Nor does the
     * word of one person for the amount of another one.
     */
    private static Match match(List<Choice> choices, OverviewEntries entries) {
        return choices.stream()
                .map(choice -> match(choice, entries))
                .filter(match -> match != Match.YES)
                .findFirst()
                .orElse(Match.YES);
    }

    private static Match match(Choice choice, OverviewEntries entries) {
        DocumentFact paper = entries.paper();
        boolean isOfEach =
                entries.each().stream().allMatch(thing -> OverviewNeed.has(thing, choice.field()));
        return (isOfEach || entries.each().size() > 1) && StepCheck.areChecked(choice.values(paper))
                ? choice.match(paper)
                : Match.OPEN;
    }

    private static boolean isSure(ValueFact value) {
        return isChecked(value) && Steps.isUsable(value.money());
    }

    private static boolean isChecked(ValueFact value) {
        return StepCheck.areChecked(List.of(value));
    }

    private static BigDecimal sum(List<ValueFact> values) {
        return values.stream()
                .flatMap(value -> value.money().stream())
                .map(Money::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Override
    public String toString() {
        return "OverviewShare[" + amounts.size() + "]";
    }
}
