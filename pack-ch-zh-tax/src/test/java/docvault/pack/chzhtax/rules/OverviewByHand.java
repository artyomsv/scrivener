package docvault.pack.chzhtax.rules;

import docvault.pack.chzhtax.rules.OverviewKind.Shape;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * A second, simple way to count the made-up combinations (docs/spec/07, section 9.1). It knows
 * nothing of the code that the test checks.
 *
 * @param totals the proven amounts of each section
 * @param isAllProven false if one paper is in no sum
 */
record OverviewByHand(Map<String, BigDecimal> totals, boolean isAllProven) {

    private static final Set<String> IN_A_LIST = Set.of("account_last4", "start_year", "end_year");

    private static final Set<String> NUMBERS =
            Set.of(
                    "client_last4",
                    "account_last4",
                    "start_year",
                    "end_year",
                    "contract_last4",
                    "invoice_number");

    static OverviewByHand of(OverviewKind kind, List<List<OverviewLine>> papers) {
        List<List<OverviewLine>> proven =
                papers.stream()
                        .filter(paper -> isProven(kind, things(kind, paper)))
                        .filter(paper -> haveNames(kind, paper))
                        .toList();
        if (proven.size() == 2 && isSame(kind, proven.getFirst(), proven.getLast())) {
            proven = List.of();
        }
        Map<String, BigDecimal> totals = new TreeMap<>();
        for (List<OverviewLine> paper : proven) {
            kind.sums()
                    .forEach((section, fields) ->
                            paper.stream()
                                    .filter(line -> fields.contains(line.field()))
                                    .forEach(line ->
                                            totals.merge(
                                                    section, signed(kind, line), BigDecimal::add)));
        }
        return new OverviewByHand(totals, proven.size() == papers.size());
    }

    private static BigDecimal signed(OverviewKind kind, OverviewLine line) {
        int cents = line.field().equals(kind.less()) ? -line.cents() : line.cents();
        return BigDecimal.valueOf(cents, 2);
    }

    private static List<List<OverviewLine>> things(OverviewKind kind, List<OverviewLine> paper) {
        if (paper.isEmpty() || kind.shape() == Shape.TOGETHER) {
            return List.of(paper);
        }
        if (kind.shape() == Shape.LIST) {
            return List.copyOf(
                    paper.stream().collect(Collectors.groupingBy(OverviewLine::row)).values());
        }
        Set<UUID> persons =
                paper.stream()
                        .filter(OverviewLine::isAmount)
                        .map(OverviewLine::person)
                        .collect(Collectors.toSet());
        return persons.isEmpty()
                ? List.of(paper)
                : persons.stream()
                        .map(person ->
                                paper.stream()
                                        .filter(line ->
                                                !line.isAmount() || line.person().equals(person))
                                        .toList())
                        .toList();
    }

    private static boolean isProven(OverviewKind kind, List<List<OverviewLine>> things) {
        for (List<OverviewLine> thing : things) {
            boolean isOneThing =
                    kind.fields().stream().allMatch(field -> count(thing, field) <= 1)
                            && persons(thing).size() <= 1;
            if (!isOneThing || !hasItsAmounts(kind, thing) || !isChecked(kind, thing)) {
                return false;
            }
        }
        return things.size() == 1
                || kind.shape() != Shape.LIST
                || IN_A_LIST.stream()
                        .anyMatch(field -> numbers(things, field).size() == things.size());
    }

    /** Each of two amounts for one field needs a name. The things say that the names differ. */
    private static boolean haveNames(OverviewKind kind, List<OverviewLine> paper) {
        return kind.shape() == Shape.LIST
                || paper.stream()
                        .filter(OverviewLine::isAmount)
                        .allMatch(line -> line.isNamed() || count(paper, line.field()) == 1);
    }

    private static boolean isChecked(OverviewKind kind, List<OverviewLine> thing) {
        return thing.stream()
                        .filter(line ->
                                kind.amounts().contains(line.field())
                                        || OverviewKind.DECIDES.containsKey(line.field()))
                        .allMatch(OverviewLine::isChecked)
                && thing.stream().noneMatch(OverviewByHand::isUnreadDate);
    }

    /** It can be in another year. */
    private static boolean isUnreadDate(OverviewLine line) {
        return line.field().equals("date") && line.text().isEmpty();
    }

    private static boolean hasItsAmounts(OverviewKind kind, List<OverviewLine> thing) {
        boolean isComplete =
                switch (kind.type()) {
                    case "bank_tax_statement" ->
                            hasEach(thing, "income_a", "income_b", "tax_value_total")
                                    && count(thing, "debt_total") == count(thing, "debt_interest")
                                    && (cents(thing, "income_a") == 0
                                            || hasEach(thing, "withholding_claim"));
                    case "bank_interest_statement" ->
                            hasEach(thing, "tax_value", "interest_gross")
                                    && (cents(thing, "interest_gross") == 0
                                            || hasEach(thing, "withholding_tax"));
                    case "pillar3a_certificate" ->
                            count(thing, "paid_ordinary") + count(thing, "paid_purchase") > 0;
                    case "health_costs_overview" -> hasEach(thing, "own_share_total");
                    case "health_premiums" ->
                            count(thing, "premiums_health") + count(thing, "premiums_accident") > 0
                                    && count(thing, "premium_reduction")
                                            == count(thing, "reduction_included");
                    default -> hasEach(thing, kind.amounts().toArray(String[]::new));
                };
        boolean hasWords =
                kind.type().equals("health_premiums")
                        || kind.words().stream()
                                .filter(OverviewKind.DECIDES::containsKey)
                                .allMatch(word -> hasEach(thing, word));
        int all = kind.amounts().stream().mapToInt(field -> cents(thing, field)).sum();
        return isComplete && hasWords && all >= 2 * cents(thing, kind.less());
    }

    /** The same money can be on both papers. */
    private static boolean isSame(
            OverviewKind kind, List<OverviewLine> one, List<OverviewLine> other) {
        boolean isCommon =
                kind.sums().values().stream()
                        .anyMatch(fields ->
                                hasMoney(kind, one, fields) && hasMoney(kind, other, fields));
        boolean isOtherNumber =
                NUMBERS.stream()
                        .anyMatch(field -> {
                            Set<String> first = numbers(things(kind, one), field);
                            Set<String> second = numbers(things(kind, other), field);
                            return !first.isEmpty()
                                    && !second.isEmpty()
                                    && !isCommon(first, second);
                        });
        boolean isOneNumber =
                NUMBERS.stream().anyMatch(field -> isCommon(read(one, field), read(other, field)));
        boolean isProof = isOtherNumber || isOfTwoPersons(kind, one, other);
        return isCommon && (isOneNumber || !isProof);
    }

    private static boolean isOfTwoPersons(
            OverviewKind kind, List<OverviewLine> one, List<OverviewLine> other) {
        // The second paper names a parent, and this does not say for which child it is.
        return kind.shape() == Shape.PERSON && !isCommon(persons(one), persons(other));
    }

    private static Set<UUID> persons(List<OverviewLine> paper) {
        return paper.stream()
                .filter(OverviewLine::isAmount)
                .map(OverviewLine::person)
                .collect(Collectors.toSet());
    }

    /** Also if nobody checked it. */
    private static Set<String> read(List<OverviewLine> paper, String field) {
        return paper.stream()
                .filter(line -> line.field().equals(field))
                .map(OverviewLine::text)
                .filter(text -> !text.isEmpty())
                .collect(Collectors.toSet());
    }

    private static boolean hasMoney(
            OverviewKind kind, List<OverviewLine> paper, List<String> fields) {
        return paper.stream()
                .filter(line -> fields.contains(line.field()) && !line.field().equals(kind.less()))
                .anyMatch(line -> line.cents() > 0);
    }

    /** The checked texts of a field. None if they are not as many as the things. */
    private static Set<String> numbers(List<List<OverviewLine>> things, String field) {
        List<OverviewLine> found =
                things.stream()
                        .flatMap(List::stream)
                        .filter(line -> line.field().equals(field))
                        .distinct()
                        .toList();
        boolean isEach =
                found.size() == things.size() && found.stream().allMatch(OverviewLine::isChecked);
        return isEach
                ? found.stream().map(OverviewLine::text).collect(Collectors.toSet())
                : Set.of();
    }

    private static boolean isCommon(Collection<?> one, Collection<?> other) {
        return one.stream().anyMatch(other::contains);
    }

    private static boolean hasEach(List<OverviewLine> thing, String... fields) {
        return List.of(fields).stream().allMatch(field -> count(thing, field) > 0);
    }

    private static int count(List<OverviewLine> thing, String field) {
        return (int) thing.stream().filter(line -> line.field().equals(field)).count();
    }

    private static int cents(List<OverviewLine> thing, String field) {
        return thing.stream()
                .filter(line -> line.field().equals(field))
                .mapToInt(OverviewLine::cents)
                .sum();
    }
}
