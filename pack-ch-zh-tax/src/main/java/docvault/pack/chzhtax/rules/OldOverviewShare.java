package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.Money;
import docvault.pack.api.ValueFact;
import docvault.pack.chzhtax.rules.OldOverviewRow.Less;
import docvault.pack.chzhtax.rules.OldOverviewRow.Part;
import docvault.pack.chzhtax.rules.Paper.Choice;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * What one paper gives to one section of the overview.
 *
 * @param counted the values in the sum
 * @param open the values that are only shown, with each word that nobody checked
 * @param missing how many amounts the paper must have and nobody read
 */
// holds content
record OldOverviewShare(
        List<ValueFact> counted, List<ValueFact> open, BigDecimal sum, int missing) {

    private static final OldOverviewShare NONE = share(List.of(), List.of(), BigDecimal.ZERO);

    OldOverviewShare {
        counted = List.copyOf(counted);
        open = List.copyOf(open);
    }

    static OldOverviewShare of(Part part, DocumentFact paper) {
        Match match = match(part.choices(), paper);
        if (match == Match.NO) {
            return NONE;
        }
        OldOverviewShare share = ofAmounts(part, paper, match);
        return new OldOverviewShare(
                share.counted(), share.open(), share.sum(), OldOverviewNeed.missing(part, paper));
    }

    private static OldOverviewShare ofAmounts(Part part, DocumentFact paper, Match match) {
        List<ValueFact> amounts =
                part.fields().stream()
                        .flatMap(field -> Paper.values(paper, field).stream())
                        .toList();
        List<ValueFact> less =
                part.less().stream()
                        .flatMap(rule -> Paper.values(paper, rule.field()).stream())
                        .toList();
        if (amounts.isEmpty() && less.isEmpty()) {
            return NONE;
        }
        if (match == Match.OPEN) {
            return open(paper, part.choices(), amounts, less);
        }
        return part.less()
                .map(rule -> withLess(part, rule, paper, amounts, less))
                .orElseGet(() -> each(amounts));
    }

    /** A paper that a person must look at first. */
    OldOverviewShare asOpen() {
        return new OldOverviewShare(
                List.of(),
                Stream.concat(counted.stream(), open.stream()).toList(),
                BigDecimal.ZERO,
                missing);
    }

    /**
     * An amount that nobody read counts as one. A checked value is not open by itself: then the
     * paper as a whole counts as one.
     */
    int unchecked() {
        long found = open.stream().filter(value -> !StepCheck.areChecked(List.of(value))).count();
        int all = (int) found + missing;
        return open.isEmpty() ? all : Math.max(1, all);
    }

    private static OldOverviewShare withLess(
            Part part,
            Less rule,
            DocumentFact paper,
            List<ValueFact> amounts,
            List<ValueFact> less) {
        Match match = match(rule.choices(), paper);
        if (match == Match.NO) {
            return each(amounts);
        }
        boolean isMissing = OldOverviewNeed.isOneSideMissing(part, rule, paper);
        boolean isNothing = less.stream().allMatch(OldOverviewShare::isZero);
        if (!isMissing && isNothing) {
            return each(amounts);
        }
        // Without its refund, a bill would look too high. So the paper counts as a whole or not.
        List<ValueFact> all = Stream.concat(amounts.stream(), less.stream()).toList();
        BigDecimal rest = sum(amounts).subtract(sum(less));
        boolean isSure =
                !isMissing
                        && match == Match.YES
                        && all.stream().allMatch(OldOverviewShare::isSure)
                        && (rest.signum() >= 0 || (amounts.isEmpty() && !rule.isNeeded()));
        return isSure ? share(all, List.of(), rest) : open(paper, rule.choices(), amounts, less);
    }

    private static OldOverviewShare each(List<ValueFact> amounts) {
        List<ValueFact> sure = amounts.stream().filter(OldOverviewShare::isSure).toList();
        List<ValueFact> open = amounts.stream().filter(value -> !isSure(value)).toList();
        return share(sure, open, sum(sure));
    }

    private static OldOverviewShare open(
            DocumentFact paper,
            List<Choice> choices,
            List<ValueFact> amounts,
            List<ValueFact> less) {
        List<ValueFact> all = new ArrayList<>(amounts);
        all.addAll(less);
        choices.stream()
                .flatMap(choice -> choice.values(paper).stream())
                .filter(word -> !StepCheck.areChecked(List.of(word)))
                .forEach(all::add);
        return share(List.of(), all, BigDecimal.ZERO);
    }

    private static OldOverviewShare share(
            List<ValueFact> counted, List<ValueFact> open, BigDecimal sum) {
        return new OldOverviewShare(counted, open, sum, /* missing= */ 0);
    }

    /** Other than for a line of the form, a word that nobody checked decides nothing. */
    static Match match(List<Choice> choices, DocumentFact paper) {
        return choices.stream()
                .map(choice ->
                        StepCheck.areChecked(choice.values(paper))
                                ? choice.match(paper)
                                : Match.OPEN)
                .filter(match -> match != Match.YES)
                .findFirst()
                .orElse(Match.YES);
    }

    private static boolean isSure(ValueFact value) {
        return StepCheck.areChecked(List.of(value)) && Steps.isUsable(value.money());
    }

    private static boolean isZero(ValueFact value) {
        return isSure(value) && !ReturnFacts.isMoreThanZero(value);
    }

    private static BigDecimal sum(List<ValueFact> values) {
        return values.stream()
                .map(ValueFact::money)
                .flatMap(Optional::stream)
                .map(Money::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Override
    public String toString() {
        return "OldOverviewShare[counted " + counted.size() + ", open " + open.size() + "]";
    }
}
