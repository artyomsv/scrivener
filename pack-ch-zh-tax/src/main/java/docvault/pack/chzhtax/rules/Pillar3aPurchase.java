package docvault.pack.chzhtax.rules;

import docvault.pack.api.DocumentFact;
import docvault.pack.api.Money;
import docvault.pack.api.Operand;
import docvault.pack.api.ValueFact;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/** The conditions of rule C15 for the purchase of one person. They are those of BVV 3, art. 7a. */
final class Pillar3aPurchase {

    static final String CERTIFICATE = "pillar3a_certificate";

    /** Nobody can fill a gap of an earlier year (guide 2026, number 14). */
    private static final int FIRST_GAP = 2025;

    /** BVV 3, art. 7a, 1 a. */
    private static final int MOST_YEARS_BACK = 10;

    private final Who who;
    private final ReturnFacts data;
    private final Map<String, Money> lines;
    private final PensionConstants constants;

    Pillar3aPurchase(
            Who who, ReturnFacts data, Map<String, Money> lines, PensionConstants constants) {
        this.who = who;
        this.data = data;
        this.lines = lines;
        this.constants = constants;
    }

    String line() {
        return PensionFormulas.LINE + who.code(276, 2);
    }

    Optional<Money> paid() {
        return Optional.ofNullable(lines.get(line()));
    }

    /**
     * Adds the comparison of the ordinary contributions with their limit.
     *
     * @return the note for the first condition that is not met
     */
    Optional<String> check(Steps steps) {
        List<Operand> ordinary = ordinary();
        BigDecimal paid =
                ordinary.stream()
                        .map(operand -> operand.money().orElseThrow().amount())
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
        Pillar3aLimit limit = Pillar3aLimit.of(who, paid, data, lines, constants);
        if (limit.doubt().isPresent()) {
            return limit.doubt();
        }
        if (!limit.isReachedBy(paid)) {
            return Optional.of(PensionTexts.NOT_FULLY_PAID);
        }
        if (!areYearsGood()) {
            return Optional.of(PensionTexts.PURCHASE_YEAR);
        }
        steps.addAll(limit.steps());
        steps.add(
                "pillar3a_full",
                Stream.concat(ordinary.stream(), limit.operands().stream()).toList(),
                paid);
        return Optional.empty();
    }

    /** The exact amounts: a rounded line can reach a limit that the payments do not reach. */
    private List<Operand> ordinary() {
        String entry = OwnForms.LINE + who.code(262, 1);
        Optional<Money> own = data.answers().amount(entry);
        if (own.isPresent()) {
            return List.of(Operands.reference(OwnForms.PREFIX + entry, own.get()));
        }
        return data.values(who, CERTIFICATE, "paid_ordinary").stream()
                .filter(value -> Steps.isUsable(value.money()))
                .map(Operands::value)
                .toList();
    }

    /** Then the limit can look reached, and it is not. An own amount stands for all papers. */
    boolean isOrdinaryMaybeTwice() {
        String entry = who.code(262, 1);
        return data.answers().amount(OwnForms.LINE + entry).isEmpty()
                && new PaidFormula(PensionFormulas.LINE + entry, who, "paid_ordinary")
                        .isMaybeTwice(data);
    }

    /** Each paper with a purchase names the year of the gap, and no gap is filled twice. */
    private boolean areYearsGood() {
        List<String> all = new ArrayList<>();
        for (DocumentFact paper : data.papers(CERTIFICATE)) {
            boolean purchase =
                    data.values(who, paper, "paid_purchase").stream()
                            .anyMatch(ReturnFacts::isMoreThanZero);
            List<String> years =
                    data.values(who, paper, "purchase_for_year").stream()
                            .map(ValueFact::text)
                            .toList();
            if (purchase == years.isEmpty()) {
                return false;
            }
            all.addAll(years);
        }
        return !all.isEmpty()
                && new HashSet<>(all).size() == all.size()
                && all.stream().allMatch(this::isYearOfAGap);
    }

    private boolean isYearOfAGap(String text) {
        if (!text.matches("[0-9]{4}")) {
            return false;
        }
        int gap = Integer.parseInt(text);
        return gap >= Math.max(FIRST_GAP, data.year() - MOST_YEARS_BACK) && gap < data.year();
    }
}
